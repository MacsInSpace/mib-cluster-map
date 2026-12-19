package de.audi.atip.hmi.event;

/**
 * Replacement of the firmware's de.audi.atip.hmi.event.ATIPEvent (AU57x
 * K3341), the base class of every HMI event.
 *
 * HMIEventDispatcher runs dispatch() on the HMI thread for every event.
 * Before passing an event on, this version hands it to TouchCursor, which
 * handles touchpad and key events on the Android Auto screen and swallows the
 * ones it uses. Everything else is as stock. A failure in TouchCursor must
 * never stop event dispatch, so it is caught here as well.
 */
public class ATIPEvent {
    public static final int ATIP_FIRST_ID = 10001;

    private ATIPEventListener receiver;
    private ATIPEventListener[] receivers;
    private int id;
    private long posted;
    private boolean consumed;

    protected ATIPEvent(ATIPEventListener receiver, int id) {
        this.receiver = receiver;
        this.id = id;
    }

    protected ATIPEvent(ATIPEventListener[] receivers, int id) {
        this.receivers = receivers;
        this.id = id;
    }

    public void dispatch() {
        boolean swallow = false;
        try {
            swallow = TouchCursor.intercept(this);
        } catch (Throwable ignored) {
            // never break event dispatch
        }
        if (swallow) {
            return;
        }
        if (this.receiver != null) {
            this.receiver.processEvent(this);
        } else if (this.receivers != null) {
            int count = this.receivers.length;
            for (int i = 0; i < count; i++) {
                if (this.receivers[i] != null) {
                    this.receivers[i].processEvent(this);
                }
            }
        }
    }

    public ATIPEventListener getReceiver() {
        return this.receiver;
    }

    public int getID() {
        return this.id;
    }

    public long getPosted() {
        return this.posted;
    }

    public void setPostedNow(long posted) {
        this.posted = posted;
    }

    public void consume() {
        this.consumed = true;
    }

    public boolean isConsumed() {
        return this.consumed;
    }

    public void setConsumed(boolean consumed) {
        this.consumed = consumed;
    }
}
