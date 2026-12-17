package com.github.AlexIllinois2.float_clock.util;

import android.content.Context;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;

/**
 * 前台应用包名检测工具（需要高权限：Shizuku 或 Root）。
 * <p>
 * 通过 shell 执行 dumpsys，优先解析 mResumedActivity（当前 resumed 的 Activity），
 * 解析不到时回退解析 mCurrentFocus（当前焦点窗口），
 * 从输出中提取形如 "com.example.pkg/..." 的包名。
 * <p>
 * 注意：涉及 shell 执行和阻塞 IO，<b>必须在子线程调用</b>。
 */
public final class ForegroundUtil {
    /** 匹配包名片段：形如 "com.example.app/"（后面跟类名） */
    private static final Pattern PACKAGE_PATTERN =
            Pattern.compile("([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_\\-]+)+)\\s*/");

    private static final String CMD =
            "dumpsys activity activities | grep mResumedActivity || dumpsys window | grep mCurrentFocus";

    private ForegroundUtil() {
    }

    /**
     * 获取前台应用包名；失败时返回 null。
     * 优先走 Shizuku（已授权时），否则走 Root（首次调用会触发 su 授权弹窗并缓存结果）。
     */
    public static String getForegroundPackage(Context context) {
        String output = execByShizuku();
        if (TextUtils.isEmpty(output)) {
            output = execByRoot(context);
        }
        return parsePackage(output);
    }

    /** 通过 Shizuku 执行命令（IShizukuService.newProcess，需要 Shizuku 已授权） */
    private static String execByShizuku() {
        if (!PrivilegeUtil.isShizukuGranted()) {
            return null;
        }
        IRemoteProcess process = null;
        try {
            IBinder binder = new ShizukuBinderWrapper(Shizuku.getBinder());
            IShizukuService service = IShizukuService.Stub.asInterface(binder);
            process = service.newProcess(new String[]{"/system/bin/sh", "-c", CMD}, null, null);
            return readStream(new ParcelFileDescriptor.AutoCloseInputStream(process.getInputStream()),
                    process.waitFor());
        } catch (Throwable t) {
            LogUtil.e("execByShizuku " + t.getMessage());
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

    /** 通过 Root 执行命令（su -c，管道在 su 调起的 shell 中生效） */
    private static String execByRoot(Context context) {
        if (!PrivilegeUtil.isRootAvailable()) {
            // 首次检测会触发 su 授权弹窗（子线程调用），结果会被缓存
            PrivilegeUtil.queryRootNow();
            if (!PrivilegeUtil.isRootAvailable()) {
                return null;
            }
        }
        Process process = null;
        try {
            process = Runtime.getRuntime().exec(new String[]{"su", "-c", CMD});
            return readStream(process.getInputStream(), process.waitFor());
        } catch (Throwable t) {
            LogUtil.e("execByRoot " + t.getMessage());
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

    private static String readStream(InputStream in, int ignoredExitCode) {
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
            LogUtil.e("readStream " + e.getMessage());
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

    /** 从 dumpsys 输出中解析前台应用包名 */
    private static String parsePackage(String output) {
        if (TextUtils.isEmpty(output)) {
            return null;
        }
        Matcher matcher = PACKAGE_PATTERN.matcher(output);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }
}
