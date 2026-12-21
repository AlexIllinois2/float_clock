package com.github.AlexIllinois2.float_clock.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;

import com.github.AlexIllinois2.float_clock.FloatingClockApp;
import com.github.AlexIllinois2.float_clock.util.ClockInfo;
import com.github.AlexIllinois2.float_clock.util.ForegroundUtil;
import com.github.AlexIllinois2.float_clock.util.KeepAliveUtil;
import com.github.AlexIllinois2.float_clock.util.LogUtil;
import com.github.AlexIllinois2.float_clock.util.SharedPreferencesUtil;
import com.github.AlexIllinois2.float_clock.util.event.UpdateClockViewEvent;
import com.github.AlexIllinois2.float_clock.util.event.UpdateSecondsFormatEvent;
import com.github.AlexIllinois2.float_clock.util.event.UpdateShowModeEvent;
import com.github.AlexIllinois2.float_clock.view.OutlinedTextClock;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

public class FloatingService extends Service {
    /** 前台服务通知：channel/id（Importance.MIN 静默，不打扰用户，但能显著提高进程优先级） */
    private static final String NOTIFICATION_CHANNEL_ID = "floating_clock_keepalive";
    private static final int NOTIFICATION_ID = 20261217;

    /** Android 11+ 才支持通过 WindowInsets 监听状态栏可见性 */
    private static final boolean SUPPORTS_INSETS_PROBE = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;
    /** Android 11 以下用轮询探测，间隔 500ms */
    private static final long PROBE_INTERVAL_MS = 500;

    private WindowManager windowManager;
    private WindowManager.LayoutParams layoutParams;
    private OutlinedTextClock mTextClock;
    private boolean mClockAttached = false;
    /** 触摸滑动判定阈值，用于区分「拖动」与「点击时钟返回桌面」 */
    private int mTouchSlop;
    /** 当前屏幕方向（横竖屏分别持久化位置） */
    private int mOrientation;
    /** 竖屏/横屏时是否显示秒（横竖屏分开控制） */
    private boolean mShowSecondsPortrait = true;
    private boolean mShowSecondsLandscape = true;

    // 仅全屏/隐藏状态栏时显示相关
    private boolean mOnlyShowInFullscreen = false;
    private boolean mFullscreen = false;
    private View mProbeView;
    private boolean mProbeAdded = false;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private Runnable mProbeRunnable;

    /** 本 app 前台状态变化回调：前台时无视"仅全屏"与名单过滤，强制显示悬浮窗 */
    private final FloatingClockApp.ForegroundListener mForegroundListener =
            new FloatingClockApp.ForegroundListener() {
                @Override
                public void onForegroundChanged(boolean inForeground) {
                    applyClockVisibility();
                }
            };

    // 黑/白名单过滤相关
    private int mFilterMode = SharedPreferencesUtil.FILTER_MODE_NONE;
    private ClockInfo mClockInfo;
    /** 当前的全屏前台应用包名；null 表示未知/尚未检测到 */
    private String mForegroundPackage;
    private boolean mForegroundCheckActive = false;
    private HandlerThread mCheckThread;
    private Handler mBgHandler;
    private final Runnable mForegroundQueryRunnable = new Runnable() {
        @Override
        public void run() {
            final String pkg = ForegroundUtil.getForegroundPackage(FloatingService.this);
            mMainHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (!mForegroundCheckActive) {
                        return;
                    }
                    if (!TextUtils.equals(pkg, mForegroundPackage)) {
                        mForegroundPackage = pkg;
                        applyClockVisibility();
                    }
                    if (mFullscreen && mFilterMode != SharedPreferencesUtil.FILTER_MODE_NONE) {
                        mBgHandler.postDelayed(mForegroundQueryRunnable, PROBE_INTERVAL_MS);
                    } else {
                        mForegroundCheckActive = false;
                    }
                }
            });
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        return super.onUnbind(intent);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        // START_STICKY 重建等场景下总开关可能已关闭：不再挂悬浮窗/前台通知
        if (!SharedPreferencesUtil.isFloatingEnabled(this)) {
            LogUtil.i("onCreate: floating disabled, stop self");
            stopSelf();
            return;
        }
        // 前台服务必须尽早调用，Android 8+ 否则会被当作后台服务直接杀死
        startAsForeground();
        init();
        // 安排定时巡检 + 高权限保活（Doze 白名单等），多重兜底
        KeepAliveUtil.scheduleWatchdog(this);
        KeepAliveUtil.applyPrivilegedKeepAlive(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // 总开关关闭时立即停止，且不再请求 START_STICKY 重建
        // （否则关闭悬浮窗后系统仍会反复拉起服务）
        if (!SharedPreferencesUtil.isFloatingEnabled(this)) {
            LogUtil.i("onStartCommand: floating disabled, stop self");
            stopSelf();
            return START_NOT_STICKY;
        }
        // START_STICKY：进程被系统回收后自动重建服务（重建时 intent 可能为 null）
        return START_STICKY;
    }

    /**
     * 用户从「最近任务」划掉应用时回调。常驻模式下安排一次性闹钟延迟重建，
     * 保证时钟继续悬浮；总开关关闭时不重建。
     */
    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        if (SharedPreferencesUtil.isFloatingEnabled(this)
                && KeepAliveUtil.canDrawOverlay(this)) {
            LogUtil.i("onTaskRemoved: schedule restart alarm");
            KeepAliveUtil.scheduleRestartAlarm(this);
        }
    }

    @Override
    public void onDestroy() {
        // 显式停止前台通知（被系统杀死时不会走这里，通知随进程一起消失）
        stopForeground(true);
        super.onDestroy();
        uninit();
    }

    // ==================== 前台服务 ====================

    /**  elevate 到前台服务：静默通知 + 点击可回到设置页 */
    private void startAsForeground() {
        createNotificationChannel();
        Notification notification = buildNotification();
        try {
            startForeground(NOTIFICATION_ID, notification);
        } catch (Throwable t) {
            LogUtil.e("startForeground " + t.getMessage());
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            NotificationChannel channel = new NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    getString(com.github.AlexIllinois2.float_clock.R.string.keepalive_channel_name),
                    NotificationManager.IMPORTANCE_MIN);
            channel.setDescription(getString(com.github.AlexIllinois2.float_clock.R.string.keepalive_channel_desc));
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        Intent openApp = new Intent(this, com.github.AlexIllinois2.float_clock.MainActivity.class);
        openApp.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pi = PendingIntent.getActivity(this, 0, openApp, piFlags);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, NOTIFICATION_CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }
        builder.setSmallIcon(com.github.AlexIllinois2.float_clock.R.drawable.ic_stat_keepalive)
                .setContentTitle(getString(com.github.AlexIllinois2.float_clock.R.string.keepalive_notification_title))
                .setContentText(getString(com.github.AlexIllinois2.float_clock.R.string.keepalive_notification_text))
                .setContentIntent(pi)
                .setOngoing(true)
                .setAutoCancel(false)
                .setCategory(Notification.CATEGORY_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            builder.setVisibility(Notification.VISIBILITY_SECRET);
        }
        return builder.build();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (newConfig.orientation != mOrientation) {
            mOrientation = newConfig.orientation;
            applyOrientationPosition();
            applySecondsFormat();
        }
    }

    private void init() {
        EventBus.getDefault().register(this);
        FloatingClockApp.addForegroundListener(mForegroundListener);
        ClockInfo clockInfo = SharedPreferencesUtil.getClockInfo(FloatingService.this);
        mClockInfo = clockInfo;
        mOnlyShowInFullscreen = SharedPreferencesUtil.isOnlyShowInFullscreen(FloatingService.this);
        mFilterMode = SharedPreferencesUtil.getFilterMode(FloatingService.this);

        // 黑/白名单过滤需要后台线程执行 dumpsys 查询
        mCheckThread = new HandlerThread("foreground-check");
        mCheckThread.start();
        mBgHandler = new Handler(mCheckThread.getLooper());

        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        layoutParams = new WindowManager.LayoutParams();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            layoutParams.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        } else {
            layoutParams.type = WindowManager.LayoutParams.TYPE_PHONE;
        }
        layoutParams.format = PixelFormat.RGBA_8888;
        layoutParams.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
        layoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        layoutParams.width = WindowManager.LayoutParams.WRAP_CONTENT;
        layoutParams.height = WindowManager.LayoutParams.WRAP_CONTENT;
        mOrientation = getResources().getConfiguration().orientation;
        mShowSecondsPortrait = SharedPreferencesUtil.isShowSecondsPortrait(FloatingService.this);
        mShowSecondsLandscape = SharedPreferencesUtil.isShowSecondsLandscape(FloatingService.this);
        layoutParams.x = clockInfo.getXForOrientation(mOrientation);
        layoutParams.y = clockInfo.getYForOrientation(mOrientation);

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
            mTouchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
            mTextClock = new OutlinedTextClock(getApplicationContext());
            mTextClock.setGravity(Gravity.CENTER);
            applySecondsFormat();
            applyClockStyle(clockInfo);
            mTextClock.setOnTouchListener(new FloatingOnTouchListener());

            if (mOnlyShowInFullscreen || mFilterMode != SharedPreferencesUtil.FILTER_MODE_NONE) {
                // 先挂探测窗口，由探测结果决定时钟是否显示
                attachProbe();
                applyClockVisibility();
            } else {
                attachClock();
            }
        }
    }

    // ==================== 悬浮窗时钟 ====================

    /**
     * 按当前屏幕方向应用时间格式：
     * 竖屏按"竖屏显示秒"开关、横屏按"横屏显示秒"开关，
     * 开时为 HH:mm:ss，关时为 HH:mm。
     */
    private void applySecondsFormat() {
        if (mTextClock == null) {
            return;
        }
        boolean showSeconds = mOrientation == Configuration.ORIENTATION_LANDSCAPE
                ? mShowSecondsLandscape : mShowSecondsPortrait;
        mTextClock.setFormat24Hour(showSeconds ? "HH:mm:ss" : "HH:mm");
    }

    /**
     * 屏幕方向变化后，把悬浮窗切到该方向上次保存的位置（横竖屏坐标分开存）。
     */
    private void applyOrientationPosition() {
        if (layoutParams == null) {
            return;
        }
        ClockInfo clockInfo = SharedPreferencesUtil.getClockInfo(FloatingService.this);
        if (clockInfo == null) {
            return;
        }
        layoutParams.x = clockInfo.getXForOrientation(mOrientation);
        layoutParams.y = clockInfo.getYForOrientation(mOrientation);
        if (mClockAttached && mTextClock != null && windowManager != null) {
            try {
                windowManager.updateViewLayout(mTextClock, layoutParams);
            } catch (Exception e) {
                LogUtil.e("applyOrientationPosition " + e.getMessage());
            }
        }
    }

    /**
     * 把当前位置持久化到对应方向的字段：竖屏存 x/y，横屏存 landscapeX/landscapeY。
     */
    private void savePosition() {
        if (layoutParams == null) {
            return;
        }
        ClockInfo clockInfo = SharedPreferencesUtil.getClockInfo(FloatingService.this);
        if (clockInfo == null) {
            return;
        }
        if (mOrientation == Configuration.ORIENTATION_LANDSCAPE) {
            clockInfo.setLandscapeX(layoutParams.x);
            clockInfo.setLandscapeY(layoutParams.y);
        } else {
            clockInfo.setX(layoutParams.x);
            clockInfo.setY(layoutParams.y);
        }
        SharedPreferencesUtil.setClockInfo(FloatingService.this, clockInfo);
    }

    private void attachClock() {
        if (mTextClock == null || mClockAttached || windowManager == null) {
            return;
        }
        windowManager.addView(mTextClock, layoutParams);
        mClockAttached = true;
    }

    private void detachClock() {
        if (mTextClock != null && mClockAttached && windowManager != null) {
            try {
                windowManager.removeView(mTextClock);
            } catch (Exception e) {
                LogUtil.e("detachClock " + e.getMessage());
            }
            mClockAttached = false;
        }
    }

    /**
     * 根据"仅全屏时显示"开关、黑/白名单过滤模式和当前全屏状态，决定时钟窗口的显隐。
     * <p>
     * 特例：本 app 处于前台时强制显示（只要总开关"启用悬浮窗"开着——服务还在运行
     * 即代表总开关开着），忽略"仅全屏"开关与黑/白名单过滤，方便在设置页实时预览样式。
     */
    private void applyClockVisibility() {
        boolean visible;
        if (FloatingClockApp.isInForeground()) {
            visible = true;
        } else {
            visible = (!mOnlyShowInFullscreen || mFullscreen) && passesFilter();
        }
        if (visible) {
            attachClock();
        } else {
            detachClock();
        }
    }

    /**
     * 黑/白名单过滤判定：
     * - 未启用过滤：直接放行；
     * - 黑名单模式：当前全屏前台应用不在黑名单中才显示；
     * - 白名单模式：当前全屏前台应用在白名单中才显示。
     * 过滤启用时非全屏状态一律不显示；前台包名尚未检测到时也先不显示。
     */
    private boolean passesFilter() {
        if (mFilterMode == SharedPreferencesUtil.FILTER_MODE_NONE) {
            return true;
        }
        if (!mFullscreen) {
            return false;
        }
        String pkg = mForegroundPackage;
        if (TextUtils.isEmpty(pkg)) {
            return false;
        }
        if (mFilterMode == SharedPreferencesUtil.FILTER_MODE_BLACKLIST) {
            return mClockInfo == null || !mClockInfo.getBlackList().contains(pkg);
        }
        if (mFilterMode == SharedPreferencesUtil.FILTER_MODE_WHITELIST) {
            return mClockInfo != null && mClockInfo.getWhiteList().contains(pkg);
        }
        return true;
    }

    /**
     * 悬浮窗样式：纯透明背景 + 白色文字（可调透明度）+ 黑色轮廓阴影，
     * 保证无论屏幕背后显示什么内容文字都清晰可见。
     */
    private void applyClockStyle(ClockInfo clockInfo) {
        if (mTextClock == null || clockInfo == null) {
            return;
        }

        mTextClock.setTextSize(clockInfo.getTextSize());

        // 纯透明背景：不设置任何背景，仅保留文字
        mTextClock.setBackgroundColor(Color.TRANSPARENT);

        // 白色文字（不透明）。
        // 透明度不再只调前景色：之前的做法会让黑色描边/阴影保持不透明，
        // 降低透明度时表现为"变灰、变黑"而非真的透出背后内容。
        // 现在统一由整个 View 的 alpha 控制，文字+描边+阴影一起淡出。
        mTextClock.setTextColor(Color.WHITE);

        // 黑色阴影，进一步保证在白色/亮色背景上的可读性（保持不透明，随 View 一起淡出）
        float textSizePx = mTextClock.getTextSize();
        mTextClock.setShadowLayer(textSizePx / 12f, textSizePx / 24f, textSizePx / 24f, Color.BLACK);

        // 整体透明度：文字透明度 1-100 -> View alpha 0.01-1.0
        mTextClock.setAlpha(clockInfo.getTextAlpha() / 100f);
    }

    // ==================== 全屏（状态栏隐藏）探测 ====================

    /**
     * 添加一个全透明、不可交互的探测窗口：
     * - Android 11+：通过 WindowInsets 监听状态栏可见性（事件驱动，无轮询开销）；
     * - Android 11 以下：轮询探测窗口在屏幕上的位置，状态栏隐藏时窗口会上移到 y=0。
     * <p>
     * 注意：窗口必须做到「不遮挡任何界面内容」。如果用 MATCH_PARENT 铺满整屏，
     * 即便设置了 FLAG_NOT_TOUCHABLE，MIUI 等系统的安全敏感界面（银行、密码输入页）
     * 也会检测到覆盖悬浮窗而拒绝操作；触摸事件也可能带上 WINDOW_IS_OBSCURED 标记。
     * 因此这里使用 1x1 像素的迷你窗口：Android 11+ 直接放到屏幕外（y=-100），
     * insets 回调与窗口位置无关，仍然正常工作；Android 11 以下轮询需要窗口随状态栏
     * 上下移动，只能贴着状态栏放置，1px 的占用足以忽略。
     */
    private void attachProbe() {
        if (mProbeAdded || windowManager == null) {
            return;
        }

        WindowManager.LayoutParams probeParams = new WindowManager.LayoutParams();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            probeParams.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        } else {
            probeParams.type = WindowManager.LayoutParams.TYPE_PHONE;
        }
        probeParams.format = PixelFormat.TRANSPARENT;
        probeParams.gravity = Gravity.TOP | Gravity.START;
        probeParams.width = 1;
        probeParams.height = 1;
        probeParams.x = 0;
        probeParams.y = 0;
        probeParams.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;

        if (SUPPORTS_INSETS_PROBE) {
            // Android 11+：允许窗口超出屏幕边界，放到 y=-100 的屏幕外区域，
            // 不与任何界面内容重叠；insets 事件按窗口派发，与位置无关，照常回调
            probeParams.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            probeParams.y = -100;
        }
        // Android 11 以下：窗口默认位于状态栏下方（y = 状态栏高度），
        // 状态栏隐藏时窗口上移（y 变为 0），据此轮询判断全屏状态

        mProbeView = new View(getApplicationContext());

        if (SUPPORTS_INSETS_PROBE) {
            mProbeView.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    boolean statusBarVisible = insets.isVisible(WindowInsets.Type.statusBars());
                    onFullscreenState(!statusBarVisible);
                    return insets;
                }
            });
        }

        windowManager.addView(mProbeView, probeParams);
        mProbeAdded = true;

        if (SUPPORTS_INSETS_PROBE) {
            mProbeView.requestApplyInsets();
        } else {
            startPollingProbe();
        }
    }

    private void detachProbe() {
        stopPollingProbe();
        stopForegroundCheck();
        if (mProbeView != null && mProbeAdded && windowManager != null) {
            try {
                windowManager.removeView(mProbeView);
            } catch (Exception e) {
                LogUtil.e("detachProbe " + e.getMessage());
            }
        }
        mProbeView = null;
        mProbeAdded = false;
    }

    private void startPollingProbe() {
        mProbeRunnable = new Runnable() {
            @Override
            public void run() {
                if (mProbeView == null || !mProbeAdded) {
                    return;
                }
                int[] location = new int[2];
                mProbeView.getLocationOnScreen(location);
                // 状态栏可见时探测窗口位于状态栏下方（y > 0）；状态栏隐藏时 y = 0
                onFullscreenState(location[1] == 0);
                mMainHandler.postDelayed(this, PROBE_INTERVAL_MS);
            }
        };
        mMainHandler.postDelayed(mProbeRunnable, PROBE_INTERVAL_MS);
    }

    private void stopPollingProbe() {
        if (mProbeRunnable != null) {
            mMainHandler.removeCallbacks(mProbeRunnable);
            mProbeRunnable = null;
        }
    }

    private void onFullscreenState(boolean fullscreen) {
        if (mFullscreen != fullscreen) {
            mFullscreen = fullscreen;
            if (mFullscreen && mFilterMode != SharedPreferencesUtil.FILTER_MODE_NONE) {
                // 进入全屏且启用了名单过滤：开始检测前台应用包名
                startForegroundCheck();
            } else if (!fullscreen) {
                stopForegroundCheck();
            }
            applyClockVisibility();
        }
    }

    // ==================== 前台应用包名检测（黑/白名单过滤用） ====================

    private void startForegroundCheck() {
        if (mForegroundCheckActive || mBgHandler == null) {
            return;
        }
        mForegroundCheckActive = true;
        mBgHandler.post(mForegroundQueryRunnable);
    }

    private void stopForegroundCheck() {
        mForegroundCheckActive = false;
        if (mBgHandler != null) {
            mBgHandler.removeCallbacks(mForegroundQueryRunnable);
        }
        mForegroundPackage = null;
    }

    // ==================== 事件 ====================

    private void uninit() {
        EventBus.getDefault().unregister(this);
        FloatingClockApp.removeForegroundListener(mForegroundListener);
        detachProbe();
        detachClock();
        if (mCheckThread != null) {
            mCheckThread.quitSafely();
            mCheckThread = null;
            mBgHandler = null;
        }
    }

    /**
     * 悬浮窗触摸处理：
     * - 按下后移动超过触摸阈值：拖动悬浮窗，松手时持久化位置；
     * - 按下后几乎未移动（未超过阈值）：视为点击时钟，返回桌面（受主页「点击返回桌面」开关控制）。
     * 返回 true 消费事件，保证拖动手势连续、点击判定可靠。
     */
    private class FloatingOnTouchListener implements View.OnTouchListener {
        private int downRawX;
        private int downRawY;
        private int lastRawX;
        private int lastRawY;
        private boolean mDragged;

        @Override
        public boolean onTouch(View view, MotionEvent event) {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    downRawX = lastRawX = (int) event.getRawX();
                    downRawY = lastRawY = (int) event.getRawY();
                    mDragged = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    int nowX = (int) event.getRawX();
                    int nowY = (int) event.getRawY();
                    if (!mDragged
                            && (Math.abs(nowX - downRawX) > mTouchSlop
                            || Math.abs(nowY - downRawY) > mTouchSlop)) {
                        mDragged = true;
                    }
                    if (mDragged) {
                        layoutParams.x = layoutParams.x + nowX - lastRawX;
                        layoutParams.y = layoutParams.y + nowY - lastRawY;
                        windowManager.updateViewLayout(view, layoutParams);
                    }
                    lastRawX = nowX;
                    lastRawY = nowY;
                    break;
                case MotionEvent.ACTION_UP:
                    // 点击时钟：返回桌面（受主页"点击返回桌面"开关控制）
                    if (!mDragged && SharedPreferencesUtil.isClickClockToHome(FloatingService.this)) {
                        goHome();
                    }
                    if (mClockAttached) {
                        savePosition();
                    }
                    break;
                default:
                    // 拖动结束（取消）时再持久化，避免拖动过程高频写盘
                    if (mClockAttached) {
                        savePosition();
                    }
                    break;
            }
            return true;
        }
    }

    /**
     * 返回桌面：发送 HOME Intent 启动桌面（Launcher）。
     * 比模拟 HOME 键更合理——模拟按键需要 INJECT_EVENTS 系统级权限
     * （仅系统签名/shell 可用），HOME Intent 普通应用即可使用且效果一致。
     */
    private void goHome() {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(home);
        } catch (Exception e) {
            LogUtil.e("goHome " + e.getMessage());
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onEventMainThread(UpdateClockViewEvent event) {
        if (event != null && mTextClock != null) {
            ClockInfo clockInfo = event.getClockInfo();
            // 事件里携带的坐标可能是 MainActivity 旧数据，用当前方向的实际位置覆盖后再保存
            if (layoutParams != null) {
                if (mOrientation == Configuration.ORIENTATION_LANDSCAPE) {
                    clockInfo.setLandscapeX(layoutParams.x);
                    clockInfo.setLandscapeY(layoutParams.y);
                } else {
                    clockInfo.setX(layoutParams.x);
                    clockInfo.setY(layoutParams.y);
                }
            }
            applyClockStyle(clockInfo);
            mClockInfo = clockInfo;
            SharedPreferencesUtil.setClockInfo(FloatingService.this, clockInfo);
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onEventMainThread(UpdateSecondsFormatEvent event) {
        if (event == null) {
            return;
        }
        mShowSecondsPortrait = event.isShowSecondsPortrait();
        mShowSecondsLandscape = event.isShowSecondsLandscape();
        applySecondsFormat();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onEventMainThread(UpdateShowModeEvent event) {
        if (event == null) {
            return;
        }

        boolean probeNeededBefore = mProbeAdded;
        mOnlyShowInFullscreen = event.isOnlyShowInFullscreen();
        mFilterMode = event.getFilterMode();

        if (mOnlyShowInFullscreen || mFilterMode != SharedPreferencesUtil.FILTER_MODE_NONE) {
            attachProbe();
            if (!probeNeededBefore) {
                // 探测窗口是新挂的，先按"非全屏"处理，等探测回调给出真实状态
                mFullscreen = false;
                mForegroundPackage = null;
                applyClockVisibility();
            } else {
                // 探测窗口已在：保留现有全屏状态，名单模式变化只影响前台包名检测
                if (mFilterMode != SharedPreferencesUtil.FILTER_MODE_NONE) {
                    if (mFullscreen) {
                        startForegroundCheck();
                    }
                } else {
                    stopForegroundCheck();
                }
                applyClockVisibility();
            }
        } else {
            detachProbe();
            mFullscreen = false;
            mForegroundPackage = null;
            applyClockVisibility();
        }
    }
}
