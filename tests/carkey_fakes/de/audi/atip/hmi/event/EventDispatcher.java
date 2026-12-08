package de.audi.atip.hmi.event;

/* Test stand-in for the stock interface. */
public interface EventDispatcher {
    void postEvent(ATIPEvent e);

    boolean isDispatchThread();
}
