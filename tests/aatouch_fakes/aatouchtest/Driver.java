package aatouchtest;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.lang.reflect.Method;
import local.clustermap.AaTouch;
import org.dsi.ifc.androidauto2.TouchEvent;

public class Driver {
    public static final class FakeProxy {
        int calls, source = -1, action = -1, pointer = -1, x = -1, y = -1, pid = -1;
        public void postTouchEvent(int source, TouchEvent[] events, int action, int pointer) {
            calls++;
            this.source = source;
            this.action = action;
            this.pointer = pointer;
            if (events != null && events.length > 0) {
                x = events[0].getX();
                y = events[0].getY();
                pid = events[0].getPointerID();
            }
        }
    }
    static void fail(String s) {
        System.out.println("AATOUCH_TEST_FAIL " + s);
        System.exit(1);
    }
    public static void main(String[] a) throws Exception {
        File f = new File(System.getProperty("clustermap.aatouch.conf"));
        if (AaTouch.touchCursorEnabled()) fail("default off");
        Writer w = new OutputStreamWriter(new FileOutputStream(f), "ISO-8859-1");
        w.write("CLUSTERMAP_AA_TOUCH_CURSOR=1\n");
        w.close();
        Thread.sleep(2100);
        if (!AaTouch.touchCursorEnabled()) fail("=1 on");
        if (AaTouch.isNight() || AaTouch.nightState() != -1) fail("night initial");
        AaTouch.setNightMode(true);
        if (!AaTouch.isNight() || AaTouch.nightState() != 1) fail("night");
        AaTouch.setNightMode(false);
        if (AaTouch.isNight() || AaTouch.nightState() != 0) fail("day");
        FakeProxy p = new FakeProxy();
        AaTouch.attach(p);
        AaTouch.tap(12, 34);
        if (p.calls != 2) fail("tap calls " + p.calls);
        if (p.source != 1 || p.action != 1 || p.pointer != 0 || p.x != 12 || p.y != 34 || p.pid != 0)
            fail("tap values " + p.source + " " + p.action + " " + p.pointer + " " + p.x + "," + p.y + " " + p.pid);
        Class<?> tc = Class.forName("de.audi.atip.hmi.event.TouchCursor");
        Method tapMove = tc.getDeclaredMethod("isTapMove", int.class);
        tapMove.setAccessible(true);
        if (!((Boolean) tapMove.invoke(null, 12)).booleanValue()) fail("tap move at limit");
        if (((Boolean) tapMove.invoke(null, 13)).booleanValue()) fail("drag treated as tap");
        System.out.println("AATOUCH_TEST_OK");
    }
}
