package local.clustermap;

/**
 * mib-cluster-map: what differs for the touchpad cursor between the two
 * generations of Audi's interface, told apart by their drawing manager:
 *
 *  - OLD (A6/A7 C7.5: K3663, P3634, K3341, K1006): HWGManager. Android Auto
 *    is screen 240000, the phone's kind model 1122, finger moves are keypanel
 *    mode 6 (map panning), the picture is 800x480;
 *  - NEW (AUG22, AU37x, AU43x, AU62x, AU276): EALManager. Screen 3200000,
 *    model 4239, mode 25 (MIB2 gestures, which the car's own map panning
 *    uses), and the size is the car's: 1024x480, 800x480, or 1440x542 with
 *    Android Auto in a window (the TT's and R8's only display);
 *  - NONE (VW, SEAT, Skoda): neither, so no cursor, and nothing is changed.
 */
final class AaUnit {
    static final int NONE = 0, OLD = 1, NEW = 2;
    /* KbdService's keypanels in NEW: the pad on the dial, the large pad, and
       the one that sends the older gestures (its positions run to 256). */
    static final int PAD_DIAL = 5, PAD_LARGE = 6, PAD_AB3 = 15;

    private static int kind = -1;

    /* The display, and the part of it that Android Auto's picture is in. */
    static volatile int width = 800, height = 480;
    static volatile int left, top, right = 800, bottom = 480;
    static volatile boolean sized;
    /* KbdService.getCurrentKeyboardType in NEW, 0 not known (yet). */
    static volatile int pad;

    private AaUnit() {
    }

    static synchronized int kind() {
        if (kind < 0) {
            kind = there("de.audi.tghu.hmi.view.HWGManager") ? OLD
                    : there("de.esolutions.hmi.widgets.audi.base.eal.EALManager") ? NEW : NONE;
        }
        return kind;
    }

    /* Looked up without initializing it: that is the HMI's to do. */
    private static boolean there(String name) {
        try {
            Class.forName(name, false, new AaUnit().getClass().getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * The interface's framework, null while it is not up. OLD's navigation
     * hands it out; NEW's has no such method, there the widgets keep it.
     */
    static Object framework() throws Exception {
        if (there("de.esolutions.hmi.widgets.audi.base.AbstractWidget")) {
            return Class.forName("de.esolutions.hmi.widgets.audi.base.AbstractWidget").getField("framework").get(null);
        }
        return Class.forName("de.audi.tghu.navi.app.Navigation")
                .getMethod("getFramework", new Class[0]).invoke(null, new Object[0]);
    }

    static int aaScreen() {
        return kind() == NEW ? 3200000 : 240000;
    }

    static int phoneModel() {
        return kind() == NEW ? 4239 : 1122;
    }

    static int padMode() {
        return kind() == NEW ? 25 : 6;
    }

    /** A control panel known to have only a knob (types 1 to 4 in NEW). */
    static boolean knobOnly() {
        return pad >= 1 && pad <= 4;
    }

    /**
     * Hundredths of a pad position for one step, a step being about 0.2 mm as
     * the older pads send it. From the stock map panning (TouchMapHandler):
     * 3 mm are 62 positions on the dial's pad and 31 on the large one.
     */
    static int perStep() {
        return pad == PAD_DIAL ? 400 : pad == PAD_AB3 ? 100 : 200;
    }

    /** The display's size and Android Auto's window in it (0 0 0 0: all of it). */
    static void size(int w, int h, int x, int y, int ww, int wh) {
        if (w <= 0 || h <= 0) {
            return;
        }
        boolean window = ww > 0 && wh > 0 && x >= 0 && y >= 0 && x + ww <= w && y + wh <= h;
        width = w;
        height = h;
        left = window ? x : 0;
        top = window ? y : 0;
        right = window ? x + ww : w;
        bottom = window ? y + wh : h;
        sized = true;
        AaTouch.log(new StringBuffer(96).append("screen: ").append(w).append('x').append(h)
                .append(", cursor within ").append(left).append(' ').append(top).append(" to ").append(right)
                .append(' ').append(bottom).toString());
    }
}
