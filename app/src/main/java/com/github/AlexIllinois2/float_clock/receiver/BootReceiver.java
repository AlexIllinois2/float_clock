package com.github.AlexIllinois2.float_clock.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import com.github.AlexIllinois2.float_clock.service.FloatingService;
import com.github.AlexIllinois2.float_clock.util.KeepAliveUtil;
import com.github.AlexIllinois2.float_clock.util.LogUtil;
import com.github.AlexIllinois2.float_clock.util.SharedPreferencesUtil;

/**
 * 常驻保活广播：监听开机完成 / 应用更新 / 用户解锁，
 * 在满足「后台常驻」开关 + 悬浮窗权限时拉起悬浮时钟服务，并顺带安排定时巡检。
 *
 * <p>拥有 SYSTEM_ALERT_WINDOW（悬浮窗）权限的应用可豁免 Android 8.0+ 的后台启动服务限制，
 * 本应用在启动服务前必定先检查悬浮窗权限，因此使用 Context#startService 即可正常工作。
 *
 * <p>没有使用 LOCKED_BOOT_COMPLETED：解锁前 SharedPreferences（凭据加密）不可读、也无法
 * 正常添加悬浮窗；改用 USER_PRESENT（用户解锁后）作为更可靠的补拉时机。
 */
public class BootReceiver extends BroadcastReceiver {

    /** 开机后稍作延迟，等待桌面 / WindowManager 就绪后再添加悬浮窗，提升成功率 */
    private static final long START_DELAY_MS = 2000;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        String action = intent.getAction();
        boolean bootAction = Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action);
        boolean unlockAction = Intent.ACTION_USER_PRESENT.equals(action);
        if (!bootAction && !unlockAction) {
            return;
        }

        final Context appContext = context.getApplicationContext();
        SharedPreferencesUtil.initSharedPreferences(appContext);

        // 总开关：未启用悬浮窗时本 app 功能全部停用，不做任何拉起/保活
        if (!SharedPreferencesUtil.isFloatingEnabled(appContext)) {
            LogUtil.i("BootReceiver: floating window disabled, skip");
            return;
        }
        // 后台常驻关闭时不做任何保活
        if (!SharedPreferencesUtil.isRunInBackground(appContext)) {
            LogUtil.i("BootReceiver: keep-alive disabled, skip");
            return;
        }
        // 开机/更新场景额外尊重「开机自启」开关；解锁补拉不受其限制（服务可能只是被临时清理）
        if (bootAction && !SharedPreferencesUtil.isAutoStartOnBoot(appContext)) {
            LogUtil.i("BootReceiver: auto start disabled, skip");
            return;
        }

        // 没有悬浮窗权限时，服务即使启动也无法添加悬浮窗，直接跳过
        if (!KeepAliveUtil.canDrawOverlay(appContext)) {
            LogUtil.i("BootReceiver: overlay permission not granted, skip");
            return;
        }

        LogUtil.i("BootReceiver: schedule start on " + action);
        // 重新挂上定时巡检（开机后 JobScheduler 任务需要重建）
        KeepAliveUtil.scheduleWatchdog(appContext);
        if (KeepAliveUtil.isServiceRunning(appContext, FloatingService.class)) {
            KeepAliveUtil.applyPrivilegedKeepAlive(appContext);
            return;
        }

        long delay = unlockAction ? 0 : START_DELAY_MS;
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                KeepAliveUtil.startService(appContext);
            }
        }, delay);
    }
}
