package local.clustermap;

import org.dsi.ifc.androidauto2.ServiceConfiguration;

/**
 * mib-cluster-map: what the car tells Android Auto about its inputs while the
 * touchpad cursor (AaTouch) is on. Stock K3663 says touchpad yes, touchscreen
 * no (TerminalModeConfigurationImpl), and the phone then ignores touchscreen
 * taps. This says touchscreen yes, 800x480, and touchpad no, as upstream PR
 * #334 does; the knob, the buttons and all the rest stay as stock fills them
 * in. The stock serializer asks the getters, so the answers are given here.
 * On the newer Audi interface the touchscreen has the size stock fills in for
 * the display. A car that can have no cursor (no drawing manager we know, or
 * a control panel with only a knob) keeps stock's answers.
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
        boolean on = AaTouch.enabled() && AaTouch.possible();
        AaTouch.announced = on ? 1 : 0;
        AaTouch.log(on ? "announce: the HMI starts Android Auto's service, touchscreen will be announced"
                : "announce: the HMI starts Android Auto's service, stock inputs (no cursor)");
        return on ? new AaTouchConfig() : null;
    }

    public boolean isTouchscreenAvailable() {
        if (!this.told) {
            this.told = true;
            if (AaUnit.kind() == AaUnit.NEW) {
                AaUnit.size(super.getTouchscreenResolutionX(), super.getTouchscreenResolutionY(),
                        AaTouch.intOf(this, "getWindowOffsetX", 0), AaTouch.intOf(this, "getWindowOffsetY", 0),
                        AaTouch.intOf(this, "getWindowResolutionX", 0),
                        AaTouch.intOf(this, "getWindowResolutionY", 0));
            }
            AaTouch.log(new StringBuffer(64).append("announce: sent, touchscreen ").append(getTouchscreenResolutionX())
                    .append('x').append(getTouchscreenResolutionY()).append(" yes, touchpad no").toString());
        }
        return true;
    }

    public int getTouchscreenResolutionX() {
        return AaUnit.kind() == AaUnit.NEW ? super.getTouchscreenResolutionX() : AaTouchView.SCREEN_W;
    }

    public int getTouchscreenResolutionY() {
        return AaUnit.kind() == AaUnit.NEW ? super.getTouchscreenResolutionY() : AaTouchView.SCREEN_H;
    }

    public boolean isTouchpadAvailable() {
        return false;
    }
}
