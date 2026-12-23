package de.audi.atip.hmi.event;

/* Test stand-in for the stock class. */
public class ATIPEvent {
    private final ATIPEventListener receiver;
    private final int id;

    public ATIPEvent(ATIPEventListener receiver, int id) {
        this.receiver = receiver;
        this.id = id;
    }

    public ATIPEvent(ATIPEventListener[] receivers, int id) {
        this.receiver = receivers == null || receivers.length == 0 ? null : receivers[0];
        this.id = id;
    }

    public ATIPEventListener getReceiver() {
        return this.receiver;
    }

    public int getID() {
        return this.id;
    }

    public void dispatch() {
        if (this.receiver != null) {
            this.receiver.processEvent(this);
        }
    }

    public String toString() {
        return getClass().getName() + "#" + this.id;
    }
}
