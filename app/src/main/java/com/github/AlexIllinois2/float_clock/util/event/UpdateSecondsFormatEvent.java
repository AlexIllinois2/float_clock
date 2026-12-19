package com.github.AlexIllinois2.float_clock.util.event;

/**
 * 秒显示开关变更事件：
 * showSecondsPortrait 为竖屏时是否显示秒，
 * showSecondsLandscape 为横屏时是否显示秒。
 */
public class UpdateSecondsFormatEvent {
    private final boolean showSecondsPortrait;
    private final boolean showSecondsLandscape;

    public UpdateSecondsFormatEvent(boolean showSecondsPortrait, boolean showSecondsLandscape) {
        this.showSecondsPortrait = showSecondsPortrait;
        this.showSecondsLandscape = showSecondsLandscape;
    }

    public boolean isShowSecondsPortrait() {
        return showSecondsPortrait;
    }

    public boolean isShowSecondsLandscape() {
        return showSecondsLandscape;
    }
}
