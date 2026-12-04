package de.audi.atip.hmi.event;

/* Test stand-in for the stock class. */
public class ATIPEvent {
    private final int id;

    public ATIPEvent(int id) {
        this.id = id;
    }

    public int getID() {
        return this.id;
    }
}
