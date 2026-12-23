package de.audi.atip.hmi.event;

import java.util.LinkedList;
import de.esolutions.fw.util.commons.job.IJobFilter;
import de.esolutions.fw.util.commons.job.Job;

/* Test HMI event queue: a filter chain (new filters at the head, like the
 * stock JobQueue.addFilter) and an "HMI" thread that dispatches the jobs
 * that get through. The queue itself is the tail link of the chain. */
public final class TestHmiQueue implements EventDispatcher, EventDispatcherAdmin, IJobFilter, Runnable {
    private final LinkedList jobs = new LinkedList();
    private IJobFilter head = this;

    public TestHmiQueue() {
        Thread t = new Thread(this, "HMI");
        t.setDaemon(true);
        t.start();
    }

    public synchronized void addEventFilter(IJobFilter filter) {
        filter.setNext(this.head);
        this.head = filter;
    }

    public synchronized void removeEventFilter(IJobFilter filter) {
        if (this.head == filter) {
            this.head = filter.getNext();
            filter.setNext(null);
        }
    }

    public synchronized boolean filterInstalled() {
        return this.head != this;
    }

    public synchronized void postEvent(ATIPEvent event) {
        this.head.enqueue(new Job(event), this.jobs.size());
    }

    public synchronized IJobFilter getNext() {
        return null;
    }

    public void setNext(IJobFilter next) {
    }

    public synchronized void enqueue(Job job, int prio) {
        this.jobs.addLast(job);
        notifyAll();
    }

    public void dump(java.io.PrintStream out) {
    }

    public boolean isDispatchThread() {
        return "HMI".equals(Thread.currentThread().getName());
    }

    public void run() {
        while (true) {
            Job job;
            synchronized (this) {
                while (this.jobs.isEmpty()) {
                    try {
                        wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                job = (Job) this.jobs.removeFirst();
            }
            Object p = job.getPayload();
            if (p instanceof ATIPEvent) {
                ((ATIPEvent) p).dispatch();
            }
        }
    }

    /* Waits until every job queued before this call has run on the HMI thread. */
    public void settle() {
        final boolean[] done = new boolean[1];
        Runnable marker = new Runnable() {
            public void run() {
                synchronized (done) {
                    done[0] = true;
                    done.notifyAll();
                }
            }
        };
        postEvent(new RunnableEvent(marker));
        synchronized (done) {
            long until = System.currentTimeMillis() + 5000L;
            while (!done[0]) {
                long left = until - System.currentTimeMillis();
                if (left <= 0) {
                    throw new RuntimeException("HMI thread did not settle");
                }
                try {
                    done.wait(left);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
    }
}
