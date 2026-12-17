package com.github.AlexIllinois2.float_clock.util;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import java.io.BufferedReader;
import java.io.InputStreamReader;

import rikka.shizuku.Shizuku;

/**
 * 高权限（Shizuku / Root）检测工具。
 * <p>
 * Shizuku：要求设备上运行着 Shizuku 服务（Binder 存活）且已授权；
 * Root：通过执行 {@code su -c id} 并检查输出中是否包含 uid=0 来判断。
 */
public final class PrivilegeUtil {
    public static final int MODE_NONE = 0;
    public static final int MODE_SHIZUKU = 1;
    public static final int MODE_ROOT = 2;

    public static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";

    /** Root 检测结果缓存：null 表示尚未检测过 */
    private static volatile Boolean sRootAvailable = null;

    private PrivilegeUtil() {
    }

    /** Shizuku 服务是否正在运行（Binder 存活） */
    public static boolean isShizukuAlive() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            LogUtil.e("isShizukuAlive error " + t.getMessage());
            return false;
        }
    }

    /** Shizuku 是否已授权（需服务运行中） */
    public static boolean isShizukuGranted() {
        try {
            return isShizukuAlive()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            LogUtil.e("isShizukuGranted error " + t.getMessage());
            return false;
        }
    }

    /** 设备是否安装了 Shizuku 管理器 */
    public static boolean isShizukuInstalled(Context context) {
        try {
            return context.getPackageManager().getLaunchIntentForPackage(SHIZUKU_PACKAGE) != null;
        } catch (Exception e) {
            return false;
        }
    }

    /** 打开 Shizuku 管理器 */
    public static void launchShizuku(Context context) {
        try {
            Intent intent = context.getPackageManager().getLaunchIntentForPackage(SHIZUKU_PACKAGE);
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(intent);
            }
        } catch (Exception e) {
            LogUtil.e("launchShizuku error " + e.getMessage());
        }
    }

    /**
     * Root 是否可用（返回缓存结果，可能尚未检测，结果为 false）。
     * 首次检测请调用 {@link #queryRootNow()}。
     */
    public static boolean isRootAvailable() {
        Boolean value = sRootAvailable;
        return value != null && value;
    }

    /**
     * 立即检测 Root 是否可用。
     * 执行 {@code su -c id} 时，Superuser 管理器会弹出授权弹窗，因此
     * 该方法会阻塞直到用户做出选择，<b>必须在子线程调用</b>。
     */
    public static boolean queryRootNow() {
        boolean result = checkRootOnce();
        sRootAvailable = result;
        LogUtil.i("queryRootNow result " + result);
        return result;
    }

    private static boolean checkRootOnce() {
        Process process = null;
        try {
            process = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
            BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            reader.close();
            process.waitFor();
            return sb.toString().contains("uid=0");
        } catch (Exception e) {
            return false;
        } finally {
            if (process != null) {
                try {
                    process.destroy();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** 当前是否拥有任意一种高权限 */
    public static boolean hasAnyPrivilege() {
        return isShizukuGranted() || isRootAvailable();
    }
}
