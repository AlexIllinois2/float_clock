package com.github.AlexIllinois2.float_clock;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * 记录本 app 自身是否处于前台。
 * <p>
 * 悬浮服务与本 app 的 Activity 同进程，因此在 Application 里统一用
 * ActivityLifecycleCallbacks 统计「已 resumed 的 Activity 数量」即可准确判断
 * 本 app 是否前台；由于 Application.onCreate 早于任何 Activity，服务无论何时
 * 启动都能读到正确状态（不依赖 dumpsys/高权限）。
 */
public class FloatingClockApp extends Application {
    /** 已 resumed 的自身 Activity 数量；>0 表示本 app 在前台 */
    private static volatile int sResumedCount = 0;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<ForegroundListener> sListeners = new ArrayList<>();
    /** 退到后台的延迟通知，用于消除自身 Activity 切换时的短暂 0 值抖动 */
    private static Runnable sPendingBackground;

    public interface ForegroundListener {
        void onForegroundChanged(boolean inForeground);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            }

            @Override
            public void onActivityStarted(Activity activity) {
            }

            @Override
            public void onActivityResumed(Activity activity) {
                sResumedCount++;
                if (sResumedCount == 1) {
                    onEnterForeground();
                }
            }

            @Override
            public void onActivityPaused(Activity activity) {
                sResumedCount = Math.max(0, sResumedCount - 1);
                if (sResumedCount == 0) {
                    onEnterBackground();
                }
            }

            @Override
            public void onActivityStopped(Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
            }
        });
    }

    /** 本 app 是否有 Activity 处于前台（供悬浮服务实时查询） */
    public static boolean isInForeground() {
        return sResumedCount > 0;
    }

    public static void addForegroundListener(ForegroundListener listener) {
        if (listener != null && !sListeners.contains(listener)) {
            sListeners.add(listener);
        }
    }

    public static void removeForegroundListener(ForegroundListener listener) {
        if (listener != null) {
            sListeners.remove(listener);
        }
    }

    private static void onEnterForeground() {
        // 回到前台立即通知，并撤销尚未发出的「退后台」延迟通知
        if (sPendingBackground != null) {
            MAIN.removeCallbacks(sPendingBackground);
            sPendingBackground = null;
        }
        notifyListeners(true);
    }

    private static void onEnterBackground() {
        // 自身两个 Activity 之间切换会出现 1 -> 0 -> 1 的瞬时抖动，
        // 延迟一小段时间再确认，避免悬浮窗被反复隐藏/显示
        if (sPendingBackground != null) {
            MAIN.removeCallbacks(sPendingBackground);
        }
        sPendingBackground = new Runnable() {
            @Override
            public void run() {
                sPendingBackground = null;
                if (sResumedCount == 0) {
                    notifyListeners(false);
                }
            }
        };
        MAIN.postDelayed(sPendingBackground, 250);
    }

    private static void notifyListeners(final boolean inForeground) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                // 拷贝一份，避免监听回调里增删监听导致 ConcurrentModificationException
                for (ForegroundListener listener : new ArrayList<>(sListeners)) {
                    listener.onForegroundChanged(inForeground);
                }
            }
        });
    }
}
