package de.audi.atip.hmi.model;

/* Test stand-in for the stock interface. */
public interface ButtonListener {
    void keyPressed(int model, int code, int arg);

    void keyReleased(int model, int code, int arg);

    void keyTyped(int model, int code, int arg);
}
