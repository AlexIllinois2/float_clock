package com.github.AlexIllinois2.float_clock.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

public class SharedPreferencesUtil {
    public static final String PREFERENCES_NAME = "com.avatarmind.floatclock_preferences";
    public static final String CLOCKINFO = "clockinfo";
    public static final String ONLY_SHOW_IN_FULLSCREEN = "onlyShowInFullscreen";
    /** 过滤模式：0=不启用，1=黑名单模式，2=白名单模式（两者互斥，可同时关闭） */
    public static final String FILTER_MODE = "filterMode";
    /** 点击悬浮时钟是否返回桌面 */
    public static final String CLICK_CLOCK_TO_HOME = "clickClockToHome";
    /** 开机是否自动启动悬浮时钟 */
    public static final String AUTO_START_ON_BOOT = "autoStartOnBoot";
    /** 总开关：是否启用悬浮窗。关闭时整个 app 功能停用、常驻服务禁用 */
    public static final String FLOATING_ENABLED = "floatingEnabled";
    /** 竖屏时悬浮时钟是否显示秒 */
    public static final String SHOW_SECONDS_PORTRAIT = "showSecondsPortrait";
    /** 横屏时悬浮时钟是否显示秒 */
    public static final String SHOW_SECONDS_LANDSCAPE = "showSecondsLandscape";
    public static final int FILTER_MODE_NONE = 0;
    public static final int FILTER_MODE_BLACKLIST = 1;
    public static final int FILTER_MODE_WHITELIST = 2;

    public static void initSharedPreferences(Context context) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            SharedPreferences.Editor sharedPreferencesEditor = sharedPreferences.edit();

            if (sharedPreferencesEditor == null) {
                return;
            }

            if (!sharedPreferences.contains(CLOCKINFO)) {
                sharedPreferencesEditor.putString(CLOCKINFO, ClockInfo.getDefault());
                sharedPreferencesEditor.apply();
            }

            if (!sharedPreferences.contains(ONLY_SHOW_IN_FULLSCREEN)) {
                sharedPreferencesEditor.putBoolean(ONLY_SHOW_IN_FULLSCREEN, false);
                sharedPreferencesEditor.apply();
            }

            if (!sharedPreferences.contains(FILTER_MODE)) {
                sharedPreferencesEditor.putInt(FILTER_MODE, FILTER_MODE_NONE);
                sharedPreferencesEditor.apply();
            }

            if (!sharedPreferences.contains(CLICK_CLOCK_TO_HOME)) {
                sharedPreferencesEditor.putBoolean(CLICK_CLOCK_TO_HOME, true);
                sharedPreferencesEditor.apply();
            }

            if (!sharedPreferences.contains(AUTO_START_ON_BOOT)) {
                // 常驻型应用：默认开启开机自启
                sharedPreferencesEditor.putBoolean(AUTO_START_ON_BOOT, true);
                sharedPreferencesEditor.apply();
            }

            if (!sharedPreferences.contains(FLOATING_ENABLED)) {
                // 总开关默认关闭：用户主动开启后本 app 功能才生效
                sharedPreferencesEditor.putBoolean(FLOATING_ENABLED, false);
                sharedPreferencesEditor.apply();
            }

            if (!sharedPreferences.contains(SHOW_SECONDS_PORTRAIT)) {
                // 竖屏默认显示秒
                sharedPreferencesEditor.putBoolean(SHOW_SECONDS_PORTRAIT, true);
                sharedPreferencesEditor.apply();
            }

            if (!sharedPreferences.contains(SHOW_SECONDS_LANDSCAPE)) {
                // 横屏默认显示秒
                sharedPreferencesEditor.putBoolean(SHOW_SECONDS_LANDSCAPE, true);
                sharedPreferencesEditor.apply();
            }
        }
    }

    public static ClockInfo getClockInfo(Context context) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            String clockInfo = sharedPreferences.getString(CLOCKINFO, ClockInfo.getDefault());
            if (!TextUtils.isEmpty(clockInfo)) {
                return ClockInfo.getClockInfo(clockInfo);
            }
        }

        return null;
    }

    public static void setClockInfo(Context context, ClockInfo clockInfo) {
        if (context != null && clockInfo != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            SharedPreferences.Editor sharedPreferencesEditor = sharedPreferences.edit();

            sharedPreferencesEditor.putString(CLOCKINFO, clockInfo.getString());
            sharedPreferencesEditor.apply();
        }
    }

    public static boolean isOnlyShowInFullscreen(Context context) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            return sharedPreferences.getBoolean(ONLY_SHOW_IN_FULLSCREEN, false);
        }

        return false;
    }

    public static void setOnlyShowInFullscreen(Context context, boolean ret) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            SharedPreferences.Editor sharedPreferencesEditor = sharedPreferences.edit();

            sharedPreferencesEditor.putBoolean(ONLY_SHOW_IN_FULLSCREEN, ret);
            sharedPreferencesEditor.apply();
        }
    }

    public static int getFilterMode(Context context) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            return sharedPreferences.getInt(FILTER_MODE, FILTER_MODE_NONE);
        }

        return FILTER_MODE_NONE;
    }

    public static void setFilterMode(Context context, int mode) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            SharedPreferences.Editor sharedPreferencesEditor = sharedPreferences.edit();

            sharedPreferencesEditor.putInt(FILTER_MODE, mode);
            sharedPreferencesEditor.apply();
        }
    }

    public static boolean isClickClockToHome(Context context) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            return sharedPreferences.getBoolean(CLICK_CLOCK_TO_HOME, true);
        }

        return true;
    }

    public static void setClickClockToHome(Context context, boolean ret) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            SharedPreferences.Editor sharedPreferencesEditor = sharedPreferences.edit();

            sharedPreferencesEditor.putBoolean(CLICK_CLOCK_TO_HOME, ret);
            sharedPreferencesEditor.apply();
        }
    }

    public static boolean isAutoStartOnBoot(Context context) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            return sharedPreferences.getBoolean(AUTO_START_ON_BOOT, false);
        }

        return false;
    }

    public static void setAutoStartOnBoot(Context context, boolean ret) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            SharedPreferences.Editor sharedPreferencesEditor = sharedPreferences.edit();

            sharedPreferencesEditor.putBoolean(AUTO_START_ON_BOOT, ret);
            sharedPreferencesEditor.apply();
        }
    }

    /** 总开关：是否启用悬浮窗（关闭时 app 全部功能停用） */
    public static boolean isFloatingEnabled(Context context) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            return sharedPreferences.getBoolean(FLOATING_ENABLED, false);
        }
        return false;
    }

    public static void setFloatingEnabled(Context context, boolean ret) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            SharedPreferences.Editor sharedPreferencesEditor = sharedPreferences.edit();

            sharedPreferencesEditor.putBoolean(FLOATING_ENABLED, ret);
            sharedPreferencesEditor.apply();
        }
    }

    /** 竖屏时悬浮时钟是否显示秒（默认开） */
    public static boolean isShowSecondsPortrait(Context context) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            return sharedPreferences.getBoolean(SHOW_SECONDS_PORTRAIT, true);
        }
        return true;
    }

    public static void setShowSecondsPortrait(Context context, boolean ret) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            SharedPreferences.Editor sharedPreferencesEditor = sharedPreferences.edit();

            sharedPreferencesEditor.putBoolean(SHOW_SECONDS_PORTRAIT, ret);
            sharedPreferencesEditor.apply();
        }
    }

    /** 横屏时悬浮时钟是否显示秒（默认开） */
    public static boolean isShowSecondsLandscape(Context context) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            return sharedPreferences.getBoolean(SHOW_SECONDS_LANDSCAPE, true);
        }
        return true;
    }

    public static void setShowSecondsLandscape(Context context, boolean ret) {
        if (context != null) {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            SharedPreferences.Editor sharedPreferencesEditor = sharedPreferences.edit();

            sharedPreferencesEditor.putBoolean(SHOW_SECONDS_LANDSCAPE, ret);
            sharedPreferencesEditor.apply();
        }
    }
}
