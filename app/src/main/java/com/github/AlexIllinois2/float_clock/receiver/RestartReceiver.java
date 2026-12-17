package com.github.AlexIllinois2.float_clock.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.github.AlexIllinois2.float_clock.util.KeepAliveUtil;
import com.github.AlexIllinois2.float_clock.util.LogUtil;
import com.github.AlexIllinois2.float_clock.util.SharedPreferencesUtil;

/**
 * 接收一次性重建闹钟：服务被划掉 / 启动失败后，延迟重新拉起悬浮服务。
 * 由 KeepAliveUtil.scheduleRestartAlarm 以显式广播方式触发。
 */
public class RestartReceiver extends BroadcastReceiver {
    public static final String ACTION_RESTART = "com.github.AlexIllinois2.float_clock.action.RESTART";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_RESTART.equals(intent.getAction())) {
            return;
        }
        Context app = context.getApplicationContext();
        SharedPreferencesUtil.initSharedPreferences(app);

        // 总开关关闭后不再重建服务（含 START_STICKY 场景的兜底闹钟）
        if (!SharedPreferencesUtil.isFloatingEnabled(app)) {
            LogUtil.i("RestartReceiver: floating window disabled, skip");
            return;
        }
        if (!SharedPreferencesUtil.isRunInBackground(app)
                || !KeepAliveUtil.canDrawOverlay(app)) {
            LogUtil.i("RestartReceiver: keep-alive disabled or no overlay, skip");
            return;
        }
        if (KeepAliveUtil.isServiceRunning(app, com.github.AlexIllinois2.float_clock.service.FloatingService.class)) {
            LogUtil.i("RestartReceiver: service already running, skip");
            return;
        }
        LogUtil.i("RestartReceiver: restart FloatingService");
        KeepAliveUtil.startService(app);
    }
}
