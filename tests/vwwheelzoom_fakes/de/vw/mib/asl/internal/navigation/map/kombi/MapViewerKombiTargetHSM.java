package de.vw.mib.asl.internal.navigation.map.kombi;

import de.vw.mib.asl.framework.internal.framework.AbstractTarget;

public class MapViewerKombiTargetHSM extends AbstractTarget {
    protected final MapViewerKombiNotifierDSI notifierDSI = new MapViewerKombiNotifierDSI();
    protected final MapViewerKombiDataPool datapool = new MapViewerKombiDataPool();
    protected final MapViewerKombiNotifierModel notifierModel = new MapViewerKombiNotifierModel();
    void transStateMapScaleContinuousIn() throws Exception { Calls.add("transIn"); }
    void transStateMapScaleContinuousOut() throws Exception { Calls.add("transOut"); }
}
