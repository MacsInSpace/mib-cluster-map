package de.audi.atip.hmi.event;

/* Compile-time stand-in for the stock class (lsd.jxe); not packaged. */
public class KeyEvent extends ATIPEvent {
    public int getKeyCode() {
        return 0;
    }

    public int getKeySource() {
        return 0;
    }

    public int getTerminalID() {
        return 0;
    }

    public static boolean isHardKey(KeyEvent e) {
        return false;
    }
}
