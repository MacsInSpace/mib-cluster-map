package local.clustermap;

import org.dsi.ifc.generalvehiclestates.AirbagData;
import org.dsi.ifc.generalvehiclestates.TLOViewOptions;
import org.dsi.ifc.generalvehiclestates.TankInfo;
import org.dsi.ifc.global.CarViewOption;

/**
 * mib-cluster-map: the car's day or night design for AaTouch's cursor, from
 * the stock DSIGeneralVehicleStates, attribute 16 (DISPLAYDAYNIGHTDESIGN: the
 * design the MMI and the cockpit show; the speed badge's CarSpeed reads the
 * same). A listener of our own, subscribed while the cursor is on (keep(),
 * from AaTouch's settings round) and let go when it is off. Nothing is sent
 * to the car.
 *
 * night(): 1 night, 0 day, -1 not known yet (the cursor is then drawn as at
 * night, white). A value the car marks not valid counts as day, as in
 * CarSpeed. Log: AaTouch's ("cursor: day design" / "cursor: night design").
 */
final class AaDayNight implements org.dsi.ifc.generalvehiclestates.DSIGeneralVehicleStatesListener {
    private static final String SERVICE = "org.dsi.ifc.generalvehiclestates.DSIGeneralVehicleStates";
    private static final int ATTR_DAYNIGHT = 16, VALID = 1;

    private static volatile int night = -1;
    private static final AaDayNight LISTENER = new AaDayNight();
    private static Object dsi;          // the service we are subscribed on; AaTouch's thread only
    private static boolean saidMissing;

    private AaDayNight() {
    }

    static int night() {
        return night;
    }

    /** Subscribed while on, let go when not; again if the service changed. */
    static void keep(boolean on) {
        try {
            if (!on) {
                if (dsi != null) {
                    notification(dsi, "clearNotification");
                    dsi = null;
                    night = -1;
                }
                return;
            }
            Object s = service();
            if (s == null) {
                if (!saidMissing) {
                    saidMissing = true;
                    AaTouch.log("cursor: no vehicle states service yet, white until the car says day or night");
                }
                return;
            }
            if (s != dsi) {
                if (dsi != null) {
                    notification(dsi, "clearNotification");
                }
                notification(s, "setNotification");
                dsi = s;
                AaTouch.log("cursor: day/night from the car's design (vehicle states 16)");
            }
        } catch (Throwable t) {
            AaTouch.log(new StringBuffer(96).append("cursor: day/night not followed: ").append(t).toString());
        }
    }

    private static void notification(Object s, String name) throws Exception {
        Class base = Class.forName("org.dsi.ifc.base.DSIBase");
        base.getMethod(name, new Class[] {Integer.TYPE, Class.forName("org.dsi.ifc.base.DSIListener")})
                .invoke(s, new Object[] {new Integer(ATTR_DAYNIGHT), LISTENER});
    }

    /* The stock service, through the framework's own BundleContext (as AaInputLog). */
    private static Object service() throws Exception {
        Object fw = Class.forName("de.audi.tghu.navi.app.Navigation")
                .getMethod("getFramework", new Class[0]).invoke(null, new Object[0]);
        Object bc = fw == null ? null : Class.forName("de.audi.atip.base.IFrameworkAccess")
                .getMethod("getBundleCxt", new Class[0]).invoke(fw, new Object[0]);
        Class bcc = Class.forName("org.osgi.framework.BundleContext");
        Object ref = bc == null ? null : bcc.getMethod("getServiceReference",
                new Class[] {Class.forName("java.lang.String")}).invoke(bc, new Object[] {SERVICE});
        return ref == null ? null : bcc.getMethod("getService",
                new Class[] {Class.forName("org.osgi.framework.ServiceReference")}).invoke(bc, new Object[] {ref});
    }

    public void updateDisplayDayNightDesign(boolean b, int valid) {
        int n = b && valid == VALID ? 1 : 0;
        if (n != night) {
            night = n;
            AaTouch.log(n == 1 ? "cursor: night design" : "cursor: day design");
            AaTouch.dayNightChanged();
        }
    }

    public void asyncException(int code, String message, int requestType) {
        AaTouch.log(new StringBuffer(64).append("cursor: vehicle states exception ").append(code).append(' ')
                .append(message).toString());
    }

    /* The rest of the interface: not asked for, so not expected; nothing to do. */
    public void updateVehicleStandstill(boolean b, int valid) { }
    public void updateAirbagData(AirbagData a, int valid) { }
    public void updateTankInfo(TankInfo t, int valid) { }
    public void updateDimmedHeadlight(boolean b, int valid) { }
    public void updateAcousticParkingSystem(boolean b, int valid) { }
    public void updateReverseGear(boolean b, int valid) { }
    public void updateCarVelocityThreshold(boolean b, int valid) { }
    public void updateTVVelocityThreshold(boolean b, int valid) { }
    public void updateHDDVelocityThreshold(boolean b, int valid) { }
    public void updateBrowserSlideShowVelocityThreshold(boolean b, int valid) { }
    public void updateBrowserBordBookVelocityThreshold(boolean b, int valid) { }
    public void updateBrowserTravelAgentVelocityThreshold(boolean b, int valid) { }
    public void updateBrowserWebVelocityThreshold(boolean b, int valid) { }
    public void updateBWSVelocityThreshold(boolean b, int valid) { }
    public void updateRadiotextVelocityThreshold(boolean b, int valid) { }
    public void updateBTBondingVelocityThreshold(boolean b, int valid) { }
    public void updateMessagingVelocityThreshold(boolean b, int valid) { }
    public void updateDestinationInputVelocityThreshold(boolean b, int valid) { }
    public void updateDSSSViewOption(CarViewOption o, int valid) { }
    public void updateServiceKeyData(byte[] d, int valid) { }
    public void updateServiceKeyViewOption(CarViewOption o, int valid) { }
    public void updatePersonalizationStatus(boolean b, int i, int valid) { }
    public void updateTLOViewOptions(TLOViewOptions o, int valid) { }
    public void updateEmergencyAssistVolLowering(int i, int valid) { }
    public void updateParkingBrake(boolean b, int valid) { }
}
