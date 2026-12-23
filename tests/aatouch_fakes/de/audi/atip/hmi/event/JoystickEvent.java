package de.audi.atip.hmi.event;

/* Test stand-in for the stock class. */
public class JoystickEvent extends KeyEvent {
    private final int direction;

    public JoystickEvent(ATIPEventListener receiver, int id, int keyCode, int keySource, int direction) {
        super(receiver, id, keyCode, keySource);
        this.direction = direction;
    }

    public int getDirection() {
        return this.direction;
    }
}
