package de.audi.atip.hmi.model;

/* Test stand-in for the stock interface. */
public interface VirtualButtonListener extends RangeListener {
    void touchPadPositionMoved(int a, int b, int c, int d, int e, int f);

    void stickN(int model, int arg);

    void stickNW(int model, int arg);

    void stickW(int model, int arg);

    void stickSW(int model, int arg);

    void stickS(int model, int arg);

    void stickSE(int model, int arg);

    void stickE(int model, int arg);

    void stickNE(int model, int arg);

    void stickIdle(int model, int arg);
}
