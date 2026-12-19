package de.vw.mib.genericevents.hsm;

import de.vw.mib.genericevents.EventGeneric;

/* Stub. */
public interface HsmState {
    HsmState handle(EventGeneric event) throws Exception;
    String getName();
    HsmState getParent();
}
