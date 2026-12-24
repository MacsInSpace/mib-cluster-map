package de.vw.mib.asl.framework.internal.framework;

public class ServiceManager {
    public static Diag configManagerDiag = new DiagImpl();
    public interface Diag { boolean isFeatureFlagSet(int flag); }
    static class DiagImpl implements Diag {
        public boolean isFeatureFlagSet(int flag) { return flag == 71; }
    }
}
