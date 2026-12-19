package de.vw.mib.genericevents.hsm;

public abstract class AbstractHsmState implements HsmState {
    protected Hsm myHsm;
    protected HsmState myParent;
    private final String name;
    public AbstractHsmState(Hsm hsm, String name, HsmState parent) {
        if (hsm == null) throw new IllegalArgumentException("no Hsm");
        myHsm = hsm; this.name = name; myParent = parent;
    }
    public final String getName() { return name; }
    public final HsmState getParent() { return myParent; }
}
