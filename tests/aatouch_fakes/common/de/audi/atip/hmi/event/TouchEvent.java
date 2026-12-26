package de.audi.atip.hmi.event;

/* Test stand-in: a touchpad event (pressed, released, tapped, a finger move
   or position), with the getters AaTouch asks for by name. */
public class TouchEvent extends ATIPEvent {
    public int x, y, fingers = 1;

    public TouchEvent(int id, int x, int y) {
        this.id = id;
        this.x = x;
        this.y = y;
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public int getFingerCount() {
        return fingers;
    }
}
