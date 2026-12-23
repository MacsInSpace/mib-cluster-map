package aatouchtest;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.lang.reflect.Method;

import local.clustermap.AaTouch;
import de.audi.app.terminalmode.dsi.androidauto2.DSIAndroidAuto2Proxy;
import de.audi.atip.base.IFrameworkAccess;
import de.audi.atip.hmi.HMIService;
import de.audi.atip.hmi.HMITerminal;
import de.audi.atip.hmi.IHMIServiceApp;
import de.audi.atip.hmi.IHMITerminalRegistry;
import de.audi.atip.hmi.KbdGenericSettings;
import de.audi.atip.hmi.KbdService;
import de.audi.atip.hmi.event.ATIPEvent;
import de.audi.atip.hmi.event.EventDispatcher;
import de.audi.atip.hmi.event.EventDispatcherAdmin;
import de.audi.atip.hmi.event.JoystickEvent;
import de.audi.atip.hmi.event.KeyEvent;
import de.audi.atip.hmi.event.TestHmiQueue;
import de.audi.atip.hmi.modelaccess.ChoiceModelApp;
import de.audi.atip.hmi.view.IGUIManager;
import de.audi.atip.hmi.view.Screen;
import de.audi.atip.log.LogChannel;
import de.audi.tghu.fwhmi.AbstractWindow;
import de.audi.tghu.navi.app.Navigation;
import org.dsi.ifc.androidauto2.DSIAndroidAuto2;
import org.dsi.ifc.androidauto2.DSIAndroidAuto2Listener;
import org.dsi.ifc.androidauto2.ServiceConfiguration;
import org.dsi.ifc.androidauto2.TouchEvent;
import org.dsi.ifc.base.DSIListener;

public class Driver {
    public static final class FakeProxy {
        int calls, source = -1, action = -1, pointer = -1, x = -1, y = -1, pid = -1;
        String actions = "";

        public void postTouchEvent(int source, TouchEvent[] events, int action, int pointer) {
            calls++;
            this.source = source;
            this.action = action;
            this.pointer = pointer;
            this.actions += action + ":" + (events != null && events.length > 0 ? events[0].getX() + "," + events[0].getY() : "?") + " ";
            if (events != null && events.length > 0) {
                x = events[0].getX();
                y = events[0].getY();
                pid = events[0].getPointerID();
            }
        }
    }

    static final class FakeDsi implements DSIAndroidAuto2 {
        int notifCalls, clearCalls, touchCalls;
        int[] attrs;
        int clearedAttr = -1;
        DSIListener listener;
        boolean night;
        ServiceConfiguration started;
        int source = -1, action = -1, pointer = -1, x = -1, y = -1;
        String touchLog = "";
        String touchThread = "";

        public void videoFocusNotification(int a, boolean b) { }
        public void audioFocusNotification(int a, boolean b) { }
        public void microphoneNotification(int a, boolean b) { }
        public void navFocusNotification(int a, boolean b) { }
        public void startService(ServiceConfiguration config) { this.started = config; }
        public void postButtonEvent(int key, int state) { }
        public void postTouchEvent(int source, TouchEvent[] events, int action, int pointer) {
            touchCalls++;
            this.source = source;
            this.action = action;
            this.pointer = pointer;
            this.touchThread = Thread.currentThread().getName();
            if (events != null && events.length > 0) {
                this.x = events[0].getX();
                this.y = events[0].getY();
            }
            touchLog += action + ":" + this.x + "," + this.y + "@" + Thread.currentThread().getName() + " ";
        }
        public void postRotaryEvent(int ticks) { }
        public void setNightMode(boolean night) { this.night = night; }
        public void bluetoothPairingResponse(boolean accepted) { }
        public void bluetoothAuthenticationData(String data) { }
        public void setNotification(int[] attrs, DSIListener listener) {
            notifCalls++;
            this.attrs = attrs;
            this.listener = listener;
        }
        public void setNotification(int attr, DSIListener listener) { }
        public void setNotification(DSIListener listener) { }
        public void clearNotification(int[] attrs, DSIListener listener) { }
        public void clearNotification(int attr, DSIListener listener) {
            clearCalls++;
            this.clearedAttr = attr;
            this.listener = listener;
        }
        public void clearNotification(DSIListener listener) { }
    }

    static final class FakeListener implements DSIAndroidAuto2Listener {
        public void asyncException(int code, String message, int requestType) { }
    }

    static final class FakeKbd implements KbdService {
        int mode = -1, calls;
        String thread = "";
        public boolean setRecognizerMode(int mode, KbdGenericSettings settings) {
            this.mode = mode;
            this.calls++;
            this.thread = Thread.currentThread().getName();
            return true;
        }
    }

    static final class FakeChoice implements ChoiceModelApp {
        int value;
        public int getValue() { return this.value; }
    }

    static final class FakeTerminal implements HMITerminal {
        final KbdService kbd;
        FakeTerminal(KbdService kbd) { this.kbd = kbd; }
        public KbdService getKbdService() { return this.kbd; }
        public IGUIManager getGUIManager() { return null; }
    }

    static final class FakeRegistry implements IHMITerminalRegistry {
        final HMITerminal terminal;
        FakeRegistry(HMITerminal terminal) { this.terminal = terminal; }
        public HMITerminal getTerminal(int id) { return this.terminal; }
    }

    static final class FakeService implements HMIService {
        FakeChoice phone;
        FakeTerminal terminal;
        TestHmiQueue queue;
        public ChoiceModelApp getChoiceModel(int id) { return id == 1122 ? this.phone : null; }
        public HMITerminal getHMITerminal(int id) { return this.terminal; }
        public EventDispatcher getEventDispatcher() { return this.queue; }
        public EventDispatcherAdmin getEventDispatcherAdmin() { return this.queue; }
    }

    static final class FakeFramework implements IFrameworkAccess {
        FakeService service;
        FakeRegistry registry;
        public HMIService getHMIService() { return this.service; }
        public IHMIServiceApp getHmiServiceApp() { return this.service; }
        public IHMITerminalRegistry getHMITerminalRegistry() { return this.registry; }
    }

    static final class FakeScreen implements Screen {
        int id;
        FakeScreen(int id) { this.id = id; }
        public int getID() { return this.id; }
    }

    static final class FakeWindow extends AbstractWindow {
        final FakeFramework fw;
        final FakeScreen screen;
        final int terminalId;
        String events = "";
        int repaints;

        FakeWindow(FakeFramework fw, int terminalId, int screenId) {
            this.fw = fw;
            this.terminalId = terminalId;
            this.screen = new FakeScreen(screenId);
        }
        public IFrameworkAccess getFramework() { return this.fw; }
        public int getTerminalID() { return this.terminalId; }
        public Screen getCurrentScreen() { return this.screen; }
        public void repaint() { this.repaints++; }
        public void processEvent(ATIPEvent event) { this.events += event.toString() + " "; }
    }

    static void fail(String s) {
        System.out.println("AATOUCH_TEST_FAIL " + s);
        System.exit(1);
    }

    static void write(String text) throws Exception {
        File f = new File(System.getProperty("clustermap.aatouch.conf"));
        Writer w = new OutputStreamWriter(new FileOutputStream(f), "ISO-8859-1");
        w.write(text);
        w.close();
    }

    static void expect(String what, boolean ok, String got) {
        if (!ok) fail(what + ": " + got);
        System.out.println("ok    " + what);
    }

    public static void main(String[] args) throws Exception {
        File f = new File(System.getProperty("clustermap.aatouch.conf"));
        write("# no line: off\n");
        expect("default off", !AaTouch.touchCursorEnabled(), "enabled");

        TestHmiQueue queue = new TestHmiQueue();
        FakeKbd kbd = new FakeKbd();
        FakeChoice phone = new FakeChoice();
        phone.value = 2;
        FakeTerminal terminal = new FakeTerminal(kbd);
        FakeRegistry registry = new FakeRegistry(terminal);
        FakeService service = new FakeService();
        service.phone = phone;
        service.terminal = terminal;
        service.queue = queue;
        FakeFramework framework = new FakeFramework();
        framework.service = service;
        framework.registry = registry;
        Navigation.fw = framework;
        FakeWindow win = new FakeWindow(framework, 0, 240000);

        // ---- the rewritten proxy (written from scratch): delegation, notification
        // attributes, startService fields, night mode and touch pass-through ----
        FakeDsi dsi = new FakeDsi();
        FakeListener listener = new FakeListener();
        DSIAndroidAuto2Proxy proxy = new DSIAndroidAuto2Proxy(new LogChannel() { }, listener);
        proxy.setNotification(new int[] {7, 8}, listener);
        Method add = DSIAndroidAuto2Proxy.class.getDeclaredMethod("addDSIService", DSIAndroidAuto2.class);
        add.setAccessible(true);
        add.invoke(proxy, dsi);
        expect("proxy notifies the attached service with remembered attributes",
                dsi.notifCalls == 1 && dsi.attrs != null && dsi.attrs.length == 2
                && dsi.attrs[0] == 7 && dsi.attrs[1] == 8 && dsi.listener == listener,
                "calls=" + dsi.notifCalls);
        proxy.clearNotification(7, listener);
        expect("proxy forgets a cleared attribute", dsi.clearCalls == 1 && dsi.clearedAttr == 7,
                "clear=" + dsi.clearCalls + " attr=" + dsi.clearedAttr);
        ServiceConfiguration offConf = new ServiceConfiguration();
        offConf.touchpadAvailable = true;
        offConf.touchscreenAvailable = false;
        proxy.startService(offConf);
        expect("proxy startService with cursor off keeps the config",
                !offConf.touchscreenAvailable && offConf.touchpadAvailable
                && offConf.touchscreenResolutionX == 0 && dsi.started == offConf,
                "screen=" + offConf.touchscreenAvailable + " pad=" + offConf.touchpadAvailable);

        // ---- AaTouch switch, day/night, tap ----
        write("CLUSTERMAP_AA_TOUCH_CURSOR=1\n");
        Thread.sleep(2100);
        expect("=1 on", AaTouch.touchCursorEnabled(), "off");
        expect("night initial", !AaTouch.isNight() && AaTouch.nightState() == -1, "state=" + AaTouch.nightState());
        proxy.setNightMode(true);
        expect("night", AaTouch.isNight() && AaTouch.nightState() == 1 && dsi.night, "state=" + AaTouch.nightState());
        proxy.setNightMode(false);
        expect("day", !AaTouch.isNight() && AaTouch.nightState() == 0 && !dsi.night, "state=" + AaTouch.nightState());
        ServiceConfiguration onConf = new ServiceConfiguration();
        onConf.touchpadAvailable = true;
        onConf.touchscreenAvailable = false;
        proxy.startService(onConf);
        expect("proxy startService with cursor on advertises an 800x480 touchscreen",
                onConf.touchscreenAvailable && !onConf.touchpadAvailable
                && onConf.touchscreenResolutionX == 800 && onConf.touchscreenResolutionY == 480,
                "screen=" + onConf.touchscreenAvailable + " res=" + onConf.touchscreenResolutionX
                + "x" + onConf.touchscreenResolutionY);
        dsi.touchCalls = 0;
        dsi.touchLog = "";
        AaTouch.tap(12, 34);
        expect("tap sends touchscreen down+up at x,y",
                dsi.touchCalls == 2 && dsi.source == 1 && dsi.action == 1 && dsi.pointer == 0
                && dsi.x == 12 && dsi.y == 34
                && dsi.touchLog.equals("0:12,34@main 1:12,34@main "),
                "calls=" + dsi.touchCalls + " action=" + dsi.action + " xy=" + dsi.x + "," + dsi.y
                + " log=" + dsi.touchLog);

        // ---- the event filter and cursor: installed by TouchCursor.start once on ----
        System.setProperty("clustermap.aatouch.delay", "100");
        Class.forName("de.audi.atip.hmi.event.TouchCursor").getMethod("start").invoke(null);
        long until = System.currentTimeMillis() + 4000L;
        while (!queue.filterInstalled() && System.currentTimeMillis() < until) {
            Thread.sleep(50);
        }
        expect("filter installed after enable", queue.filterInstalled(), "no filter");

        // Any window event on the AA screen warms up the keypanel mode (before the first touch).
        dsi.touchCalls = 0;
        dsi.touchLog = "";
        win.events = "";
        queue.postEvent(new ATIPEvent(win, 9999));
        queue.settle();
        expect("keypanel switched to map panning on the HMI thread",
                kbd.mode == 6 && kbd.calls == 1 && "HMI".equals(kbd.thread),
                "mode=" + kbd.mode + " calls=" + kbd.calls + " thread=" + kbd.thread);
        expect("non-touch event passes through", win.events.equals("de.audi.atip.hmi.event.ATIPEvent#9999 "), win.events);

        // A swipe: press, move, release, tap gesture: moves the cursor and sends no click.
        win.events = "";
        queue.postEvent(new de.audi.atip.hmi.event.TouchEvent(win, 10904, 0, 0, 0));
        queue.settle();
        queue.postEvent(new de.audi.atip.hmi.event.TouchEvent(win, 10912, 0, 39, 254));
        queue.settle();
        queue.postEvent(new de.audi.atip.hmi.event.TouchEvent(win, 10905, 0, 0, 0));
        queue.settle();
        queue.postEvent(new de.audi.atip.hmi.event.TouchEvent(win, 10906, 0, 0, 0));
        queue.settle();
        expect("swipe moves the cursor without a click", dsi.touchCalls == 0, "calls=" + dsi.touchCalls);
        expect("touchpad events on the AA screen are swallowed", win.events.equals(""), win.events);

        // A tap: click on release at the moved cursor (303,245), once per press,
        // and the lagging TAPPED gesture is ignored.
        queue.postEvent(new de.audi.atip.hmi.event.TouchEvent(win, 10904, 0, 0, 0));
        queue.settle();
        queue.postEvent(new de.audi.atip.hmi.event.TouchEvent(win, 10905, 0, 0, 0));
        queue.settle();
        queue.postEvent(new de.audi.atip.hmi.event.TouchEvent(win, 10906, 0, 0, 0));
        queue.settle();
        expect("tap clicks on release at the moved cursor on the HMI thread",
                dsi.touchCalls == 2 && dsi.touchLog.equals("0:303,245@HMI 1:303,245@HMI "),
                "calls=" + dsi.touchCalls + " log=" + dsi.touchLog);

        // Touchpad keys are swallowed; other keys pass; a joystick right after a press is swallowed.
        win.events = "";
        queue.postEvent(new KeyEvent(win, 10401, 31, 9));
        queue.settle();
        expect("touchpad key swallowed", win.events.equals(""), win.events);
        queue.postEvent(new KeyEvent(win, 10401, 9, 1));
        queue.settle();
        expect("soft key passes through", win.events.equals("key#10401(9/1) "), win.events);
        win.events = "";
        queue.postEvent(new de.audi.atip.hmi.event.TouchEvent(win, 10904, 0, 0, 0));
        queue.postEvent(new JoystickEvent(win, 10404, 0, 1, 1));
        queue.settle();
        expect("joystick after press swallowed", win.events.equals(""), win.events);
        dsi.touchCalls = 0;
        dsi.touchLog = "";
        queue.postEvent(new de.audi.atip.hmi.event.TouchEvent(win, 10905, 0, 0, 0));
        queue.settle();

        // The encoder key marks the mode lost; the next press switches map panning again.
        int callsBefore = kbd.calls;
        queue.postEvent(new KeyEvent(win, 10401, 64, 1));
        queue.settle();
        queue.postEvent(new de.audi.atip.hmi.event.TouchEvent(win, 10904, 0, 0, 0));
        queue.settle();
        expect("encoder key swallows and next press re-applies map panning",
                kbd.mode == 6 && kbd.calls == callsBefore + 1 && "HMI".equals(kbd.thread),
                "calls=" + kbd.calls + " before=" + callsBefore);
        dsi.touchCalls = 0;
        dsi.touchLog = "";
        queue.postEvent(new de.audi.atip.hmi.event.TouchEvent(win, 10905, 0, 0, 0));
        queue.settle();

        // A touch event that the cursor does not take (recognised chars) passes through.
        win.events = "";
        queue.postEvent(new de.audi.atip.hmi.event.TouchEvent(win, 10908, 0, 0, 0));
        queue.settle();
        expect("chars touch event passes through", !win.events.equals(""), win.events);

        // On CarPlay (model 1122 = 1) the touchpad is stock again.
        phone.value = 1;
        win.events = "";
        queue.postEvent(new de.audi.atip.hmi.event.TouchEvent(win, 10904, 0, 0, 0));
        queue.settle();
        expect("CarPlay touch event passes through", win.events.indexOf("touch#10904") >= 0, win.events);

        Class<?> tc = Class.forName("de.audi.atip.hmi.event.TouchCursor");
        Method tapMove = tc.getDeclaredMethod("isTapMove", int.class);
        tapMove.setAccessible(true);
        expect("tap move at limit", ((Boolean) tapMove.invoke(null, 12)).booleanValue(), "false");
        expect("drag not treated as tap", !((Boolean) tapMove.invoke(null, 13)).booleanValue(), "true");
        System.out.println("AATOUCH_TEST_OK");
    }
}
