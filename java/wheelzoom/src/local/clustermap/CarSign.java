package local.clustermap;

import org.dsi.ifc.cardriverassistance.ACCDistanceWarning;
import org.dsi.ifc.cardriverassistance.ACCViewOptions;
import org.dsi.ifc.cardriverassistance.AWVEmergencyBrake;
import org.dsi.ifc.cardriverassistance.AWVViewOptions;
import org.dsi.ifc.cardriverassistance.FTASensorData;
import org.dsi.ifc.cardriverassistance.FTAViewOptions;
import org.dsi.ifc.cardriverassistance.LDWHCAViewOptions;
import org.dsi.ifc.cardriverassistance.MKEViewOptions;
import org.dsi.ifc.cardriverassistance.NVObjectDetection;
import org.dsi.ifc.cardriverassistance.NVViewOptions;
import org.dsi.ifc.cardriverassistance.PAViewOptions;
import org.dsi.ifc.cardriverassistance.SWARCTASensorData;
import org.dsi.ifc.cardriverassistance.SWAViewOptions;
import org.dsi.ifc.cardriverassistance.TSDRoadSignFilter;
import org.dsi.ifc.cardriverassistance.TSDSignFct;
import org.dsi.ifc.cardriverassistance.TSDSignInfo;
import org.dsi.ifc.cardriverassistance.TSDSystemMessages;
import org.dsi.ifc.cardriverassistance.TSDViewOptions;
import org.dsi.ifc.global.CarBCConsumption;
import org.dsi.ifc.global.CarBCSpeed;

/**
 * mib-cluster-map: the speed limit the car's traffic sign recognition gives,
 * for the speed badge (SpeedBadge), which falls back to the navigation's
 * limit when this has none.
 *
 * DSICarDriverAssistance attributes 38, 39, 40, 77 and 78 (TSDSign1 to 5)
 * are the signs the traffic sign display shows, each a TSDSignFct: sign, the
 * sign's type (1 and 3 an EU speed limit, fixed or variable; 49 and 50 the
 * USA's, 65 and 66 Canada's; other types are ends of limits, no passing,
 * recommended speeds and so on), signDynamicValue, its number, and signInfo:
 * mph, and where it came from (camera, map database or both, "fusion").
 * Attribute 35 (view options) and 36 (system on/off) are only logged. The
 * stock HMI subscribes to this service for the car menu's traffic sign
 * settings, but reads no sign itself, so whether a car sends them to the
 * head unit is seen in the log.
 *
 * The limit is the first of the five that is a speed limit, as long as its
 * update was valid. The listener interface is implemented in full (89
 * methods), so the provider can call any of them. Signs come from the DSI
 * thread and are read by SpeedBadge's worker, hence volatile.
 */
public final class CarSign implements org.dsi.ifc.cardriverassistance.DSICarDriverAssistanceListener {
    private static final int[] ATTRS = {35, 36, 38, 39, 40, 77, 78};
    private static final int VALID = 1;

    /* Per sign slot: type (0 none or not valid), number, mph, source. */
    private final int[] type = new int[5], value = new int[5];
    private final boolean[] mph = new boolean[5];
    private final String[] from = new String[5];
    private volatile int changes;
    private Object dsi;

    /* The limit now: {value, 1 if mph, 0 km/h} or null; with where it came from. */
    String limitFrom;

    void subscribe() {
        try {
            Object d = SpeedBadge.service("org.dsi.ifc.cardriverassistance.DSICarDriverAssistance");
            if (d == null) {
                if (dsi == null) SpeedBadge.log("camera sign: no DSICarDriverAssistance service yet");
                return;
            }
            Class base = Class.forName("org.dsi.ifc.base.DSIBase");
            Class[] sig = new Class[] {Integer.TYPE, Class.forName("org.dsi.ifc.base.DSIListener")};
            for (int i = 0; i < ATTRS.length; i++) {
                Object[] args = new Object[] {new Integer(ATTRS[i]), this};
                if (d == dsi) {
                    base.getMethod("clearNotification", sig).invoke(d, args); // no second copy of us
                }
                base.getMethod("setNotification", sig).invoke(d, args);
            }
            if (d != dsi) {
                SpeedBadge.log(SpeedBadge.cat("camera sign: subscribed on ", d.getClass().getName()));
            }
            dsi = d;
        } catch (Throwable t) {
            SpeedBadge.log(SpeedBadge.cat("camera sign: subscribe failed: ", t));
        }
    }

    boolean found() {
        return dsi != null;
    }

    void unsubscribe() {
        Object d = dsi;
        dsi = null;
        synchronized (this) {
            for (int i = 0; i < 5; i++) type[i] = 0;
            changes++;
        }
        if (d == null) {
            return;
        }
        try {
            Class base = Class.forName("org.dsi.ifc.base.DSIBase");
            Class[] sig = new Class[] {Integer.TYPE, Class.forName("org.dsi.ifc.base.DSIListener")};
            for (int i = 0; i < ATTRS.length; i++) {
                base.getMethod("clearNotification", sig).invoke(d, new Object[] {new Integer(ATTRS[i]), this});
            }
        } catch (Throwable t) {
            SpeedBadge.log(SpeedBadge.cat("camera sign: unsubscribe failed: ", t));
        }
    }

    /* Bumped on every sign update: SpeedBadge looks again only then. */
    int changes() {
        return changes;
    }

    /* The first speed limit among the five: {value, unit 0 km/h 1 mph}, or null. */
    synchronized int[] limit() {
        for (int i = 0; i < 5; i++) {
            if (isLimit(type[i]) && value[i] > 0) {
                limitFrom = from[i];
                return new int[] {value[i], mph[i] ? 1 : 0};
            }
        }
        limitFrom = null;
        return null;
    }

    static boolean isLimit(int t) {
        return t == 1 || t == 3 || t == 49 || t == 50 || t == 65 || t == 66;
    }

    private void sign(int slot, TSDSignFct s, int valid) {
        int t = 0, v = 0;
        boolean m = false;
        String f = "";
        try {
            if (s != null && valid == VALID) {
                t = s.sign;
                v = s.signDynamicValue;
                TSDSignInfo i = s.signInfo;
                if (i != null) {
                    m = i.mph;
                    f = i.sourceIsFusion ? "fusion" : i.sourceIsCamera ? "camera" : i.sourceIsDatabase ? "map" : "";
                }
            }
        } catch (Throwable e) {
            SpeedBadge.log(SpeedBadge.cat("camera sign: not read: ", e));
        }
        boolean changed;
        synchronized (this) {
            changed = type[slot] != t || value[slot] != v || mph[slot] != m || !f.equals(from[slot]);
            type[slot] = t;
            value[slot] = v;
            mph[slot] = m;
            from[slot] = f;
            changes++;
        }
        if (changed) {
            SpeedBadge.log(new StringBuffer(80).append("camera sign ").append(slot + 1).append(": type ").append(t)
                    .append(", value ").append(v).append(m ? " mph" : "").append(f.length() > 0 ? ", " : "").append(f)
                    .append(valid != VALID ? " (not valid)" : isLimit(t) ? " (a speed limit)" : "").toString());
        }
    }

    public void updateTSDSign1(TSDSignFct a0, int valid) {
        sign(0, a0, valid);
    }

    public void updateTSDSign2(TSDSignFct a0, int valid) {
        sign(1, a0, valid);
    }

    public void updateTSDSign3(TSDSignFct a0, int valid) {
        sign(2, a0, valid);
    }

    public void updateTSDSign4(TSDSignFct a0, int valid) {
        sign(3, a0, valid);
    }

    public void updateTSDSign5(TSDSignFct a0, int valid) {
        sign(4, a0, valid);
    }

    public void updateTSDViewOptions(TSDViewOptions a0, int valid) {
        int road = -1, cfg = -1;
        try {
            if (a0 != null && a0.roadSign != null) road = a0.roadSign.state;
            if (a0 != null && a0.configuration != null) cfg = a0.configuration.type;
        } catch (Throwable e) {
            SpeedBadge.log(SpeedBadge.cat("camera sign: view options not read: ", e));
        }
        SpeedBadge.log(new StringBuffer(80).append("camera sign: view options, road signs ").append(road)
                .append(" (2 offered), type ").append(cfg).append(" (1 VZA, 2 VZE), valid ").append(valid).toString());
    }

    public void updateTSDSystemOnOff(boolean a0, int valid) {
        SpeedBadge.log(new StringBuffer(48).append("camera sign: system ").append(a0 ? "on" : "off")
                .append(", valid ").append(valid).toString());
    }

    public void asyncException(int code, String message, int requestType) {
        SpeedBadge.log(new StringBuffer(64).append("camera sign: DSI exception ").append(code).append(' ')
                .append(message).append(" request ").append(requestType).toString());
    }

    public void updateACCViewOptions(ACCViewOptions a0, int valid) {
    }

    public void updateACCGongState(boolean a0, int valid) {
    }

    public void updateACCGongVolume(int a0, int valid) {
    }

    public void updateACCDrivingProgram(int a0, int valid) {
    }

    public void updateACCTimeGap(int a0, int valid) {
    }

    public void updateACCDefaultMode(int a0, int valid) {
    }

    public void updateACCCurveAssist(boolean a0, int valid) {
    }

    public void updateACCSpeedLimitAdoption(boolean a0, int valid) {
    }

    public void updateACCTrafficJamAssist(boolean a0, int valid) {
    }

    public void updateACCSpeedLimitOffset(int a0, int valid) {
    }

    public void updateACCDistanceWarning(ACCDistanceWarning a0, int valid) {
    }

    public void updatePACCSensibility(boolean a0, int valid) {
    }

    public void updatePACCMaxSpeed(CarBCSpeed a0, int valid) {
    }

    public void updatePACCMeanVelocity(CarBCSpeed a0, int valid) {
    }

    public void updatePACCMeanConsumption(CarBCConsumption a0, int valid) {
    }

    public void updatePACCCoastingPercentage(int a0, int valid) {
    }

    public void updatePACCDrivingProgram(int a0, int valid) {
    }

    public void updatePACCSystemState(int a0, int valid) {
    }

    public void acknowledgeACCSetFactoryDefault(boolean a0) {
    }

    public void updateAWVDistanceWarning(boolean a0, int valid) {
    }

    public void updateAWVViewOptions(AWVViewOptions a0, int valid) {
    }

    public void updateAWVSystem(int a0, int valid) {
    }

    public void updateAWVWarning(boolean a0, int valid) {
    }

    public void updateAWVGong(boolean a0, int valid) {
    }

    public void updateAWVGongVolume(int a0, int valid) {
    }

    public void updateAWVBrakeJerk(boolean a0, int valid) {
    }

    public void updateAWVEmergencyBrake(AWVEmergencyBrake a0, int valid) {
    }

    public void updateAWVWarningTimegap(int a0, int valid) {
    }

    public void acknowledgeAWVSetFactoryDefault(boolean a0) {
    }

    public void updateSWAViewOptions(SWAViewOptions a0, int valid) {
    }

    public void updateSWABrightness(int a0, int valid) {
    }

    public void updateSWAWarningTime(int a0, int valid) {
    }

    public void updateSWAFrequency(int a0, int valid) {
    }

    public void updateSWASystem(int a0, int valid) {
    }

    public void updateSWAGongState(boolean a0, int valid) {
    }

    public void updateSWAGongVolume(int a0, int valid) {
    }

    public void updateSWARCTASensorData(SWARCTASensorData a0, int valid) {
    }

    public void updateSWARCTA(boolean a0, int valid) {
    }

    public void updateSWAExitAssist(boolean a0, int valid) {
    }

    public void updateNVViewOptions(NVViewOptions a0, int valid) {
    }

    public void updateNVActivation(boolean a0, int valid) {
    }

    public void updateNVContrast(int a0, int valid) {
    }

    public void updateNVBrightness(int a0, int valid) {
    }

    public void updateNVObjectDetection(NVObjectDetection a0, int valid) {
    }

    public void updateNVColorPA(int a0, int valid) {
    }

    public void updateNVDesignPA(int a0, int valid) {
    }

    public void updateNVDisplay(int a0, int valid) {
    }

    public void updateNVZoomPanning(int a0, int valid) {
    }

    public void updateNVSound(int a0, int valid) {
    }

    public void updateNVSymbol(boolean a0, int valid) {
    }

    public void acknowledgeNVSetFactoryDefault(boolean a0) {
    }

    public void updateNVSystem(boolean a0, int valid) {
    }

    public void updateNVWarningTimegap(int a0, int valid) {
    }

    public void updateLDWHCAViewOptions(LDWHCAViewOptions a0, int valid) {
    }

    public void updateLDWWarningTime(int a0, int valid) {
    }

    public void updateLDWSteeringWheelVibration(int a0, int valid) {
    }

    public void updateHCAInterventionStyle(int a0, int valid) {
    }

    public void updateHCAToleranceLevel(int a0, int valid) {
    }

    public void acknowledgeLdwhcaSetFactoryDefault(boolean a0) {
    }

    public void updateLDWHCASystemOnOff(boolean a0, int valid) {
    }

    public void updateLDWHCAWarningSound(boolean a0, int a1, int valid) {
    }

    public void updateTSDTrailerDetection(boolean a0, int valid) {
    }

    public void updateTSDRoadSignFilter(TSDRoadSignFilter a0, int valid) {
    }

    public void acknowledgeTsdSetFactoryDefault(boolean a0) {
    }

    public void updateTSDSpeedWarningThreshold(boolean a0, CarBCSpeed a1, int valid) {
    }

    public void updateTSDTrailerSpeedLimit(CarBCSpeed a0, int valid) {
    }

    public void updateTSDSystemMessages(TSDSystemMessages a0, int valid) {
    }

    public void updateTSDSpeedWarningAcoustics(boolean a0, int valid) {
    }

    public void updateMKEViewOptions(MKEViewOptions a0, int valid) {
    }

    public void updateMKESystemOnOff(boolean a0, int valid) {
    }

    public void acknowledgeMKESetFactoryDefault(boolean a0) {
    }

    public void updatePAViewOptions(PAViewOptions a0, int valid) {
    }

    public void updatePASystemOnOff(boolean a0, int valid) {
    }

    public void acknowledgePASetFactoryDefault(boolean a0) {
    }

    public void updatePAConfigInformation(boolean a0, int valid) {
    }

    public void updatePAConfigWarning(boolean a0, int valid) {
    }

    public void updatePAWarningTimegap(int a0, int valid) {
    }

    public void updateCurveAssistSystemOnOff(boolean a0, int valid) {
    }

    public void acknowledgeCurveAssistSetFactoryDefault(boolean a0) {
    }

    public void updateFTAViewOptions(FTAViewOptions a0, int valid) {
    }

    public void updateFTASystemOnOff(boolean a0, int valid) {
    }

    public void updateFTASensorData(FTASensorData a0, int valid) {
    }

}
