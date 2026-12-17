package com.github.AlexIllinois2.float_clock.util.event;

import com.github.AlexIllinois2.float_clock.util.SharedPreferencesUtil;

/**
 * 悬浮窗显示模式变更事件：
 * onlyShowInFullscreen 为 true 时，悬浮时钟仅在状态栏隐藏（全屏）时显示；
 * filterMode 为黑/白名单模式（见 SharedPreferencesUtil.FILTER_MODE_*），
 * 非 NONE 时悬浮时钟仅在"符合名单条件的前台应用全屏"时显示。
 */
public class UpdateShowModeEvent {
    private final boolean onlyShowInFullscreen;
    private final int filterMode;

    public UpdateShowModeEvent(boolean onlyShowInFullscreen) {
        this(onlyShowInFullscreen, SharedPreferencesUtil.FILTER_MODE_NONE);
    }

    public UpdateShowModeEvent(boolean onlyShowInFullscreen, int filterMode) {
        this.onlyShowInFullscreen = onlyShowInFullscreen;
        this.filterMode = filterMode;
    }

    public boolean isOnlyShowInFullscreen() {
        return onlyShowInFullscreen;
    }

    public int getFilterMode() {
        return filterMode;
    }
}
