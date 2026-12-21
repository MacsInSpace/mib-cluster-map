package de.vw.mib.asl.internal.navigation.map.kombi;

class MapViewerKombiDataPool {
    boolean auto; int zoom = 1000; int autoLast = 2500;
    public boolean isAutozoomActive() { return auto; }
    public void setAutozoomActive(boolean b) { auto = b; Calls.add("auto(" + b + ")"); }
    public int getZoomLevel() { return zoom; }
    public void setZoomLevel(int z) { zoom = z; Calls.add("pool.zoom(" + z + ")"); }
    public void setRecommendedZoom(float f) { Calls.add("recommended(" + (int) f + ")"); }
    public int getAutoZoomRecommendedZoomLast() { return autoLast; }
}
