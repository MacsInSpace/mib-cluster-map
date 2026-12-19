package de.audi.atip.hmi.event;

/* Compile-time stand-in for the stock class (lsd.jxe); not packaged. */
public class KeyEvent extends ATIPEvent {
    public KeyEvent() {
        super((ATIPEventListener) null, 10401);
    }

    public KeyEvent(ATIPEventListener listener, int id, long when, int keyCode, int terminalId) {
        super(listener, id);
    }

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
