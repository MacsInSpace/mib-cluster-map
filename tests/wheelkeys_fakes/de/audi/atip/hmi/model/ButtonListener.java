package de.audi.atip.hmi.model;

public interface ButtonListener {
    void keyPressed(int id, int a, int b);

    void keyReleased(int id, int a, int b);

    void keyTyped(int id, int a, int b);
}
