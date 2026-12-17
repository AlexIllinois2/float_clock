package com.github.AlexIllinois2.float_clock.util.event;

import com.github.AlexIllinois2.float_clock.util.ClockInfo;

public class UpdateClockViewEvent {
    private ClockInfo clockInfo;

    public UpdateClockViewEvent(ClockInfo clockInfo) {
        this.clockInfo = clockInfo;
    }

    public ClockInfo getClockInfo() {
        return clockInfo;
    }
}
