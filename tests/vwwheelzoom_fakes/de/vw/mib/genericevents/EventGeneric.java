package de.vw.mib.genericevents;

/* Fake: an event with an id and one int parameter. */
public final class EventGeneric {
    private final int id, value;
    public EventGeneric(int id, int value) { this.id = id; this.value = value; }
    public int getReceiverEventId() { return id; }
    public int getInt(int index) throws Exception { return value; }
}
