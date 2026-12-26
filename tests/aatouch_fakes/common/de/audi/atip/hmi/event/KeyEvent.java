package de.audi.atip.hmi.event;

/* Test stand-in: a key (the knob, the pad's encoder, its joystick) with the
   getters AaTouch asks for by name. */
public class KeyEvent extends ATIPEvent {
    public int code, source, direction, clicks = 1;

    public KeyEvent(int id, int code, int source, int direction) {
        this.id = id;
        this.code = code;
        this.source = source;
        this.direction = direction;
    }

    public int getKeyCode() {
        return code;
    }

    public int getKeySource() {
        return source;
    }

    public int getDirection() {
        return direction;
    }

    public int getClickCount() {
        return clicks;
    }

    public int getTerminalID() {
        return 0;
    }

    public static boolean isHardKey(KeyEvent e) {
        return false;
    }
}
