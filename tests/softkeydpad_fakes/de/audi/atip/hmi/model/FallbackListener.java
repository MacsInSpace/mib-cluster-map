package de.audi.atip.hmi.model;

/* Test stand-in for the stock ButtonModel.DUMMY_LISTENER. */
public class FallbackListener implements VirtualButtonListener {
    public void keyPressed(int model, int code, int arg) { }
    public void keyReleased(int model, int code, int arg) { }
    public void keyTyped(int model, int code, int arg) { }
    public void decrement(int a, int b, int c) { }
    public void increment(int a, int b, int c) { }
    public void touchPadPositionMoved(int a, int b, int c, int d, int e, int f) { }
    public void stickN(int model, int arg) { }
    public void stickNW(int model, int arg) { }
    public void stickW(int model, int arg) { }
    public void stickSW(int model, int arg) { }
    public void stickS(int model, int arg) { }
    public void stickSE(int model, int arg) { }
    public void stickE(int model, int arg) { }
    public void stickNE(int model, int arg) { }
    public void stickIdle(int model, int arg) { }
}
