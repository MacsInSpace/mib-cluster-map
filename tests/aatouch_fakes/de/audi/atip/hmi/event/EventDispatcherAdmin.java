package de.audi.atip.hmi.event;

import de.esolutions.fw.util.commons.job.IJobFilter;

/* Test stand-in for the stock interface. */
public interface EventDispatcherAdmin {
    void addEventFilter(IJobFilter filter);

    void removeEventFilter(IJobFilter filter);
}
