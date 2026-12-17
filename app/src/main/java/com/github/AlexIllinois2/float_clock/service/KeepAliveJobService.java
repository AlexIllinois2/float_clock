package com.github.AlexIllinois2.float_clock.service;

import android.app.job.JobParameters;
import android.app.job.JobService;

import com.github.AlexIllinois2.float_clock.util.KeepAliveUtil;
import com.github.AlexIllinois2.float_clock.util.LogUtil;
import com.github.AlexIllinois2.float_clock.util.SharedPreferencesUtil;

/**
 * 定时巡检：每 15 分钟检查悬浮服务是否还在，不在就补拉，并重施高权限保活命令。
 * JobScheduler 由系统统一管理，比常驻 Timer / 前台 Self-kill 更省电、更不易被清理。
 */
public class KeepAliveJobService extends JobService {

    @Override
    public boolean onStartJob(final JobParameters params) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean floatingEnabled = SharedPreferencesUtil.isFloatingEnabled(getApplicationContext());
                boolean keepAliveEnabled = SharedPreferencesUtil.isRunInBackground(getApplicationContext());
                boolean overlayGranted = KeepAliveUtil.canDrawOverlay(getApplicationContext());
                boolean running = KeepAliveUtil.isServiceRunning(getApplicationContext(), FloatingService.class);

                LogUtil.i("KeepAliveJob: floating=" + floatingEnabled
                        + ", enabled=" + keepAliveEnabled
                        + ", overlay=" + overlayGranted + ", running=" + running);

                if (floatingEnabled && keepAliveEnabled && overlayGranted && !running) {
                    KeepAliveUtil.startService(getApplicationContext());
                }
                if (floatingEnabled && keepAliveEnabled && overlayGranted) {
                    KeepAliveUtil.applyPrivilegedKeepAlive(getApplicationContext());
                }
                // 任务是一次性的，jobFinished 后由 KeepAliveUtil 的周期 schedule 继续下一轮
                jobFinished(params, false);
            }
        }, "keepalive-job").start();
        // true 表示工作异步进行，完成后由 jobFinished 通知系统
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        // 停止后不重试；下一个周期会重新巡检
        return false;
    }
}
