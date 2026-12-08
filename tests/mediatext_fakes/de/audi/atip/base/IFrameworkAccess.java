package de.audi.atip.base;
public interface IFrameworkAccess {
    de.audi.atip.hmi.HMIService getHMIService();
    de.audi.atip.hmi.IHMIServiceApp getHmiServiceApp();
}
