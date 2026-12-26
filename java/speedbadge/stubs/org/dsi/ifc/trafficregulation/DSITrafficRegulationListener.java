package org.dsi.ifc.trafficregulation;

/* Compile-time stand-in for the stock interface (never packaged): all of its
 * methods, as javap lists them on MU1425. */
public interface DSITrafficRegulationListener extends org.dsi.ifc.base.DSIListener {
    void updateCountrySpeedInformation(RoadClassSpeedInfo[] info, int valid);
    void updateCurrentTrafficSign(TrafficSignInformation sign, int valid);
    void updateTrafficSignOnRoute(TrafficSignInformationOnRoute[] signs, int valid);
    void requestRoadClassSpeedInfoForCountryResult(RoadClassSpeedInfo[] info, int valid);
    void updateTrailerStatus(int status, int valid);
}
