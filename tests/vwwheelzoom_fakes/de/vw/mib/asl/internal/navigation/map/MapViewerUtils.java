package de.vw.mib.asl.internal.navigation.map;

/* Fake: a step of +1/-1 picks zoom index 5/3; index i is i*500. */
public class MapViewerUtils {
    public static float checkZoomLevelIsInRange(float f) { return f > 2000 ? 2000 : f; }
    public static int calculateZoomListIndexForKombiNew(int step) { return 4 + step; }
    public static float calculateZoomLevelByZoomIndex(int i) { return i * 500f; }
}
