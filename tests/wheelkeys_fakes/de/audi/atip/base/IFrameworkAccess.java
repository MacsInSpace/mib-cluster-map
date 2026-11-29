package de.audi.atip.base;

/* Stand-in (a class here, an interface in lsd.jxe: reflection does not care). */
public class IFrameworkAccess {
    public final de.audi.atip.hmi.IHMIServiceApp hmi = new de.audi.atip.hmi.IHMIServiceApp();

    public de.audi.atip.hmi.IHMIServiceApp getHmiServiceApp() {
        return hmi;
    }
}
