package de.audi.atip.timer;

/* Test stand-in for the stock interface. */
public interface TimerListener {
    void fireTimer(Timer timer);

    void cancelTimer(Timer timer);
}
