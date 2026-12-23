package de.audi.atip.base;

import de.audi.atip.hmi.HMIService;
import de.audi.atip.hmi.IHMITerminalRegistry;
import de.audi.atip.hmi.IHMIServiceApp;

/* Test stand-in for the stock interface. */
public interface IFrameworkAccess {
    HMIService getHMIService();

    IHMIServiceApp getHmiServiceApp();

    IHMITerminalRegistry getHMITerminalRegistry();
}
