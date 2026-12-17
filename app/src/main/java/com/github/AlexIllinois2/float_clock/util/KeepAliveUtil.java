package com.github.AlexIllinois2.float_clock.util;

import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.text.TextUtils;

import com.github.AlexIllinois2.float_clock.service.FloatingService;
import com.github.AlexIllinois2.float_clock.service.KeepAliveJobService;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;

import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;

/**
 * 常驻保活工具：集中封装「存活检测 / 拉起 / 定时巡检 / 重启闹钟 / 高权限保活命令」。
 * <p>
 * 保活是多重兜底，没有银弹：
 * 1. 前台服务（{@link FloatingService}）提高进程优先级——最有效的一环；
 * 2. START_STICKY + onTaskRemoved——被系统回收/划掉任务后重建；
 * 3. {@link KeepAliveJobService} 定时巡检——服务意外消失后补拉；
 * 4. 高权限下把本包加入 Doze 白名单、设为 active bucket、放开后台运行，
 *    显著降低被冻结/杀掉的概率。
 * <p>
 * 涉及 shell 执行的部分必须在子线程调用。
 */
public final class KeepAliveUtil {
    /** JobScheduler 巡检周期：15 分钟（系统允许的最短周期） */
    public static final long WATCHDOG_PERIOD_MS = 15 * 60 * 1000L;
    private static final int WATCHDOG_JOB_ID = 20261217;
    /** 划掉任务后延迟重建的闹钟 requestCode */
    private static final int RESTART_ALARM_REQUEST_CODE = 20261218;
    private static final long RESTART_DELAY_MS = 1500L;

    private KeepAliveUtil() {
    }

    // ==================== 存活检测 / 拉起 ====================

    /** 通过 ActivityManager 判断服务是否正在运行 */
    public static boolean isServiceRunning(Context context, Class<?> serviceClass) {
        if (context == null) {
            return false;
        }
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) {
                return false;
            }
            String target = serviceClass.getName();
            for (ActivityManager.RunningServiceInfo info : am.getRunningServices(Integer.MAX_VALUE)) {
                if (info != null && info.service != null && target.equals(info.service.getClassName())) {
                    return true;
                }
            }
        } catch (Throwable t) {
            LogUtil.e("isServiceRunning " + t.getMessage());
        }
        return false;
    }

    /** 是否已授予悬浮窗权限（无此权限服务无法添加悬浮窗，拉起无意义） */
    public static boolean canDrawOverlay(Context context) {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context);
    }

    /**
     * 尝试拉起悬浮服务：有悬浮窗权限时豁免 Android 8+ 后台启动限制。
     * 失败时安排一个闹钟兜底重建。
     */
    public static void startService(Context context) {
        if (context == null) {
            return;
        }
        // 总开关兜底：关闭后任何路径都不得拉起服务
        if (!SharedPreferencesUtil.isFloatingEnabled(context)) {
            LogUtil.i("KeepAliveUtil.startService: floating disabled, skip");
            return;
        }
        try {
            context.startService(new Intent(context, FloatingService.class));
        } catch (Throwable t) {
            // Android 8+ 后台启动限制等异常：用闹钟在稍后重试
            LogUtil.e("startService " + t.getMessage());
            scheduleRestartAlarm(context);
        }
    }

    /** 停止悬浮服务 */
    public static void stopService(Context context) {
        if (context == null) {
            return;
        }
        try {
            context.stopService(new Intent(context, FloatingService.class));
        } catch (Throwable t) {
            LogUtil.e("stopService " + t.getMessage());
        }
    }

    // ==================== 定时巡检 Job ====================

    /** 安排 15 分钟周期的巡检任务（开机后仍保留） */
    public static void scheduleWatchdog(Context context) {
        if (context == null) {
            return;
        }
        try {
            JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) {
                return;
            }
            JobInfo.Builder builder = new JobInfo.Builder(WATCHDOG_JOB_ID,
                    new ComponentName(context, KeepAliveJobService.class))
                    .setPeriodic(WATCHDOG_PERIOD_MS)
                    .setPersisted(true);
            int result = js.schedule(builder.build());
            LogUtil.i("scheduleWatchdog result=" + result);
        } catch (Throwable t) {
            LogUtil.e("scheduleWatchdog " + t.getMessage());
        }
    }

    /** 取消巡检任务（用户主动关闭常驻时调用） */
    public static void cancelWatchdog(Context context) {
        if (context == null) {
            return;
        }
        try {
            JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) {
                js.cancel(WATCHDOG_JOB_ID);
            }
        } catch (Throwable t) {
            LogUtil.e("cancelWatchdog " + t.getMessage());
        }
    }

    // ==================== 重启闹钟（划掉任务 / 启动失败兜底） ====================

    /** 安排一次性闹钟，延迟重建服务 */
    public static void scheduleRestartAlarm(Context context) {
        if (context == null) {
            return;
        }
        // 总开关关闭后不再安排任何重建闹钟
        if (!SharedPreferencesUtil.isFloatingEnabled(context)) {
            return;
        }
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            PendingIntent pi = buildRestartPendingIntent(context);
            long trigger = System.currentTimeMillis() + RESTART_DELAY_MS;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, trigger, pi);
            }
            LogUtil.i("scheduleRestartAlarm scheduled");
        } catch (Throwable t) {
            LogUtil.e("scheduleRestartAlarm " + t.getMessage());
        }
    }

    /** 取消尚未触发的重建闹钟 */
    public static void cancelRestartAlarm(Context context) {
        if (context == null) {
            return;
        }
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am != null) {
                am.cancel(buildRestartPendingIntent(context));
            }
        } catch (Throwable t) {
            LogUtil.e("cancelRestartAlarm " + t.getMessage());
        }
    }

    private static PendingIntent buildRestartPendingIntent(Context context) {
        Intent intent = new Intent(context, com.github.AlexIllinois2.float_clock.receiver.RestartReceiver.class);
        intent.setAction(com.github.AlexIllinois2.float_clock.receiver.RestartReceiver.ACTION_RESTART);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(context, RESTART_ALARM_REQUEST_CODE, intent, flags);
    }

    // ==================== 高权限保活命令 ====================

    /**
     * 有 Shizuku/Root 时执行保活命令（必须在子线程调用）：
     * - 把本包加入 Doze 白名单（待机/低电耗不冻结）；
     * - 设为 active bucket（避免 App Standby 限制）；
     * - 放开 RUN_IN_BACKGROUND。
     * 没有高权限时静默跳过；首次 Root 检测可能触发授权弹窗，故要求子线程。
     */
    public static void applyPrivilegedKeepAlive(Context context) {
        if (context == null) {
            return;
        }
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String pkg = app.getPackageName();
                String command = "cmd deviceidle whitelist +" + pkg + ";"
                        + "cmd appops set " + pkg + " RUN_IN_BACKGROUND allow;";
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    command += "am set-standby-bucket " + pkg + " active;";
                }
                String output = execByShizuku(command);
                if (TextUtils.isEmpty(output)) {
                    output = execByRoot(app, command);
                }
                LogUtil.i("applyPrivilegedKeepAlive done, output=" + output);
            }
        }, "keepalive-privilege").start();
    }

    /** 通过 Shizuku 执行命令（IShizukuService.newProcess，需已授权） */
    private static String execByShizuku(String command) {
        if (!PrivilegeUtil.isShizukuGranted()) {
            return null;
        }
        IRemoteProcess process = null;
        try {
            IBinder binder = new ShizukuBinderWrapper(Shizuku.getBinder());
            IShizukuService service = IShizukuService.Stub.asInterface(binder);
            process = service.newProcess(new String[]{"/system/bin/sh", "-c", command}, null, null);
            return readStream(new ParcelFileDescriptor.AutoCloseInputStream(process.getInputStream()));
        } catch (Throwable t) {
            LogUtil.e("keepalive execByShizuku " + t.getMessage());
            return null;
        } finally {
            if (process != null) {
                try {
                    process.destroy();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** 通过 Root 执行命令（su -c） */
    private static String execByRoot(Context context, String command) {
        if (!PrivilegeUtil.isRootAvailable()) {
            PrivilegeUtil.queryRootNow();
            if (!PrivilegeUtil.isRootAvailable()) {
                return null;
            }
        }
        Process process = null;
        try {
            process = Runtime.getRuntime().exec(new String[]{"su", "-c", command});
            return readStream(process.getInputStream());
        } catch (Throwable t) {
            LogUtil.e("keepalive execByRoot " + t.getMessage());
            return null;
        } finally {
            if (process != null) {
                try {
                    process.destroy();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static String readStream(InputStream in) {
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(in));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        } catch (Exception e) {
            LogUtil.e("keepalive readStream " + e.getMessage());
            return null;
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Exception ignored) {
                }
            }
        }
    }
}
