package de.audi.atip.hmi.event;

/* Test stand-in for the stock class. */
public class TouchEvent extends ATIPEvent {
    private final int code;
    private final int x;
    private final int y;

    public TouchEvent(ATIPEventListener receiver, int id, int touchCode, int x, int y) {
        super(receiver, id);
        this.code = touchCode;
        this.x = x;
        this.y = y;
    }

    public int getCode() {
        return this.code;
    }

    public int getX() {
        return this.x;
    }

    public int getY() {
        return this.y;
    }

    public int getFingerID() {
        return 0;
    }

    public String toString() {
        return "touch#" + getID() + "(" + this.x + "," + this.y + ")";
    }
}
