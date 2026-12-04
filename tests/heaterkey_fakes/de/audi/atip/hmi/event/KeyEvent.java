package de.audi.atip.hmi.event;

/* Test stand-in for the stock class: codes below 100 are hard keys here. */
public class KeyEvent extends ATIPEvent {
    private final int code;

    public KeyEvent(int type, int code) {
        super(type);
        this.code = code;
    }

    public int getKeyCode() {
        return this.code;
    }

    public int getKeySource() {
        return 1;
    }

    public int getTerminalID() {
        return 0;
    }

    public static boolean isHardKey(KeyEvent e) {
        return e.code < 100;
    }

    public String toString() {
        return (getID() == 10401 ? "press " : getID() == 10402 ? "release " : "event ") + this.code;
    }
}
