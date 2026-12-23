package de.audi.atip.hmi.event;

/* Compile-time stand-in for the stock class (lsd.jxe); not packaged. */
public class ATIPEvent {
    protected ATIPEvent(ATIPEventListener receiver, int id) {
    }

    protected ATIPEvent(ATIPEventListener[] receivers, int id) {
    }

    public ATIPEventListener getReceiver() {
        return null;
    }

    public int getID() {
        return 0;
    }
}
