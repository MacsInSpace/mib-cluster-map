package de.audi.atip.base;

/* Test stand-in for the stock interface. */
public interface IFrameworkAccess {
    de.audi.atip.hmi.HMIService getHMIService();

    de.audi.atip.hmi.IHMIServiceApp getHmiServiceApp();

    de.audi.atip.hmi.KbdService getKbdService();

    de.audi.atip.sysapp.ISysApp getSysApp();
}
