package de.audi.atip.hmi.model;

/* Compile-time stand-in for the stock interface (lsd.jxe); not packaged. */
public interface ButtonListener {
    void keyPressed(int id, int a, int b);

    void keyReleased(int id, int a, int b);

    void keyTyped(int id, int a, int b);
}
