package de.audi.atip.hmi;

import de.audi.atip.hmi.event.EventDispatcher;
import de.audi.atip.hmi.event.EventDispatcherAdmin;

/* Test stand-in for the stock interface. */
public interface HMIService extends IHMIServiceApp {
    HMITerminal getHMITerminal(int terminalID);

    EventDispatcher getEventDispatcher();

    EventDispatcherAdmin getEventDispatcherAdmin();
}
