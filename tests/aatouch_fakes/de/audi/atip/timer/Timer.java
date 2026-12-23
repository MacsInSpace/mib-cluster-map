package de.audi.atip.timer;

/* Test stand-in for the stock class: does not fire. */
public class Timer {
    public Timer(String name, long delay, boolean once, TimerListener listener) {
    }

    public void start() {
    }

    public void restart() {
    }

    public boolean cancel() {
        return false;
    }
}
