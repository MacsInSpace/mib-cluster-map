package de.audi.atip.hmi.event;

import de.audi.atip.hmi.HMITerminal;
import de.audi.atip.hmi.IRootWindow;
import de.audi.atip.hmi.view.IGUIManager;
import de.audi.atip.timer.Timer;
import de.audi.atip.timer.TimerListener;
import de.audi.tghu.fwhmi.AbstractWindow;
import de.audi.tghu.hmi.view.HWGManager;
import fi.hybrid.a2dg.Graphics2D;
import fi.hybrid.a2dg.Path;
import fi.hybrid.a2dg.SolidPaint;
import fi.hybrid.hwg.Bitmap;
import fi.hybrid.hwg.Composite;

/**
 * AATOUCH: draws the cursor over the Android Auto screen. New class, not part
 * of lsd.jxe.
 *
 * Works like the firmware's WidgetFinderDiag markers: a screen-sized composite
 * in front of everything in the HWGManager root composite, holding one small
 * texture with a round cursor. Moving the cursor moves the texture and
 * repaints through IRootWindow.repaint(), the HMI's normal paint call.
 * The colour follows the car's day/night mode: a white circle with a dark rim
 * at night, a dark circle with a light rim in the day. The texture is redrawn
 * only when the mode changes.
 * Only called on the HMI thread, from the touch cursor's HMI jobs (queued
 * through Hmi.post) and its hide timer, which is also the thread that paints.
 *
 * The cursor hides itself after HIDE_AFTER_MS without touchpad use. The hide
 * timer goes through TimerSyncer, which posts the timeout as an event, so it
 * also runs on the HMI thread (as for the radio preset popup's hide timer).
 * The touch cursor's event filter only queues the show/hide jobs on that
 * same thread.
 */
final class TouchCursorView {

    private static final int SIZE = 16;
    private static final int SCREEN_WIDTH = 800;
    private static final int SCREEN_HEIGHT = 480;
    // HWGManager.getTexture format, as WidgetFinderDiag uses it
    private static final int TEXTURE_FORMAT = 3;
    // In front of everything, as for WidgetFinderDiag
    private static final int DEPTH_FRONT = Integer.MIN_VALUE;
    private static final long HIDE_AFTER_MS = 5000;

    private static final int NIGHT_FILL = 0xF8FFFFFF;
    private static final int NIGHT_RIM = 0xB0000000;
    private static final int DAY_FILL = 0xF0202020;
    private static final int DAY_RIM = 0xD8FFFFFF;

    private static HWGManager hwg = null;
    private static Composite composite = null;
    private static Bitmap texture = null;
    private static boolean attached = false;
    private static boolean failed = false;
    private static boolean themeValid = false;
    private static boolean themeNight = false;
    private static Timer hideTimer = null;
    private static ATIPEventListener lastReceiver = null;

    private TouchCursorView() {
    }

    /** Shows the cursor with its centre at x, y in screen pixels. */
    static void show(ATIPEventListener receiver, int x, int y, boolean night) {
        if (failed || !(receiver instanceof AbstractWindow)) {
            return;
        }
        try {
            if (texture == null && !create((AbstractWindow) receiver)) {
                return;
            }
            if (!themeValid || themeNight != night) {
                themeValid = true;
                themeNight = night;
                draw(night);
            }
            texture.setPosition(x - SIZE / 2, y - SIZE / 2);
            if (!attached) {
                attached = hwg.getRootComposite().addDrawable(composite, DEPTH_FRONT);
                if (!attached) {
                    log("could not attach the cursor");
                }
            }
            ((IRootWindow) receiver).repaint();
            lastReceiver = receiver;
            restartHideTimer();
        } catch (Throwable t) {
            fail(t);
        }
    }

    static void hide(ATIPEventListener receiver) {
        TouchCursor.noteHidden();
        if (!attached || failed) {
            return;
        }
        try {
            hwg.getRootComposite().removeDrawable(composite);
            attached = false;
            if (receiver instanceof IRootWindow) {
                ((IRootWindow) receiver).repaint();
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    private static void restartHideTimer() {
        if (hideTimer == null) {
            TimerListener onTimeout = new TimerListener() {
                public void fireTimer(Timer timer) {
                    hide(lastReceiver);
                }

                public void cancelTimer(Timer timer) {
                }
            };
            hideTimer = new Timer("TouchCursorHideTimer", HIDE_AFTER_MS, true, new TimerSyncer(onTimeout));
        }
        hideTimer.restart();
    }

    private static boolean create(AbstractWindow window) {
        HMITerminal terminal = window.getFramework().getHMITerminalRegistry().getTerminal(window.getTerminalID());
        IGUIManager manager = terminal.getGUIManager();
        if (!(manager instanceof HWGManager)) {
            TouchCursor.log(new StringBuffer("no HWGManager to draw the cursor: ").append(manager).toString());
            failed = true;
            return false;
        }
        hwg = (HWGManager) manager;
        composite = hwg.getComposite(SCREEN_WIDTH, SCREEN_HEIGHT);
        composite.setPosition(0, 0);
        texture = hwg.getTexture(TEXTURE_FORMAT, SIZE, SIZE);
        composite.addDrawable(texture, 0);
        return true;
    }

    /** Draws the round cursor into the texture. */
    private static void draw(boolean night) {
        Path path = new Path(16, 64);
        SolidPaint fill = new SolidPaint(night ? NIGHT_FILL : DAY_FILL);
        SolidPaint rim = new SolidPaint(night ? NIGHT_RIM : DAY_RIM);
        Graphics2D g = Graphics2D.getInstance();
        int quality = g.getRenderingQuality();
        try {
            g.getTransform().setIdentity();
            g.setRenderingQuality(Graphics2D.RENDERING_QUALITY_BEST);
            g.bindTarget(texture);
            try {
                g.clear(0x00000000);
                // Path.appendEllipse takes the centre x, y and the full width and height.
                path.appendEllipse(SIZE / 2.0f, SIZE / 2.0f, SIZE - 4.0f, SIZE - 4.0f);
                g.setStroke(rim);
                g.setStrokeWidth(1.5f);
                g.setFill(fill);
                g.fillAndStrokePath(path);
                g.setStroke(null);
                g.setFill(null);
            } finally {
                g.releaseTarget();
            }
        } finally {
            g.setRenderingQuality(quality);
            path.dispose();
            fill.dispose();
            rim.dispose();
        }
    }

    private static void log(String message) {
        TouchCursor.log(message);
    }

    private static void fail(Throwable t) {
        // Stop drawing for the rest of this HMI run, touches still work
        failed = true;
        TouchCursor.log("drawing the cursor failed", t);
    }
}
