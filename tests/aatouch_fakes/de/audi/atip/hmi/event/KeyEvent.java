package de.audi.atip.hmi.event;

/* Test stand-in for the stock class. */
public class KeyEvent extends ATIPEvent {
    private final int keyCode;
    private final int keySource;

    public KeyEvent(ATIPEventListener receiver, int id, int keyCode, int keySource) {
        super(receiver, id);
        this.keyCode = keyCode;
        this.keySource = keySource;
    }

    public int getKeyCode() {
        return this.keyCode;
    }

    public int getKeySource() {
        return this.keySource;
    }

    public int getTerminalID() {
        return 0;
    }

    public static boolean isHardKey(KeyEvent e) {
        return true;
    }

    public String toString() {
        return "key#" + getID() + "(" + this.keyCode + "/" + this.keySource + ")";
    }
}
