package de.audi.atip.hmi.event;

/* Test only: the HMI's event thread ("HMI"), running posted events in order.
 * check() notes a stock change made by one of our own threads (named
 * ClusterMap...) instead of this one; offThread() lists them. */
public final class TestHmiThread implements EventDispatcher, Runnable {
    public static final TestHmiThread INSTANCE = new TestHmiThread();
    private final java.util.LinkedList<ATIPEvent> queue = new java.util.LinkedList<ATIPEvent>();
    private static final StringBuffer off = new StringBuffer();
    private static int posted;

    private TestHmiThread() {
        Thread t = new Thread(this, "HMI");
        t.setDaemon(true);
        t.start();
    }

    public void postEvent(ATIPEvent e) {
        synchronized (this.queue) {
            posted++;
            this.queue.addLast(e);
            this.queue.notifyAll();
        }
    }

    public boolean isDispatchThread() {
        return "HMI".equals(Thread.currentThread().getName());
    }

    public void run() {
        while (true) {
            ATIPEvent e;
            synchronized (this.queue) {
                while (this.queue.isEmpty()) {
                    try { this.queue.wait(); } catch (InterruptedException x) { return; }
                }
                e = this.queue.removeFirst();
            }
            if (e instanceof RunnableEvent) ((RunnableEvent) e).dispatch();
        }
    }

    public static void check(String what) {
        if (Thread.currentThread().getName().startsWith("ClusterMap")) {
            synchronized (off) { off.append(what).append(" on ").append(Thread.currentThread().getName()).append("; "); }
        }
    }

    public static String offThread() {
        synchronized (off) { return off.length() == 0 ? "none" : off.toString().trim(); }
    }

    public static int posted() {
        synchronized (INSTANCE.queue) { return posted; }
    }
}
