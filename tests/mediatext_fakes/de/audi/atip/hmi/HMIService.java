package de.audi.atip.hmi;
public interface HMIService extends IHMIServiceApp {
    de.audi.atip.hmi.event.EventDispatcher getEventDispatcher();
}
