package local.clustermap;

import java.lang.reflect.Field;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequent;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequentViewOptions;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoMidFrequent;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoMidFrequentViewOptions;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoSCR;
import org.dsi.ifc.carvehiclestates.KeyData;
import org.dsi.ifc.carvehiclestates.OilLevelData;
import org.dsi.ifc.carvehiclestates.SemiStaticDataViewOptions;
import org.dsi.ifc.carvehiclestates.SemiStaticVehicleData;
import org.dsi.ifc.carvehiclestates.VehicleInfoViewOptions;
import org.dsi.ifc.generalvehiclestates.AirbagData;
import org.dsi.ifc.generalvehiclestates.TLOViewOptions;
import org.dsi.ifc.generalvehiclestates.TankInfo;
import org.dsi.ifc.global.CarViewOption;

/**
 * mib-cluster-map: the car's own speed for the speed badge (SpeedBadge), as
 * the stock CarVehicleStateComponent reads it for Audi's tablet data.
 *
 * DSICarVehicleStates attribute 14 (DynamicVehicleInfoHighFrequent) carries
 * two CarBCSpeed values, each a float with a unit (0 km/h, 1 mph) and a
 * state (1 valid): vehicleSpeed, the speed the cockpit shows, and
 * realVehicleSpeed, the true speed. Attribute 12, its view options, says
 * whether the car has them at all (state 2, normal operation). Whether a car
 * fills them depends on its gateway: where it does not, SpeedBadge stays on
 * the navigation's speed.
 *
 * DSIGeneralVehicleStates attribute 22 says when the car stands still, so
 * the badge shows 0 when the navigation has nothing new (no GPS fix);
 * attribute 16 is the car's day or night design, still written to the
 * state line, though the badge no longer uses it (it follows the map's own
 * brightness under it).
 *
 * Both listener interfaces are implemented in full (15 and 26 methods, the
 * latter 29 on K1006, P5088, P5089 and P5098), so the providers can call any
 * of them. Values come from the DSI threads and are read by SpeedBadge's
 * worker, hence volatile.
 */
public final class CarSpeed implements org.dsi.ifc.carvehiclestates.DSICarVehicleStatesListener,
        org.dsi.ifc.generalvehiclestates.DSIGeneralVehicleStatesListener {
    private static final int[] CAR_ATTRS = {12, 14};   // high-frequency view options and data
    private static final int[] GENERAL_ATTRS = {16, 22}; // day/night design, vehicle standstill
    private static final int VALID = 1, VIEW_NORMAL = 2;

    /* Speeds as the car gives them: value, unit 0 km/h 1 mph; at = when, 0 = never or not valid. */
    volatile float shown, real;
    volatile int shownUnit, realUnit;
    volatile long shownAt, realAt;
    volatile boolean standstill;
    volatile boolean night;             // the car's night design (false until it says so)
    volatile long updates;              // data updates, for the rate in the log

    private int viewShown = -1, viewReal = -1;
    private Object carDsi, generalDsi;

    // ------------------------------------------------------------ subscribing

    /* Asks both services again (or for the first time): from SpeedBadge's worker. */
    void subscribe() {
        try {
            carDsi = subscribe("org.dsi.ifc.carvehiclestates.DSICarVehicleStates", carDsi, CAR_ATTRS, "car speed");
        } catch (Throwable t) {
            SpeedBadge.log(cat("car speed: subscribe failed: ", t));
        }
        try {
            generalDsi = subscribe("org.dsi.ifc.generalvehiclestates.DSIGeneralVehicleStates", generalDsi,
                    GENERAL_ATTRS, "standstill and day/night");
        } catch (Throwable t) {
            SpeedBadge.log(cat("standstill: subscribe failed: ", t));
        }
    }

    /* Both services found: SpeedBadge then asks again less often. */
    boolean found() {
        return carDsi != null && generalDsi != null;
    }

    void unsubscribe() {
        unsubscribe(carDsi, CAR_ATTRS);
        unsubscribe(generalDsi, GENERAL_ATTRS);
        carDsi = null;
        generalDsi = null;
        shownAt = 0;
        realAt = 0;
        standstill = false;
    }

    private Object subscribe(String name, Object had, int[] attrs, String what) throws Exception {
        Object dsi = SpeedBadge.service(name);
        if (dsi == null) {
            if (had == null) SpeedBadge.log(cat(what, ": no service yet"));
            return had;
        }
        Class base = Class.forName("org.dsi.ifc.base.DSIBase");
        Class[] sig = new Class[] {Integer.TYPE, Class.forName("org.dsi.ifc.base.DSIListener")};
        for (int i = 0; i < attrs.length; i++) {
            Object[] args = new Object[] {new Integer(attrs[i]), this};
            if (dsi == had) {
                base.getMethod("clearNotification", sig).invoke(dsi, args); // no second copy of us
            }
            base.getMethod("setNotification", sig).invoke(dsi, args);
        }
        if (dsi != had) {
            SpeedBadge.log(new StringBuffer(96).append(what).append(": subscribed on ")
                    .append(dsi.getClass().getName()).toString());
        }
        return dsi;
    }

    private void unsubscribe(Object dsi, int[] attrs) {
        if (dsi == null) {
            return;
        }
        try {
            Class base = Class.forName("org.dsi.ifc.base.DSIBase");
            Class[] sig = new Class[] {Integer.TYPE, Class.forName("org.dsi.ifc.base.DSIListener")};
            for (int i = 0; i < attrs.length; i++) {
                base.getMethod("clearNotification", sig).invoke(dsi, new Object[] {new Integer(attrs[i]), this});
            }
        } catch (Throwable t) {
            SpeedBadge.log(cat("car speed: unsubscribe failed: ", t));
        }
    }

    // ------------------------------------------------------------ values

    public void updateDynamicVehicleInfoHighFrequent(DynamicVehicleInfoHighFrequent d, int valid) {
        if (d == null || valid != VALID) {
            shownAt = 0;
            realAt = 0;
            return;
        }
        long now = System.currentTimeMillis();
        try {
            Object s = field(d, "vehicleSpeed");
            if (speedValid(s)) {
                shown = floatField(s, "speedValue");
                shownUnit = intField(s, "speedUnit");
                shownAt = now;
            } else {
                shownAt = 0;
            }
            Object r = field(d, "realVehicleSpeed");
            if (speedValid(r)) {
                real = floatField(r, "speedValue");
                realUnit = intField(r, "speedUnit");
                realAt = now;
            } else {
                realAt = 0;
            }
            updates++;
        } catch (Throwable t) {
            SpeedBadge.log(cat("car speed: not read: ", t));
        }
    }

    public void updateDynamicVehicleInfoHighFrequentViewOptions(DynamicVehicleInfoHighFrequentViewOptions o,
            int valid) {
        try {
            int s = o == null ? -1 : intField(field(o, "vehicleSpeed"), "state");
            int r = o == null ? -1 : intField(field(o, "realVehicleSpeed"), "state");
            if (s != viewShown || r != viewReal) {
                viewShown = s;
                viewReal = r;
                SpeedBadge.log(new StringBuffer(120).append("car speed offered (2 = yes): shown ").append(s)
                        .append(", real ").append(r).append(" (valid ").append(valid).append(')').toString());
            }
        } catch (Throwable t) {
            SpeedBadge.log(cat("car speed: view options not read: ", t));
        }
    }

    public void updateVehicleStandstill(boolean still, int valid) {
        boolean s = still && valid == VALID;
        if (s != standstill) {
            standstill = s;
            SpeedBadge.log(s ? "standstill: yes" : "standstill: no");
        }
    }

    public void asyncException(int code, String message, int requestType) {
        SpeedBadge.log(new StringBuffer(64).append("car speed: DSI exception ").append(code).append(' ')
                .append(message).append(" request ").append(requestType).toString());
    }

    private static boolean speedValid(Object speed) throws Exception {
        return speed != null && intField(speed, "speedValueState") == VALID;
    }

    private static Object field(Object o, String name) throws Exception {
        Field f = o.getClass().getField(name);
        return f.get(o);
    }

    private static int intField(Object o, String name) throws Exception {
        return o.getClass().getField(name).getInt(o);
    }

    private static float floatField(Object o, String name) throws Exception {
        return o.getClass().getField(name).getFloat(o);
    }

    private static String cat(String a, Object b) {
        return new StringBuffer(a).append(b).toString();
    }

    /* The rest of both interfaces: not asked for, so not expected; nothing to do. */
    public void updateOilLevelViewOption(CarViewOption o, int valid) { }
    public void updateOilLevelData(OilLevelData d, int valid) { }
    public void updateVINViewOption(CarViewOption o, int valid) { }
    public void updateVINData(String vin, int valid) { }
    public void updateKeyViewOption(CarViewOption o, int valid) { }
    public void updateKeyData(KeyData d, int valid) { }
    public void updateDrvSchoolSystem(boolean b, int valid) { }
    public void updateVehicleInfoViewOptions(VehicleInfoViewOptions o, int valid) { }
    public void updateDynamicVehicleInfoMidFrequentViewOptions(DynamicVehicleInfoMidFrequentViewOptions o, int valid) { }
    public void updateDynamicVehicleInfoMidFrequent(DynamicVehicleInfoMidFrequent d, int valid) { }
    public void updateSemiStaticVehicleDataViewOptions(SemiStaticDataViewOptions o, int valid) { }
    public void updateSemiStaticVehicleData(SemiStaticVehicleData d, int valid) { }
    public void updateDynamicVehicleInfoSCR(DynamicVehicleInfoSCR d, int valid) { }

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
    public void updateDisplayDayNightDesign(boolean b, int valid) {
        boolean n = b && valid == VALID;
        if (n != night) {
            night = n;
            SpeedBadge.log(n ? "design: night" : "design: day");
        }
    }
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
    /* Only some units' interface has these three. */
    public void updateAppConnectTrigger(int i, int valid) { }
    public void updateSTPState(int i, int valid) { }
    public void updateAutomaticGearShiftTransMode(int i, int valid) { }
}
