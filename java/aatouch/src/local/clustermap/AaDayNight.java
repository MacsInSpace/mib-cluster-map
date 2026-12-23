package local.clustermap;

import org.dsi.ifc.generalvehiclestates.AirbagData;
import org.dsi.ifc.generalvehiclestates.TLOViewOptions;
import org.dsi.ifc.generalvehiclestates.TankInfo;
import org.dsi.ifc.global.CarViewOption;

/**
 * mib-cluster-map: the car's day or night design for AaTouch's cursor, from
 * the stock DSIGeneralVehicleStates, attribute 16 (DISPLAYDAYNIGHTDESIGN: the
 * design the MMI and the cockpit show; the speed badge's CarSpeed reads the
 * same). A listener of our own, subscribed while the cursor is on (keep(),
 * from AaTouch's settings round) and let go when it is off. Nothing is sent
 * to the car.
 *
 * night(): 1 night, 0 day, -1 not known yet (the cursor is then drawn as at
 * night, white). A value the car marks not valid counts as day, as in
 * CarSpeed. Log: AaTouch's ("cursor: day design" / "cursor: night design").
 *
 * The look the cursor is drawn in, nightLook(), by CLUSTERMAP_AA_TOUCH_LOOK:
 * 0 (default) automatic, best first:
 *   1. the centre screen right under the cursor: the hook keeps a small
 *      brightness map of the centre screen's picture (SCREEN, from
 *      src/screen_luma.c, while WANT asks for it) and readScreen() averages
 *      the SQUARE px around the cursor, so a dark dot sits on a light list and
 *      a white one on a dark map or Spotify, whatever look the phone uses;
 *   2. the cockpit's map while the player measures it (PICTURE,
 *      "<1 light, 0 dark> <mean>", fresh for PICTURE_FRESH_MS);
 *   3. the car's design.
 * 4 the cockpit's map, else the car's design (2. and 3. above, with no read
 *   of the centre screen: lighter for gal).
 * 1 the car's design; 2 always for a light picture (the dark dot); 3 always
 * for a dark picture (the white dot). The phone never tells the car its look,
 * so only the pictures can say it.
 */
final class AaDayNight implements org.dsi.ifc.generalvehiclestates.DSIGeneralVehicleStatesListener {
    private static final String SERVICE = "org.dsi.ifc.generalvehiclestates.DSIGeneralVehicleStates";
    private static final int ATTR_DAYNIGHT = 16, VALID = 1;

    private static volatile int night = -1;
    private static final String PICTURE = "/tmp/clustermap-picture.theme";
    private static final long PICTURE_FRESH_MS = 6000L;
    /* CLUSTERMAP_AA_TOUCH_LOOK, and the picture as last read: -1 not fresh, 0 dark, 1 light. */
    static volatile int lookMode;
    private static volatile int picture = -1;
    /* The centre screen under the cursor (the hook's SCREEN map): -1 not known, 0 dark, 1 light. */
    private static final String SCREEN = "/tmp/clustermap-screen.luma", WANT = "/tmp/clustermap-screen.want";
    private static final int SQUARE = 40, LIGHT = 130, DARK = 100, HEADER = 16;
    private static volatile int screen = -1;
    private static int screenMean = -1;
    private static boolean wanted, saidScreen;
    private static String lookSaid = "";
    private static final AaDayNight LISTENER = new AaDayNight();
    private static Object dsi;          // the service we are subscribed on; AaTouch's thread only
    private static boolean saidMissing;

    private AaDayNight() {
    }

    static int night() {
        return night;
    }

    /** Whether the cursor is drawn in its night look (the white dot). */
    static boolean nightLook() {
        int m = lookMode;
        if (m == 2) {
            return false;
        }
        if (m == 3) {
            return true;
        }
        int sc = screen;
        if (m == 0 && sc >= 0) {
            return sc == 0;
        }
        int p = picture;
        if ((m == 0 || m == 4) && p >= 0) {
            return p == 0;
        }
        return night != 0; // not known yet: white
    }

    /** From AaTouch's round: the player's measure again; true when the look to draw changed. */
    static boolean readPicture() {
        boolean before = nightLook();
        int p = -1;
        java.io.FileInputStream in = null;
        try {
            java.io.File f = new java.io.File(PICTURE);
            long age = System.currentTimeMillis() - f.lastModified();
            if (f.exists() && age >= -PICTURE_FRESH_MS && age < PICTURE_FRESH_MS) {
                in = new java.io.FileInputStream(f);
                int c = in.read();
                p = c == '1' ? 1 : c == '0' ? 0 : -1;
            }
        } catch (Throwable ignored) {
            p = -1;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
        picture = p;
        say();
        return nightLook() != before;
    }

    /* The look's source, logged when it changes (the screen's mean with it). */
    private static void say() {
        int m = lookMode, p = picture, sc = screen;
        String said = m == 2 ? "always for a light picture" : m == 3 ? "always for a dark picture"
                : m == 0 && sc >= 0 ? (sc == 1 ? "the screen under the cursor: light" : "the screen under the cursor: dark")
                : (m == 0 || m == 4) && p >= 0 ? (p == 1 ? "the phone's picture: light" : "the phone's picture: dark")
                : night < 0 ? "the car's design (not known yet)" : night == 1 ? "the car's design: night" : "the car's design: day";
        if (!said.equals(lookSaid)) {
            lookSaid = said;
            AaTouch.log(m == 0 && sc >= 0 ? new StringBuffer(80).append("cursor look: ").append(said)
                    .append(" (mean ").append(screenMean).append(')').toString() : cat("cursor look: ", said));
        }
    }

    /**
     * Whether the hook keeps the centre screen's map (SCREEN): asked for with
     * the WANT file while the cursor is on in the automatic look (0), as the map
     * costs gal a picture read ten times a second. From AaTouch's settings round.
     */
    static void want(boolean on) {
        if (on == wanted) {
            return;
        }
        wanted = on;
        try {
            java.io.File f = new java.io.File(WANT);
            if (on) {
                new java.io.FileOutputStream(f).close();
            } else {
                f.delete();
                screen = -1;
            }
        } catch (Throwable t) {
            AaTouch.log(cat("cursor look: the screen map not asked for: ", t.toString()));
        }
    }

    /**
     * From AaTouch's thread, about every 100 ms while the cursor shows: the
     * SQUARE px around the cursor at x, y (screen pixels) in the hook's map,
     * light from LIGHT, dark again from DARK, as the cockpit's picture; true
     * when the look to draw changed. Map: "CMS1", u16 map width and height,
     * u16 picture width and height, u32 count, little-endian, then a byte per
     * point, row by row (src/screen_luma.c). Android Auto's window on the
     * screen (AaUnit) is taken to show the whole picture.
     */
    static boolean readScreen(int x, int y) {
        boolean before = nightLook();
        int sc = -1;
        java.io.RandomAccessFile in = null;
        try {
            java.io.File f = new java.io.File(SCREEN);
            if (wanted && f.exists()) {
                in = new java.io.RandomAccessFile(f, "r");
                byte[] h = new byte[HEADER];
                in.readFully(h);
                int mw = u16(h, 4), mh = u16(h, 6);
                int ww = AaUnit.right - AaUnit.left, wh = AaUnit.bottom - AaUnit.top;
                if (h[0] == 'C' && h[1] == 'M' && h[2] == 'S' && h[3] == '1' && mw > 0 && mh > 0 && ww > 0 && wh > 0
                        && in.length() >= HEADER + (long) mw * mh) {
                    int cx = (x - AaUnit.left) * mw / ww, cy = (y - AaUnit.top) * mh / wh;
                    int hx = Math.max(1, SQUARE * mw / ww / 2), hy = Math.max(1, SQUARE * mh / wh / 2);
                    int x0 = Math.max(0, cx - hx), x1 = Math.min(mw, cx + hx);
                    int y0 = Math.max(0, cy - hy), y1 = Math.min(mh, cy + hy);
                    if (x1 > x0 && y1 > y0) {
                        byte[] row = new byte[x1 - x0];
                        long sum = 0;
                        for (int r = y0; r < y1; r++) {
                            in.seek(HEADER + (long) r * mw + x0);
                            in.readFully(row);
                            for (int i = 0; i < row.length; i++) {
                                sum += row[i] & 0xff;
                            }
                        }
                        int mean = (int) (sum / ((long) (x1 - x0) * (y1 - y0)));
                        int last = screen;
                        sc = last != 1 && mean >= LIGHT ? 1 : last != 0 && mean <= DARK ? 0
                                : last >= 0 ? last : mean > (LIGHT + DARK) / 2 ? 1 : 0;
                        screenMean = mean;
                    }
                }
            }
        } catch (Throwable ignored) {
            sc = screen; // caught mid-write: keep the look, the next round reads it again
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
        if (sc >= 0 && !saidScreen) {
            saidScreen = true;
            AaTouch.log("cursor look: the centre screen's map is there (the colour follows what is under the cursor)");
        }
        screen = sc;
        say();
        return nightLook() != before;
    }

    private static int u16(byte[] b, int at) {
        return (b[at] & 0xff) | (b[at + 1] & 0xff) << 8;
    }

    private static String cat(String a, String b) {
        return new StringBuffer(a).append(b).toString();
    }

    /** Subscribed while on, let go when not; again if the service changed. */
    static void keep(boolean on) {
        try {
            if (!on) {
                if (dsi != null) {
                    notification(dsi, "clearNotification");
                    dsi = null;
                    night = -1;
                }
                return;
            }
            Object s = service();
            if (s == null) {
                if (!saidMissing) {
                    saidMissing = true;
                    AaTouch.log("cursor: no vehicle states service yet, white until the car says day or night");
                }
                return;
            }
            if (s != dsi) {
                if (dsi != null) {
                    notification(dsi, "clearNotification");
                }
                notification(s, "setNotification");
                dsi = s;
                AaTouch.log("cursor: day/night from the car's design (vehicle states 16)");
            }
        } catch (Throwable t) {
            AaTouch.log(new StringBuffer(96).append("cursor: day/night not followed: ").append(t).toString());
        }
    }

    private static void notification(Object s, String name) throws Exception {
        Class base = Class.forName("org.dsi.ifc.base.DSIBase");
        base.getMethod(name, new Class[] {Integer.TYPE, Class.forName("org.dsi.ifc.base.DSIListener")})
                .invoke(s, new Object[] {new Integer(ATTR_DAYNIGHT), LISTENER});
    }

    /* The stock service, through the framework's own BundleContext (as AaInputLog). */
    private static Object service() throws Exception {
        Object fw = AaUnit.framework();
        Object bc = fw == null ? null : Class.forName("de.audi.atip.base.IFrameworkAccess")
                .getMethod("getBundleCxt", new Class[0]).invoke(fw, new Object[0]);
        Class bcc = Class.forName("org.osgi.framework.BundleContext");
        Object ref = bc == null ? null : bcc.getMethod("getServiceReference",
                new Class[] {Class.forName("java.lang.String")}).invoke(bc, new Object[] {SERVICE});
        return ref == null ? null : bcc.getMethod("getService",
                new Class[] {Class.forName("org.osgi.framework.ServiceReference")}).invoke(bc, new Object[] {ref});
    }

    public void updateDisplayDayNightDesign(boolean b, int valid) {
        int n = b && valid == VALID ? 1 : 0;
        if (n != night) {
            night = n;
            AaTouch.log(n == 1 ? "cursor: night design" : "cursor: day design");
            AaTouch.dayNightChanged();
        }
    }

    public void asyncException(int code, String message, int requestType) {
        AaTouch.log(new StringBuffer(64).append("cursor: vehicle states exception ").append(code).append(' ')
                .append(message).toString());
    }

    /* The rest of the interface: not asked for, so not expected; nothing to do. */
    public void updateVehicleStandstill(boolean b, int valid) { }
    public void updateAirbagData(AirbagData a, int valid) { }
    public void updateTankInfo(TankInfo t, int valid) { }
    public void updateDimmedHeadlight(boolean b, int valid) { }
    public void updateAcousticParkingSystem(boolean b, int valid) { }
    public void updateReverseGear(boolean b, int valid) { }
    public void updateCarVelocityThreshold(boolean b, int valid) { }
    public void updateTVVelocityThreshold(boolean b, int valid) { }
    public void updateHDDVelocityThreshold(boolean b, int valid) { }
    public void updateBrowserSlideShowVelocityThreshold(boolean b, int valid) { }
    public void updateBrowserBordBookVelocityThreshold(boolean b, int valid) { }
    public void updateBrowserTravelAgentVelocityThreshold(boolean b, int valid) { }
    public void updateBrowserWebVelocityThreshold(boolean b, int valid) { }
    public void updateBWSVelocityThreshold(boolean b, int valid) { }
    public void updateRadiotextVelocityThreshold(boolean b, int valid) { }
    public void updateBTBondingVelocityThreshold(boolean b, int valid) { }
    public void updateMessagingVelocityThreshold(boolean b, int valid) { }
    public void updateDestinationInputVelocityThreshold(boolean b, int valid) { }
    public void updateDSSSViewOption(CarViewOption o, int valid) { }
    public void updateServiceKeyData(byte[] d, int valid) { }
    public void updateServiceKeyViewOption(CarViewOption o, int valid) { }
    public void updatePersonalizationStatus(boolean b, int i, int valid) { }
    public void updateTLOViewOptions(TLOViewOptions o, int valid) { }
    public void updateEmergencyAssistVolLowering(int i, int valid) { }
    public void updateParkingBrake(boolean b, int valid) { }
}
