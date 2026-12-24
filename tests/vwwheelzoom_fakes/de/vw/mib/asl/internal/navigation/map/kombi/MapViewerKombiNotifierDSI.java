package de.vw.mib.asl.internal.navigation.map.kombi;

class MapViewerKombiNotifierDSI {
    public void setZoomLevel(float f) { Calls.add("dsi.zoom(" + (int) f + ")"); }
    public void viewSetVisible() { Calls.add("visible"); }
}
