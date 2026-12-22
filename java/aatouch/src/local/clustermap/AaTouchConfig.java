package local.clustermap;

import org.dsi.ifc.androidauto2.ServiceConfiguration;

/**
 * mib-cluster-map: what the car tells Android Auto about its inputs while the
 * touchpad cursor (AaTouch) is on. Stock K3663 says touchpad yes, touchscreen
 * no (TerminalModeConfigurationImpl), and the phone then ignores touchscreen
 * taps. This says touchscreen yes, 800x480, and touchpad no, as upstream PR
 * #334 does; the knob, the buttons and all the rest stay as stock fills them
 * in. The stock serializer asks the getters, so the answers are given here.
 *
 * Made by the replaced DSIAndroidAuto2TransferObjectFactory each time the HMI
 * starts the Android Auto service.
 */
public final class AaTouchConfig extends ServiceConfiguration {
    private boolean told;

    private AaTouchConfig() {
    }

    /** Ours with the cursor on, null (then stock's) with it off. */
    public static ServiceConfiguration create() {
        boolean on = AaTouch.enabled();
        AaTouch.announced = on ? 1 : 0;
        AaTouch.log(on ? "announce: the HMI starts Android Auto's service, touchscreen will be announced"
                : "announce: the HMI starts Android Auto's service, stock inputs (cursor off)");
        return on ? new AaTouchConfig() : null;
    }

    public boolean isTouchscreenAvailable() {
        if (!this.told) {
            this.told = true;
            AaTouch.log("announce: sent, touchscreen 800x480 yes, touchpad no");
        }
        return true;
    }

    public int getTouchscreenResolutionX() {
        return AaTouchView.SCREEN_W;
    }

    public int getTouchscreenResolutionY() {
        return AaTouchView.SCREEN_H;
    }

    public boolean isTouchpadAvailable() {
        return false;
    }
}
