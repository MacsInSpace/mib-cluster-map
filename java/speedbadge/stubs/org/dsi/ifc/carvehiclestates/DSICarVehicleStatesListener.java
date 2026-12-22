package org.dsi.ifc.carvehiclestates;

import org.dsi.ifc.global.CarViewOption;

/* Compile-time stand-in for the stock interface (never packaged): all of its
 * methods, as javap lists them on MU1425. */
public interface DSICarVehicleStatesListener extends org.dsi.ifc.base.DSIListener {
    void updateOilLevelViewOption(CarViewOption o, int valid);
    void updateOilLevelData(OilLevelData d, int valid);
    void updateVINViewOption(CarViewOption o, int valid);
    void updateVINData(String vin, int valid);
    void updateKeyViewOption(CarViewOption o, int valid);
    void updateKeyData(KeyData d, int valid);
    void updateDrvSchoolSystem(boolean b, int valid);
    void updateVehicleInfoViewOptions(VehicleInfoViewOptions o, int valid);
    void updateDynamicVehicleInfoHighFrequentViewOptions(DynamicVehicleInfoHighFrequentViewOptions o, int valid);
    void updateDynamicVehicleInfoMidFrequentViewOptions(DynamicVehicleInfoMidFrequentViewOptions o, int valid);
    void updateDynamicVehicleInfoHighFrequent(DynamicVehicleInfoHighFrequent d, int valid);
    void updateDynamicVehicleInfoMidFrequent(DynamicVehicleInfoMidFrequent d, int valid);
    void updateSemiStaticVehicleDataViewOptions(SemiStaticDataViewOptions o, int valid);
    void updateSemiStaticVehicleData(SemiStaticVehicleData d, int valid);
    void updateDynamicVehicleInfoSCR(DynamicVehicleInfoSCR d, int valid);
}
