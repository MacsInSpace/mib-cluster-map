package de.esolutions.fw.util.commons.job;

/* Compile-time stand-in for the stock interface (lsd.jxe); not packaged. */
public interface IJobFilter {
    IJobFilter getNext();

    void setNext(IJobFilter next);

    void enqueue(Job job, int prio);

    void dump(java.io.PrintStream out);
}
