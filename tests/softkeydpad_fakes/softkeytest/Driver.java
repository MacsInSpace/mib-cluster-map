package softkeytest;

import de.audi.app.terminalmode.ITerminalLogger;
import de.audi.app.terminalmode.ITerminalModeComponent;
import de.audi.app.terminalmode.ITerminalModeConfiguration;
import de.audi.app.terminalmode.keyevents.ITerminalModeDSIKeyEventsController;
import de.audi.app.terminalmode.keyevents.Key;
import de.audi.app.terminalmode.keyevents.KeyState;
import de.audi.app.terminalmode.keyevents.TMVirtualButtonListener;
import de.audi.atip.hmi.HMIService;
import de.audi.atip.hmi.HMITerminal;
import de.audi.atip.hmi.model.VirtualButtonListener;
import de.audi.atip.hmi.modelaccess.ChoiceModelApp;
import de.audi.atip.hmi.modelaccess.VirtualButtonModelApp;
import de.audi.atip.log.LogChannel;

public class Driver {
    static final class Logger implements ITerminalLogger {
        final LogChannel l = new LogChannel() {
        };
        public LogChannel hmi() {
            return l;
        }
    }
    static final class Conf implements ITerminalModeConfiguration {
        public boolean isKnobDirectionInverted() { return false; }
        public boolean hasTwoVirtualButtonModels() { return false; }
    }
    static final class Hmi implements HMIService {
        public HMITerminal getHMITerminal(int id) { return null; }
        public ChoiceModelApp getChoiceModel(int id) { return null; }
        public VirtualButtonModelApp getVirtualButtonModel(int id) { return null; }
    }
    static final class Keys implements ITerminalModeDSIKeyEventsController {
        String log = "";
        public void updateKey(Key k, KeyState s) {
            String n = k == Key.DDS_SELECT ? "DDS_SELECT" : k == Key.BACK ? "BACK"
                : k == Key.JS_NORTH ? "N" : k == Key.JS_SOUTH ? "S"
                : k == Key.JS_WEST ? "W" : k == Key.JS_EAST ? "E"
                : k == Key.SOFTKEY_WEST ? "SW" : k == Key.SOFTKEY_EAST ? "SE"
                : "?";
            log += n + (s == KeyState.PRESSED ? "+ " : "- ");
        }
        public void updateRotary(int n) { log += "rot" + n + " "; }
    }
    static void press(TMVirtualButtonListener l, int code) {
        l.keyPressed(240001, code, 0);
        l.keyReleased(240001, code, 0);
    }
    public static void main(String[] a) throws Exception {
        TMVirtualButtonListener l = new TMVirtualButtonListener(new Logger(), new Conf(), new Hmi());
        Keys k = new Keys();
        l.setDSIKeyEventController(k);
        press(l, 9); press(l, 11); press(l, 10); press(l, 12); press(l, 17); press(l, 15);
        String off = "SW+ SW- SE+ SE- DDS_SELECT+ DDS_SELECT- BACK+ BACK- ";
        System.out.println("off: " + k.log);
        if (!k.log.equals(off)) { System.out.println("SOFTKEY_DPAD_TEST_FAIL"); System.exit(1); }
        java.io.File f = new java.io.File(System.getProperty("clustermap.softkeydpad.conf"));
        java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(f), "ISO-8859-1");
        w.write("CLUSTERMAP_SOFTKEY_DPAD=1\n");
        w.close();
        Thread.sleep(2100);
        k.log = "";
        press(l, 9); press(l, 11); press(l, 10); press(l, 12);
        String on = "W+ W- N+ N- E+ E- N+ N- W+ W- S+ S- E+ E- S+ S- ";
        System.out.println("on: " + k.log);
        if (!k.log.equals(on)) { System.out.println("SOFTKEY_DPAD_TEST_FAIL"); System.exit(1); }
        System.out.println("SOFTKEY_DPAD_TEST_OK");
    }
}
