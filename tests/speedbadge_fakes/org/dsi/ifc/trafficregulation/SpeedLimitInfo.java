package org.dsi.ifc.trafficregulation;

/* Test stand-in: speedLimitType 1 a limit, 2 recommended; speedUnit 0 km/h, 1 mph. */
public class SpeedLimitInfo {
    public int speedLimit, speedLimitType, speedUnit;

    public SpeedLimitInfo(int limit, int type, int unit) {
        speedLimit = limit;
        speedLimitType = type;
        speedUnit = unit;
    }
}
