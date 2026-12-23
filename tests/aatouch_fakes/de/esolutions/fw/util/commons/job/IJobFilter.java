package de.esolutions.fw.util.commons.job;

/* Test stand-in for the stock interface. */
public interface IJobFilter {
    IJobFilter getNext();

    void setNext(IJobFilter next);

    void enqueue(Job job, int prio);

    void dump(java.io.PrintStream out);
}
