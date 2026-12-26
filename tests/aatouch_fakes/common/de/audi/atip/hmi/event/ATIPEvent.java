package de.audi.atip.hmi.event;

/* Test stand-in: an event id and the receiver the HMI would deliver it to. */
public class ATIPEvent {
    public int id;
    public Object receiver = "receiver";

    public int getID() {
        return id;
    }

    public Object getReceiver() {
        return receiver;
    }
}
