package softkeytest;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;

import de.audi.app.terminalmode.ITerminalModeConfiguration;
import de.audi.app.terminalmode.keyevents.ITerminalModeDSIKeyEventsController;
import de.audi.app.terminalmode.keyevents.Key;
import de.audi.app.terminalmode.keyevents.KeyState;
import de.audi.atip.base.IFrameworkAccess;
import de.audi.atip.hmi.IHMIServiceApp;
import de.audi.atip.hmi.model.VirtualButtonListener;
import de.audi.atip.hmi.model.VirtualButtonModel;
import de.audi.tghu.navi.app.Navigation;
import local.clustermap.SoftkeyDpad;

public class Driver {
    static final class Config implements ITerminalModeConfiguration {
        final boolean two;
        Config(boolean two) { this.two = two; }
        public boolean hasTwoVirtualButtonModels() { return two; }
    }

    static final class Keys implements ITerminalModeDSIKeyEventsController {
        String log = "";
        public void updateKey(Key k, KeyState s) {
            log += k.toString() + (s == KeyState.PRESSED ? "+ " : "- ");
        }
        public void updateRotary(int n) { log += "rot" + n + " "; }
    }

    static final class Stock implements VirtualButtonListener {
        final String name;
        final Config configuration;
        volatile ITerminalModeDSIKeyEventsController keyEventListener;
        String log = "";
        Stock(String name, Keys keys, Config configuration) {
            this.name = name;
            this.keyEventListener = keys;
            this.configuration = configuration;
        }
        public void keyPressed(int model, int code, int arg) { log += name + ":p" + model + "," + code + " "; }
        public void keyReleased(int model, int code, int arg) { log += name + ":r" + model + "," + code + " "; }
        public void keyTyped(int model, int code, int arg) { log += name + ":t" + model + "," + code + " "; }
        public void decrement(int a, int b, int c) { log += name + ":dec "; }
        public void increment(int a, int b, int c) { log += name + ":inc "; }
        public void touchPadPositionMoved(int a, int b, int c, int d, int e, int f) { }
        public void stickN(int model, int arg) { log += name + ":JN "; }
        public void stickNW(int model, int arg) { log += name + ":JNW "; }
        public void stickW(int model, int arg) { log += name + ":JW "; }
        public void stickSW(int model, int arg) { log += name + ":JSW "; }
        public void stickS(int model, int arg) { log += name + ":JS "; }
        public void stickSE(int model, int arg) { log += name + ":JSE "; }
        public void stickE(int model, int arg) { log += name + ":JE "; }
        public void stickNE(int model, int arg) { log += name + ":JNE "; }
        public void stickIdle(int model, int arg) { log += name + ":JI "; }
    }

    static final VirtualButtonModel MAIN = new VirtualButtonModel();
    static final VirtualButtonModel SECOND = new VirtualButtonModel();
    static Keys keys = new Keys();
    static Config confFalse = new Config(false);

    static void write(String text) throws Exception {
        File f = new File(System.getProperty("clustermap.softkeydpad.conf"));
        Writer w = new OutputStreamWriter(new FileOutputStream(f), "ISO-8859-1");
        w.write(text);
        w.close();
    }

    static void send(VirtualButtonModel m, int model, int code) {
        VirtualButtonListener l = m.listener();
        l.keyPressed(model, code, 0);
        l.keyReleased(model, code, 0);
    }

    static void fail(String s) {
        System.out.println("SOFTKEY_DPAD_TEST_FAIL " + s);
        System.exit(1);
    }

    static void expect(String what, String want, String got) {
        System.out.println(what + ": " + got);
        if (!got.equals(want)) fail(what + ", expected [" + want + "] got [" + got + "]");
    }

    public static void main(String[] args) throws Exception {
        write("# no line: off by default\n");
        Navigation.fw = new IFrameworkAccess() {
            public IHMIServiceApp getHmiServiceApp() {
                return new IHMIServiceApp() {
                    public Object getVirtualButtonModel(int id) {
                        if (id == 240022) return MAIN;
                        if (id == 240001) return SECOND;
                        return null;
                    }
                };
            }
        };
        System.setProperty("clustermap.softkeydpad.delay", "100");
        Stock stock = new Stock("s", keys, confFalse);
        MAIN.setButtonListener(stock);
        SECOND.setButtonListener(stock);
        SoftkeyDpad.start();
        Thread.sleep(500);
        if (MAIN.listener() == stock || SECOND.listener() == stock) fail("listener not wrapped");

        // Off (default): every key goes to the stock listener unchanged.
        keys.log = "";
        stock.log = "";
        int[] all = {9, 11, 10, 12, 17, 15};
        for (int i = 0; i < all.length; i++) send(MAIN, 240022, all[i]);
        expect("off stock", "s:p240022,9 s:r240022,9 s:p240022,11 s:r240022,11 s:p240022,10 s:r240022,10 s:p240022,12 s:r240022,12 s:p240022,17 s:r240022,17 s:p240022,15 s:r240022,15 ", stock.log);
        expect("off keys", "", keys.log);

        // On: each corner sends its two directions; other keys stay stock.
        write("CLUSTERMAP_SOFTKEY_DPAD=1\n");
        Thread.sleep(2200);
        keys.log = "";
        stock.log = "";
        for (int i = 0; i < all.length; i++) send(MAIN, 240022, all[i]);
        expect("on keys", "JS_WEST+ JS_WEST- JS_NORTH+ JS_NORTH- JS_EAST+ JS_EAST- JS_NORTH+ JS_NORTH- JS_WEST+ JS_WEST- JS_SOUTH+ JS_SOUTH- JS_EAST+ JS_EAST- JS_SOUTH+ JS_SOUTH- ", keys.log);
        expect("on stock", "s:p240022,17 s:r240022,17 s:p240022,15 s:r240022,15 ", stock.log);

        // A new stock listener with two virtual button models: wrapped again,
        // and model 240022 is ignored as stock ignores it.
        Stock stock2 = new Stock("s2", keys, new Config(true));
        MAIN.setButtonListener(stock2);
        Thread.sleep(2200);
        if (MAIN.listener() == stock2) fail("new stock listener not wrapped");
        keys.log = "";
        stock.log = "";
        stock2.log = "";
        send(MAIN, 240022, 9);
        send(MAIN, 240022, 17);
        expect("two models 240022 keys", "", keys.log);
        expect("two models 240022 stock", "", stock2.log);
        send(SECOND, 240001, 9);
        expect("two models 240001 keys", "JS_WEST+ JS_WEST- JS_NORTH+ JS_NORTH- ", keys.log);
        send(SECOND, 240001, 17);
        expect("two models 240001 stock", "s:p240001,17 s:r240001,17 ", stock.log);

        // Sticks pass through while on.
        keys.log = "";
        stock.log = "";
        SECOND.listener().stickN(240001, 2);
        expect("stick stock", "s:JN ", stock.log);
        System.out.println("SOFTKEY_DPAD_TEST_OK");
    }
}
