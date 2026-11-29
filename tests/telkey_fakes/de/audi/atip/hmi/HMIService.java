package de.audi.atip.hmi;

/* Test stand-in for the stock interface. */
public interface HMIService {
    de.audi.atip.hmi.event.EventDispatcherAdmin getEventDispatcherAdmin();

    int getCurrentScreenID();
}
