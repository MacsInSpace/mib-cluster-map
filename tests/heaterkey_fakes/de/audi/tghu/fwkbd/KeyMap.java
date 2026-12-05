package de.audi.tghu.fwkbd;

/* Test stand-in: CAR (7) is panel key 6, as org.dsi.ifc.keypanel's KEY_CAR. */
public final class KeyMap {
    public static int hkCode2DSIEvent(int hk) {
        return hk == 7 ? 6 : 0;
    }
}
