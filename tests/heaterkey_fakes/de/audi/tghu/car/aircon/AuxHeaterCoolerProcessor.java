package de.audi.tghu.car.aircon;

/* Test stand-in for the stock processor: the heater's running state (model
 * 60052) flips with each toggle, as the car's did about 0.2 s after it. */
public class AuxHeaterCoolerProcessor {
    public static volatile int toggles;
    public static volatile int running;
    public static volatile boolean flip = true;

    public void toggleOnOffByJokerKey() {
        de.audi.atip.hmi.event.TestHmiThread.check("heater toggle");
        toggles++;
        if (flip) {
            new Thread() {
                public void run() {
                    try { Thread.sleep(200); } catch (Throwable ignored) { }
                    running = 1 - running;
                }
            }.start();
        }
    }
}
