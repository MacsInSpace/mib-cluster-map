package de.audi.atip.base;

import de.audi.atip.hmi.HMIService;
import de.audi.atip.hmi.IHMIServiceApp;
import de.audi.atip.hmi.IHMITerminalRegistry;

/** Compile-only stub for the stock interface in lsd.jxe. */
public interface IFrameworkAccess {
    HMIService getHMIService();

    IHMIServiceApp getHmiServiceApp();

    IHMITerminalRegistry getHMITerminalRegistry();
}
