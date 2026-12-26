package org.dsi.ifc.generalvehiclestates;

import org.dsi.ifc.global.CarViewOption;

/* Compile-time stand-in for the stock interface (never packaged): all of its
 * methods, as javap lists them on MU1425. */
public interface DSIGeneralVehicleStatesListener extends org.dsi.ifc.base.DSIListener {
    void updateAirbagData(AirbagData a, int valid);
    void updateTankInfo(TankInfo t, int valid);
    void updateDimmedHeadlight(boolean b, int valid);
    void updateAcousticParkingSystem(boolean b, int valid);
    void updateReverseGear(boolean b, int valid);
    void updateVehicleStandstill(boolean b, int valid);
    void updateCarVelocityThreshold(boolean b, int valid);
    void updateTVVelocityThreshold(boolean b, int valid);
    void updateHDDVelocityThreshold(boolean b, int valid);
    void updateBrowserSlideShowVelocityThreshold(boolean b, int valid);
    void updateBrowserBordBookVelocityThreshold(boolean b, int valid);
    void updateBrowserTravelAgentVelocityThreshold(boolean b, int valid);
    void updateBrowserWebVelocityThreshold(boolean b, int valid);
    void updateBWSVelocityThreshold(boolean b, int valid);
    void updateRadiotextVelocityThreshold(boolean b, int valid);
    void updateDisplayDayNightDesign(boolean b, int valid);
    void updateBTBondingVelocityThreshold(boolean b, int valid);
    void updateMessagingVelocityThreshold(boolean b, int valid);
    void updateDestinationInputVelocityThreshold(boolean b, int valid);
    void updateDSSSViewOption(CarViewOption o, int valid);
    void updateServiceKeyData(byte[] d, int valid);
    void updateServiceKeyViewOption(CarViewOption o, int valid);
    void updatePersonalizationStatus(boolean b, int i, int valid);
    void updateTLOViewOptions(TLOViewOptions o, int valid);
    void updateEmergencyAssistVolLowering(int i, int valid);
    void updateParkingBrake(boolean b, int valid);
}
