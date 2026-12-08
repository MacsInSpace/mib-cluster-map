package de.esolutions.fw.util.commons.job;

/* Test stand-in for the stock class. */
public class Job {
    private final Object payload;

    public Job(Object payload) {
        this.payload = payload;
    }

    public final Object getPayload() {
        return this.payload;
    }
}
