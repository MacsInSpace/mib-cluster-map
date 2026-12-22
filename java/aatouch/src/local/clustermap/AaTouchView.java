package local.clustermap;

/**
 * mib-cluster-map: draws AaTouch's cursor over the Android Auto screen, as
 * upstream PR #334's TouchCursorView does and the firmware's
 * WidgetFinderDiag markers: a screen-sized composite in front of everything
 * in the HWGManager's root composite, holding one small texture with a round
 * cursor. Moving the cursor moves the texture and repaints. A 9 px dot,
 * white with a soft dark shadow at night, dark grey with a soft white glow
 * by day (as the speed badge's text), after the car's day/night design
 * (AaDayNight); the texture is drawn again only when that changes. The
 * shadow or glow is HALO rings of fading alpha around the dot (HALO_ALPHA,
 * drawn outer first, so each band ends up at 19, 34, 54 and 77 percent).
 *
 * The newer Audi interface has other graphics classes: there AaTouchViewEal
 * draws the same cursor (AaUnit tells which).
 *
 * The stock graphics classes (de.audi.tghu.hmi.view.HWGManager,
 * fi.hybrid.hwg, fi.hybrid.a2dg) are reached through reflection. Only called
 * on the HMI thread, which is also the thread that paints. The first failure
 * stops the drawing for the rest of the HMI's run (taps still work) and is
 * logged.
 */
final class AaTouchView {
    static final int SIZE = 24, SCREEN_W = 800, SCREEN_H = 480;
    static final float DOT = 9.0f;
    /* Feedback: the dot's size for a moment after a click, and while a drag
       holds a finger down on the phone (odd, so they stay round). */
    static final int DOT_TAP = 11, DOT_GRAB = 13;
    /* fi.hybrid.hwg.Bitmap.RGBA, as NaviMapInfoTextWidget's framed text. Not
       3 (ALPHA, WidgetFinderDiag's one-colour highlight): that keeps no colour,
       so on an A6 C7.5 the dark parts (the day dot, the night shadow) were
       not drawn and only the light ones showed. */
    private static final int TEXTURE_FORMAT = 1;
    private static final int DEPTH_FRONT = Integer.MIN_VALUE; // in front of everything
    private static final int TERMINAL = 0;
    private static final int RENDERING_QUALITY_BEST = 4610;
    static final int NIGHT_FILL = 0xFAFFFFFF, NIGHT_HALO = 0x000000;
    static final int DAY_FILL = 0xF5282828, DAY_HALO = 0xFFFFFF;
    /* Outermost ring first, 4 px out to 1 px out; blended over each other. */
    static final int[] HALO_ALPHA = {48, 48, 77, 128};

    private static boolean failed, attached;
    private static Object root, composite, texture;
    private static int theme = -1; // 0 day, 1 night as drawn, -1 not yet
    private static int drawnDot = -1; // the dot's size as drawn

    private AaTouchView() {
    }

    /** The cursor with its centre at x, y, the dot dot px across (DOT, DOT_TAP or DOT_GRAB). */
    static void show(int x, int y, boolean night, int dot, Object receiver) {
        if (failed) {
            return;
        }
        try {
            if (AaUnit.kind() == AaUnit.NEW) {
                Object gui = gui();
                if (gui != null && AaTouchViewEal.show(gui, x, y, night, dot)) {
                    repaint(receiver);
                }
                return;
            }
            if (texture == null && !create()) {
                return;
            }
            int t = night ? 1 : 0;
            if (t != theme || dot != drawnDot) {
                draw(night, dot);
                theme = t;
                drawnDot = dot;
            }
            call(texture, "fi.hybrid.hwg.Drawable", "setPosition", new Class[] {Integer.TYPE, Integer.TYPE},
                    new Object[] {new Integer(x - SIZE / 2), new Integer(y - SIZE / 2)});
            if (!attached) {
                Object ok = call(root, "fi.hybrid.hwg.Composite", "addDrawable",
                        new Class[] {Class.forName("fi.hybrid.hwg.Drawable"), Integer.TYPE},
                        new Object[] {composite, new Integer(DEPTH_FRONT)});
                attached = Boolean.TRUE.equals(ok);
                if (!attached) {
                    AaTouch.log("cursor: could not be put on screen");
                }
            }
            repaint(receiver);
        } catch (Throwable t) {
            fail(t);
        }
    }

    static void hide(Object receiver) {
        if (failed || !shown()) {
            return;
        }
        try {
            if (AaUnit.kind() == AaUnit.NEW) {
                AaTouchViewEal.hide();
                repaint(receiver);
                return;
            }
            call(root, "fi.hybrid.hwg.Composite", "removeDrawable",
                    new Class[] {Class.forName("fi.hybrid.hwg.Drawable")}, new Object[] {composite});
            attached = false;
            repaint(receiver);
        } catch (Throwable t) {
            fail(t);
        }
    }

    static boolean shown() {
        return attached || AaTouchViewEal.shown();
    }

    /** In NEW: the display's size, when Android Auto's start has not told it. */
    static void size() {
        try {
            Object gui = gui();
            if (gui != null) {
                Class c = gui.getClass();
                AaUnit.size(((Integer) c.getMethod("getScreenWidth", new Class[0]).invoke(gui, new Object[0]))
                        .intValue(), ((Integer) c.getMethod("getScreenHeight", new Class[0])
                        .invoke(gui, new Object[0])).intValue(), 0, 0, 0, 0);
            }
        } catch (Throwable t) {
            AaUnit.sized = true; // once is enough: 800x480 stays
            AaTouch.log(AaTouch.cat("screen: size not known: ", t));
        }
    }

    /* The terminal's drawing manager, null while the framework is not up. */
    private static Object gui() throws Exception {
        Object fw = AaUnit.framework();
        if (fw == null) {
            return null;
        }
        Object reg = call(fw, "de.audi.atip.base.IFrameworkAccess", "getHMITerminalRegistry", new Class[0],
                new Object[0]);
        Object term = call(reg, "de.audi.atip.hmi.IHMITerminalRegistry", "getTerminal",
                new Class[] {Integer.TYPE}, new Object[] {new Integer(TERMINAL)});
        return call(term, "de.audi.atip.hmi.HMITerminal", "getGUIManager", new Class[0], new Object[0]);
    }

    private static boolean create() throws Exception {
        Object gui = gui();
        if (gui == null) {
            return false;
        }
        Class hc = Class.forName("de.audi.tghu.hmi.view.HWGManager");
        if (!hc.isInstance(gui)) {
            failed = true;
            AaTouch.log(new StringBuffer(96).append("cursor: no HWGManager to draw on: ").append(gui).toString());
            return false;
        }
        root = hc.getMethod("getRootComposite", new Class[0]).invoke(gui, new Object[0]);
        composite = hc.getMethod("getComposite", new Class[] {Integer.TYPE, Integer.TYPE})
                .invoke(gui, new Object[] {new Integer(SCREEN_W), new Integer(SCREEN_H)});
        call(composite, "fi.hybrid.hwg.Drawable", "setPosition", new Class[] {Integer.TYPE, Integer.TYPE},
                new Object[] {new Integer(0), new Integer(0)});
        texture = hc.getMethod("getTexture", new Class[] {Integer.TYPE, Integer.TYPE, Integer.TYPE})
                .invoke(gui, new Object[] {new Integer(TEXTURE_FORMAT), new Integer(SIZE), new Integer(SIZE)});
        call(composite, "fi.hybrid.hwg.Composite", "addDrawable",
                new Class[] {Class.forName("fi.hybrid.hwg.Drawable"), Integer.TYPE},
                new Object[] {texture, new Integer(0)});
        AaTouch.log("cursor: made (24 px texture, 9 px dot, 11 for a click, 13 while held, in a screen-sized composite)");
        return true;
    }

    /* The round cursor into the texture. */
    private static void draw(boolean night, int dot) throws Exception {
        Class gc = Class.forName("fi.hybrid.a2dg.Graphics2D");
        Class paint = Class.forName("fi.hybrid.a2dg.Paint");
        Object g = gc.getMethod("getInstance", new Class[0]).invoke(null, new Object[0]);
        Object path = Class.forName("fi.hybrid.a2dg.Path").getConstructor(new Class[] {Integer.TYPE, Integer.TYPE})
                .newInstance(new Object[] {new Integer(16), new Integer(64)});
        Class sp = Class.forName("fi.hybrid.a2dg.SolidPaint");
        Object fill = sp.getConstructor(new Class[] {Integer.TYPE})
                .newInstance(new Object[] {new Integer(night ? NIGHT_FILL : DAY_FILL)});
        Object[] halo = new Object[HALO_ALPHA.length];
        for (int i = 0; i < halo.length; i++) {
            halo[i] = sp.getConstructor(new Class[] {Integer.TYPE}).newInstance(new Object[] {
                new Integer((HALO_ALPHA[i] << 24) | (night ? NIGHT_HALO : DAY_HALO))});
        }
        Object quality = gc.getMethod("getRenderingQuality", new Class[0]).invoke(g, new Object[0]);
        try {
            Object tr = gc.getMethod("getTransform", new Class[0]).invoke(g, new Object[0]);
            tr.getClass().getMethod("setIdentity", new Class[0]).invoke(tr, new Object[0]);
            gc.getMethod("setRenderingQuality", new Class[] {Integer.TYPE})
                    .invoke(g, new Object[] {new Integer(RENDERING_QUALITY_BEST)});
            gc.getMethod("bindTarget", new Class[] {Class.forName("fi.hybrid.hwg.Bitmap")})
                    .invoke(g, new Object[] {texture});
            try {
                gc.getMethod("clear", new Class[] {Integer.TYPE}).invoke(g, new Object[] {new Integer(0)});
                // The halo's rings, outermost first, then the dot: each a filled
                // ellipse, centre x, y, then the full width and height. The
                // centre is on a pixel's middle, so the odd 9 px dot is round.
                Class pc = Class.forName("fi.hybrid.a2dg.Path");
                java.lang.reflect.Method ellipse = path.getClass().getMethod("appendEllipse",
                        new Class[] {Float.TYPE, Float.TYPE, Float.TYPE, Float.TYPE});
                java.lang.reflect.Method reset = path.getClass().getMethod("clear", new Class[0]);
                java.lang.reflect.Method setFill = gc.getMethod("setFill", new Class[] {paint});
                java.lang.reflect.Method fillPath = gc.getMethod("fillPath", new Class[] {pc});
                Float c = new Float(SIZE / 2.0f + 0.5f);
                for (int i = 0; i <= halo.length; i++) {
                    float d = dot + 2.0f * (halo.length - i);
                    reset.invoke(path, new Object[0]);
                    ellipse.invoke(path, new Object[] {c, c, new Float(d), new Float(d)});
                    setFill.invoke(g, new Object[] {i < halo.length ? halo[i] : fill});
                    fillPath.invoke(g, new Object[] {path});
                }
                setFill.invoke(g, new Object[] {null});
            } finally {
                gc.getMethod("releaseTarget", new Class[0]).invoke(g, new Object[0]);
            }
        } finally {
            gc.getMethod("setRenderingQuality", new Class[] {Integer.TYPE}).invoke(g, new Object[] {quality});
            dispose(path);
            dispose(fill);
            for (int i = 0; i < halo.length; i++) {
                dispose(halo[i]);
            }
        }
    }

    private static void dispose(Object o) {
        try {
            o.getClass().getMethod("dispose", new Class[0]).invoke(o, new Object[0]);
        } catch (Throwable ignored) {
        }
    }

    /* The HMI's normal paint call on the event's window, else the terminal's refresh. */
    private static void repaint(Object receiver) throws Exception {
        Class rw = Class.forName("de.audi.atip.hmi.IRootWindow");
        if (receiver != null && rw.isInstance(receiver)) {
            rw.getMethod("repaint", new Class[0]).invoke(receiver, new Object[0]);
            return;
        }
        Object fw = AaUnit.framework();
        Object s = fw == null ? null : call(fw, "de.audi.atip.base.IFrameworkAccess", "getHMIService",
                new Class[0], new Object[0]);
        if (s != null) {
            call(s, "de.audi.atip.hmi.HMIService", "refreshTerminal", new Class[] {Integer.TYPE},
                    new Object[] {new Integer(TERMINAL)});
        }
    }

    private static Object call(Object target, String type, String name, Class[] sig, Object[] args)
            throws Exception {
        return Class.forName(type).getMethod(name, sig).invoke(target, args);
    }

    private static void fail(Throwable t) {
        failed = true;
        AaTouch.log(new StringBuffer(96).append("cursor: drawing failed, off until the next start: ")
                .append(t instanceof java.lang.reflect.InvocationTargetException
                        ? ((java.lang.reflect.InvocationTargetException) t).getTargetException() : t).toString());
    }
}
