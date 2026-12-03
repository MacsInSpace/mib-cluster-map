package de.audi.tghu.car.aircon;

/* Test stand-in for the stock processor. */
public class AuxHeaterCoolerProcessor {
    public static volatile int toggles;

    public void toggleOnOffByJokerKey() {
        de.audi.atip.hmi.event.TestHmiThread.check("heater toggle");
        toggles++;
    }
}
