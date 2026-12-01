package de.esolutions.fw.util.commons.job;

/* Test stand-in for the stock interface. */
public interface IJobFilter {
    IJobFilter getNext();

    void setNext(IJobFilter n);

    void enqueue(Job j, int p);

    void dump(java.io.PrintStream o);
}
