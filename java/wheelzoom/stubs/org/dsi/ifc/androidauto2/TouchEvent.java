package org.dsi.ifc.androidauto2;

/** Compile-only stub for the stock class in the unit's DSI jar. */
public class TouchEvent {
    public int x;
    public int y;
    public int pointerID;

    public TouchEvent() {
    }

    public TouchEvent(int x, int y, int pointerId) {
        this.x = x;
        this.y = y;
        this.pointerID = pointerId;
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public int getPointerID() {
        return pointerID;
    }
}
