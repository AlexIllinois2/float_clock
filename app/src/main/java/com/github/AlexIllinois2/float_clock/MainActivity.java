package com.github.AlexIllinois2.float_clock;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import com.github.AlexIllinois2.float_clock.service.FloatingService;
import com.github.AlexIllinois2.float_clock.util.ClockInfo;
import com.github.AlexIllinois2.float_clock.util.KeepAliveUtil;
import com.github.AlexIllinois2.float_clock.util.LogUtil;
import com.github.AlexIllinois2.float_clock.util.PrivilegeUtil;
import com.github.AlexIllinois2.float_clock.util.SharedPreferencesUtil;
import com.github.AlexIllinois2.float_clock.util.ToastUtil;
import com.github.AlexIllinois2.float_clock.util.Util;
import com.github.AlexIllinois2.float_clock.util.event.UpdateClockViewEvent;
import com.github.AlexIllinois2.float_clock.util.event.UpdateSecondsFormatEvent;
import com.github.AlexIllinois2.float_clock.util.event.UpdateShowModeEvent;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;

import org.greenrobot.eventbus.EventBus;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    private static final int REQUEST_SHIZUKU_PERMISSION = 1001;
    private static final int REQUEST_PICK_BLACKLIST = 1002;
    private static final int REQUEST_PICK_WHITELIST = 1003;

    private TextView mTVClockSize;
    private Slider mSliderClockSize;
    private TextView mTVClockAlpha;
    private Slider mSliderClockAlpha;

    private TextView mTVPrivilegeStatus;
    private MaterialButton mBtnRequestPrivilege;
    private MaterialSwitch mStFullscreenOnly;
    private MaterialSwitch mStBlacklist;
    private MaterialSwitch mStWhitelist;
    /** 总开关 */
    private MaterialSwitch mStEnableFloating;
    /** 避免互斥逻辑联动 setChecked 时重复触发监听 */
    private boolean mUpdatingFilterSwitches = false;
    /** Shizuku 未启动时置 true，服务启动后自动补一次授权申请 */
    private boolean mShizukuRequesting = false;

    private final Shizuku.OnRequestPermissionResultListener mShizukuPermissionListener =
            new Shizuku.OnRequestPermissionResultListener() {
                @Override
                public void onRequestPermissionResult(int requestCode, int grantResult) {
                    if (requestCode != REQUEST_SHIZUKU_PERMISSION) {
                        return;
                    }

                    if (grantResult == PackageManager.PERMISSION_GRANTED) {
                        ToastUtil.showToast(MainActivity.this, getString(R.string.privilege_shizuku_granted));
                    } else {
                        ToastUtil.showToast(MainActivity.this, getString(R.string.privilege_shizuku_denied));
                    }
                    updatePrivilegeStatus();
                }
            };

    /** Shizuku 服务启动后（收到 Binder）自动申请授权 */
    private final Shizuku.OnBinderReceivedListener mBinderReceivedListener =
            new Shizuku.OnBinderReceivedListener() {
                @Override
                public void onBinderReceived() {
                    if (mShizukuRequesting) {
                        mShizukuRequesting = false;
                        try {
                            Shizuku.requestPermission(REQUEST_SHIZUKU_PERMISSION);
                        } catch (Throwable t) {
                            LogUtil.e("requestPermission after binder received " + t.getMessage());
                        }
                    }
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            updatePrivilegeStatus();
                        }
                    });
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        SharedPreferencesUtil.initSharedPreferences(MainActivity.this);
        final ClockInfo clockInfo = SharedPreferencesUtil.getClockInfo(MainActivity.this);

        // ===== 时钟大小 =====
        mTVClockSize = (TextView) findViewById(R.id.tv_clocksize_value);
        mSliderClockSize = (Slider) findViewById(R.id.slider_clocksize);
        mSliderClockSize.setValue(clamp(clockInfo.getTextSize(),
                mSliderClockSize.getValueFrom(), mSliderClockSize.getValueTo()));
        updateSizeLabel(clockInfo.getTextSize());
        mSliderClockSize.addOnChangeListener(new Slider.OnChangeListener() {
            @Override
            public void onValueChange(Slider slider, float value, boolean fromUser) {
                int size = (int) value;
                // 每次取最新持久化数据，只改样式字段，避免把缓存的旧坐标写回去
                ClockInfo fresh = SharedPreferencesUtil.getClockInfo(MainActivity.this);
                fresh.setTextSize(size);
                SharedPreferencesUtil.setClockInfo(MainActivity.this, fresh);
                EventBus.getDefault().post(new UpdateClockViewEvent(fresh));
                updateSizeLabel(size);
            }
        });

        // ===== 文字透明度 =====
        mTVClockAlpha = (TextView) findViewById(R.id.tv_clockalpha_value);
        mSliderClockAlpha = (Slider) findViewById(R.id.slider_clockalpha);
        mSliderClockAlpha.setValue(clamp(clockInfo.getTextAlpha(),
                mSliderClockAlpha.getValueFrom(), mSliderClockAlpha.getValueTo()));
        updateAlphaLabel(clockInfo.getTextAlpha());
        mSliderClockAlpha.addOnChangeListener(new Slider.OnChangeListener() {
            @Override
            public void onValueChange(Slider slider, float value, boolean fromUser) {
                int alpha = (int) value;
                ClockInfo fresh = SharedPreferencesUtil.getClockInfo(MainActivity.this);
                fresh.setTextAlpha(alpha);
                SharedPreferencesUtil.setClockInfo(MainActivity.this, fresh);
                EventBus.getDefault().post(new UpdateClockViewEvent(fresh));
                updateAlphaLabel(alpha);
            }
        });

        // ===== 总开关：启用悬浮窗 =====
        mStEnableFloating = (MaterialSwitch) findViewById(R.id.st_enable_floating);
        mStEnableFloating.setChecked(SharedPreferencesUtil.isFloatingEnabled(MainActivity.this));
        syncDependentSettingsEnabled(mStEnableFloating.isChecked());
        mStEnableFloating.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                onFloatingSwitchChanged(isChecked);
            }
        });

        // ===== 点击返回桌面 =====
        MaterialSwitch switchClickToHome = (MaterialSwitch) findViewById(R.id.st_click_to_home);
        switchClickToHome.setChecked(SharedPreferencesUtil.isClickClockToHome(MainActivity.this));
        switchClickToHome.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                SharedPreferencesUtil.setClickClockToHome(MainActivity.this, isChecked);
            }
        });

        // ===== 开机自动启动 =====
        MaterialSwitch switchAutoStart = (MaterialSwitch) findViewById(R.id.st_auto_start);
        switchAutoStart.setChecked(SharedPreferencesUtil.isAutoStartOnBoot(MainActivity.this));
        switchAutoStart.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                SharedPreferencesUtil.setAutoStartOnBoot(MainActivity.this, isChecked);
            }
        });

        // ===== 竖屏显示秒 =====
        MaterialSwitch switchSecondsPortrait = (MaterialSwitch) findViewById(R.id.st_show_seconds_portrait);
        switchSecondsPortrait.setChecked(SharedPreferencesUtil.isShowSecondsPortrait(MainActivity.this));
        switchSecondsPortrait.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                SharedPreferencesUtil.setShowSecondsPortrait(MainActivity.this, isChecked);
                EventBus.getDefault().post(new UpdateSecondsFormatEvent(
                        isChecked, SharedPreferencesUtil.isShowSecondsLandscape(MainActivity.this)));
            }
        });

        // ===== 横屏显示秒 =====
        MaterialSwitch switchSecondsLandscape = (MaterialSwitch) findViewById(R.id.st_show_seconds_landscape);
        switchSecondsLandscape.setChecked(SharedPreferencesUtil.isShowSecondsLandscape(MainActivity.this));
        switchSecondsLandscape.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                SharedPreferencesUtil.setShowSecondsLandscape(MainActivity.this, isChecked);
                EventBus.getDefault().post(new UpdateSecondsFormatEvent(
                        SharedPreferencesUtil.isShowSecondsPortrait(MainActivity.this), isChecked));
            }
        });

        initPrivilegeSection();
        initFullscreenSwitch();
        initFilterSwitches();

        checkOverlayPermission();
    }

    private static float clamp(float v, float min, float max) {
        return Math.min(max, Math.max(min, v));
    }

    private void updateSizeLabel(int size) {
        mTVClockSize.setText(String.valueOf(size));
    }

    private void updateAlphaLabel(int alpha) {
        mTVClockAlpha.setText(String.valueOf(alpha));
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePrivilegeStatus();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        try {
            Shizuku.removeRequestPermissionResultListener(mShizukuPermissionListener);
            Shizuku.removeBinderReceivedListener(mBinderReceivedListener);
        } catch (Throwable t) {
            LogUtil.e("remove shizuku listeners " + t.getMessage());
        }

        // 常驻型应用：离开设置页不再停止悬浮服务。
        // 服务的停止只由「启用悬浮窗」总开关显式控制，避免退出页面导致时钟消失。
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == 0) {
            if (!Settings.canDrawOverlays(this)) {
                ToastUtil.showToast(MainActivity.this, getString(R.string.privilege_overlay_denied));
            } else {
                ToastUtil.showToast(MainActivity.this, getString(R.string.privilege_overlay_granted));
                startKeepAliveChain();
            }
        } else if (requestCode == REQUEST_PICK_BLACKLIST || requestCode == REQUEST_PICK_WHITELIST) {
            if (resultCode == RESULT_OK && data != null) {
                ArrayList<String> selected =
                        data.getStringArrayListExtra(AppListPickerActivity.EXTRA_SELECTED);
                saveList(requestCode == REQUEST_PICK_BLACKLIST,
                        selected != null ? selected : new ArrayList<String>());
            }
        }
    }

    private void checkOverlayPermission() {
        // 总开关关闭时 app 功能全部停用，不请求权限也不拉起服务
        if (!SharedPreferencesUtil.isFloatingEnabled(MainActivity.this)) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {//判断系统版本
            if (!Settings.canDrawOverlays(this)) {
                requestOverlayPermission();
            } else {
                startKeepAliveChain();
            }
        } else {
            startKeepAliveChain();
        }
    }

    private void requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            ToastUtil.showToast(MainActivity.this, getString(R.string.privilege_overlay_hint));
            startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())), 0);
        }
    }

    // ==================== 总开关 ====================

    /**
     * 启用悬浮窗总开关变化：
     * - 开启：拉起悬浮服务 + 巡检 + 高权限保活（无悬浮窗权限则先申请）；
     * - 关闭：停止悬浮服务并取消巡检/重建闹钟。
     * 本应用为常驻型，后台保活由总开关统一控制，不再单独提供开关。
     */
    private void onFloatingSwitchChanged(boolean enabled) {
        SharedPreferencesUtil.setFloatingEnabled(MainActivity.this, enabled);
        syncDependentSettingsEnabled(enabled);

        if (enabled) {
            if (KeepAliveUtil.canDrawOverlay(MainActivity.this)) {
                startKeepAliveChain();
            } else {
                // 授权回调里会再次走 startKeepAliveChain，那里有总开关门控
                requestOverlayPermission();
            }
        } else {
            stopKeepAliveChain();
        }
    }

    /** 总开关关闭时置灰其余设置项，避免用户误以为功能仍可用 */
    private void syncDependentSettingsEnabled(boolean enabled) {
        int[] dependentIds = {
                R.id.slider_clocksize, R.id.slider_clockalpha,
                R.id.st_click_to_home, R.id.st_auto_start,
                R.id.st_show_seconds_portrait, R.id.st_show_seconds_landscape,
                R.id.btn_request_privilege, R.id.st_fullscreen_only,
                R.id.st_blacklist, R.id.btn_edit_blacklist,
                R.id.st_whitelist, R.id.btn_edit_whitelist
        };
        for (int id : dependentIds) {
            View v = findViewById(id);
            if (v != null) {
                v.setEnabled(enabled);
            }
        }
    }

    /**
     * 启动完整保活链路：悬浮服务 + 定时巡检 + 高权限保活。
     * 总开关未启用时不启动。
     */
    private void startKeepAliveChain() {
        if (!SharedPreferencesUtil.isFloatingEnabled(MainActivity.this)) {
            return;
        }
        Util.startService(MainActivity.this, FloatingService.class);
        KeepAliveUtil.scheduleWatchdog(MainActivity.this);
        KeepAliveUtil.applyPrivilegedKeepAlive(MainActivity.this);
    }

    /** 停止保活链路：停服务 + 取消巡检 + 取消重建闹钟 */
    private void stopKeepAliveChain() {
        Util.stopService(MainActivity.this, FloatingService.class);
        KeepAliveUtil.cancelWatchdog(MainActivity.this);
        KeepAliveUtil.cancelRestartAlarm(MainActivity.this);
    }

    // ==================== 高权限区域 ====================

    private void initPrivilegeSection() {
        mTVPrivilegeStatus = (TextView) findViewById(R.id.tv_privilege_status);
        mBtnRequestPrivilege = (MaterialButton) findViewById(R.id.btn_request_privilege);

        try {
            Shizuku.addRequestPermissionResultListener(mShizukuPermissionListener);
        } catch (Throwable t) {
            LogUtil.e("addRequestPermissionResultListener " + t.getMessage());
        }

        mBtnRequestPrivilege.setOnClickListener(new android.view.View.OnClickListener() {
            @Override
            public void onClick(android.view.View v) {
                if (Util.isFastClick()) {
                    return;
                }
                requestPrivilege();
            }
        });

        updatePrivilegeStatus();
    }

    private void initFullscreenSwitch() {
        mStFullscreenOnly = (MaterialSwitch) findViewById(R.id.st_fullscreen_only);
        mStFullscreenOnly.setChecked(SharedPreferencesUtil.isOnlyShowInFullscreen(MainActivity.this));
        mStFullscreenOnly.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                SharedPreferencesUtil.setOnlyShowInFullscreen(MainActivity.this, isChecked);
                EventBus.getDefault().post(new UpdateShowModeEvent(isChecked,
                        SharedPreferencesUtil.getFilterMode(MainActivity.this)));
            }
        });
    }

    // ==================== 黑/白名单过滤 ====================

    /**
     * 黑名单/白名单模式开关：
     * - 两个都不开 = 不过滤；
     * - 开启其中一个会自动关闭另一个（互斥）；
     * - 开启需要高权限（前台应用检测依赖 Shizuku/Root 执行 dumpsys）。
     */
    private void initFilterSwitches() {
        mStBlacklist = (MaterialSwitch) findViewById(R.id.st_blacklist);
        mStWhitelist = (MaterialSwitch) findViewById(R.id.st_whitelist);
        syncFilterSwitchStates(SharedPreferencesUtil.getFilterMode(MainActivity.this));

        CompoundButton.OnCheckedChangeListener filterListener = new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (mUpdatingFilterSwitches) {
                    return;
                }
                int currentMode = SharedPreferencesUtil.getFilterMode(MainActivity.this);
                int mode;
                if (!isChecked) {
                    // 关闭：仅当关闭的正是当前生效的模式时才清空，避免把另一个已开启的模式关掉
                    boolean isCurrentBlack = buttonView == mStBlacklist
                            && currentMode == SharedPreferencesUtil.FILTER_MODE_BLACKLIST;
                    boolean isCurrentWhite = buttonView == mStWhitelist
                            && currentMode == SharedPreferencesUtil.FILTER_MODE_WHITELIST;
                    if (!isCurrentBlack && !isCurrentWhite) {
                        return;
                    }
                    mode = SharedPreferencesUtil.FILTER_MODE_NONE;
                } else {
                    if (!PrivilegeUtil.hasAnyPrivilege()) {
                        ToastUtil.showToast(MainActivity.this,
                                getString(R.string.filter_privilege_required));
                        mUpdatingFilterSwitches = true;
                        buttonView.setChecked(false);
                        mUpdatingFilterSwitches = false;
                        return;
                    }
                    mode = buttonView == mStBlacklist
                            ? SharedPreferencesUtil.FILTER_MODE_BLACKLIST
                            : SharedPreferencesUtil.FILTER_MODE_WHITELIST;
                }
                applyFilterMode(mode);
            }
        };
        mStBlacklist.setOnCheckedChangeListener(filterListener);
        mStWhitelist.setOnCheckedChangeListener(filterListener);

        findViewById(R.id.btn_edit_blacklist).setOnClickListener(new android.view.View.OnClickListener() {
            @Override
            public void onClick(android.view.View v) {
                openAppPicker(true);
            }
        });
        findViewById(R.id.btn_edit_whitelist).setOnClickListener(new android.view.View.OnClickListener() {
            @Override
            public void onClick(android.view.View v) {
                openAppPicker(false);
            }
        });
    }

    private void syncFilterSwitchStates(int mode) {
        mUpdatingFilterSwitches = true;
        mStBlacklist.setChecked(mode == SharedPreferencesUtil.FILTER_MODE_BLACKLIST);
        mStWhitelist.setChecked(mode == SharedPreferencesUtil.FILTER_MODE_WHITELIST);
        mUpdatingFilterSwitches = false;
    }

    private void applyFilterMode(int mode) {
        SharedPreferencesUtil.setFilterMode(MainActivity.this, mode);
        syncFilterSwitchStates(mode);
        EventBus.getDefault().post(new UpdateShowModeEvent(
                SharedPreferencesUtil.isOnlyShowInFullscreen(MainActivity.this), mode));
    }

    /**
     * 打开应用选择二级页面，把当前名单带入，选完回来保存。
     */
    private void openAppPicker(final boolean blacklist) {
        ClockInfo fresh = SharedPreferencesUtil.getClockInfo(MainActivity.this);
        List<String> list = blacklist ? fresh.getBlackList() : fresh.getWhiteList();

        Intent intent = new Intent(MainActivity.this, AppListPickerActivity.class);
        intent.putExtra(AppListPickerActivity.EXTRA_IS_BLACKLIST, blacklist);
        intent.putStringArrayListExtra(AppListPickerActivity.EXTRA_SELECTED,
                new ArrayList<>(list != null ? list : new ArrayList<String>()));
        startActivityForResult(intent,
                blacklist ? REQUEST_PICK_BLACKLIST : REQUEST_PICK_WHITELIST);
    }

    private void saveList(boolean blacklist, List<String> packages) {
        List<String> result = new ArrayList<>();
        for (String pkg : packages) {
            String trimmed = pkg == null ? "" : pkg.trim();
            if (!trimmed.isEmpty() && !result.contains(trimmed)) {
                result.add(trimmed);
            }
        }

        // 每次取最新持久化数据，只改名单字段，避免把缓存的旧数据写回去
        ClockInfo fresh = SharedPreferencesUtil.getClockInfo(MainActivity.this);
        if (blacklist) {
            fresh.setBlackList(result);
        } else {
            fresh.setWhiteList(result);
        }
        SharedPreferencesUtil.setClockInfo(MainActivity.this, fresh);
        EventBus.getDefault().post(new UpdateClockViewEvent(fresh));
        ToastUtil.showToast(MainActivity.this, getString(R.string.edit_list_saved));
    }

    /**
     * 请求更高权限：优先 Shizuku，Shizuku 不可用时回退到 Root。
     */
    private void requestPrivilege() {
        // 已有高权限，直接提示
        if (PrivilegeUtil.isShizukuGranted() || PrivilegeUtil.isRootAvailable()) {
            updatePrivilegeStatus();
            ToastUtil.showToast(MainActivity.this, getString(R.string.privilege_already_granted));
            return;
        }

        // Shizuku 服务运行中 → 申请 Shizuku 授权
        if (PrivilegeUtil.isShizukuAlive()) {
            try {
                Shizuku.requestPermission(REQUEST_SHIZUKU_PERMISSION);
                return; // 结果在 onRequestPermissionResult 中处理
            } catch (Throwable t) {
                LogUtil.e("Shizuku.requestPermission " + t.getMessage());
            }
        }

        // Shizuku 已安装但服务未启动 → 打开 Shizuku，等用户启动后自动申请
        if (PrivilegeUtil.isShizukuInstalled(this)) {
            ToastUtil.showToast(MainActivity.this, getString(R.string.privilege_shizuku_start_hint));
            PrivilegeUtil.launchShizuku(this);
            mShizukuRequesting = true;
            try {
                Shizuku.addBinderReceivedListenerSticky(mBinderReceivedListener);
            } catch (Throwable t) {
                LogUtil.e("addBinderReceivedListenerSticky " + t.getMessage());
            }
            return;
        }

        // 没有 Shizuku → 尝试 Root（执行 su 会触发授权弹窗）
        ToastUtil.showToast(MainActivity.this, getString(R.string.privilege_root_requesting));
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean root = PrivilegeUtil.queryRootNow();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        updatePrivilegeStatus();
                        ToastUtil.showToast(MainActivity.this,
                                getString(root ? R.string.privilege_root_granted : R.string.privilege_root_denied));
                    }
                });
            }
        }).start();
    }

    private void updatePrivilegeStatus() {
        if (mTVPrivilegeStatus == null) {
            return;
        }

        String status;
        if (PrivilegeUtil.isShizukuGranted()) {
            status = getString(R.string.privilege_status_shizuku);
        } else if (PrivilegeUtil.isRootAvailable()) {
            status = getString(R.string.privilege_status_root);
        } else if (PrivilegeUtil.isShizukuAlive()) {
            status = getString(R.string.privilege_status_shizuku_ungranted);
        } else {
            status = getString(R.string.privilege_status_none);
        }

        mTVPrivilegeStatus.setText(getString(R.string.privilege_current_status) + status);
    }
}
