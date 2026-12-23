package de.audi.atip.hmi.event;

/* Test stand-in for the stock class. */
public class RunnableEvent extends ATIPEvent {
    private final Runnable doRun;

    public RunnableEvent(Runnable r) {
        super((ATIPEventListener) null, 10501);
        this.doRun = r;
    }

    public void dispatch() {
        this.doRun.run();
    }
}
