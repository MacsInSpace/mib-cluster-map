package de.audi.atip.hmi.event;

import de.audi.atip.timer.Timer;
import de.audi.atip.timer.TimerListener;

/* Test stand-in for the stock class: the hide timer is not fired here. */
public class TimerSyncer implements ATIPEventListener, TimerListener {
    public TimerSyncer(TimerListener listener) {
    }

    public void processEvent(ATIPEvent event) {
    }

    public void fireTimer(Timer timer) {
    }

    public void cancelTimer(Timer timer) {
    }
}
