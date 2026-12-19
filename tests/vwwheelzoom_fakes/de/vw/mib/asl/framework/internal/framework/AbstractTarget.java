package de.vw.mib.asl.framework.internal.framework;

import de.vw.mib.genericevents.hsm.Hsm;

/* Fake: getHsm() lives in a superclass of the target, as on the unit. */
public abstract class AbstractTarget {
    private final Hsm hsm = new Hsm();
    public Hsm getHsm() { return hsm; }
}
