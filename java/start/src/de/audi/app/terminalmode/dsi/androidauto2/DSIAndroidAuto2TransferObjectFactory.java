package de.audi.app.terminalmode.dsi.androidauto2;

import org.dsi.ifc.androidauto2.BluetoothServiceAnnouncement;
import org.dsi.ifc.androidauto2.ServiceConfiguration;

/**
 * mib-cluster-map: replaces the stock class of this name, which makes two
 * empty objects for Android Auto, to start the package's own Java features
 * (ClusterMapStart.jar). The stock HMI's Android Auto app creates it once per
 * start (TerminalModeApplication's injector). Both methods are as stock.
 *
 * Its constructor starts each feature in FEATURES whose jar the installer
 * added, by name (a class with a static start()), so a missing one is
 * skipped. Each does nothing until its own setting is on. Nothing here may
 * stop Android Auto from starting.
 */
public class DSIAndroidAuto2TransferObjectFactory implements IDSIAndroidAuto2TransferObjectFactory {
    private static final String[] FEATURES = {
    };
    private static boolean started;

    public DSIAndroidAuto2TransferObjectFactory() {
        start();
    }

    private static synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        for (int i = 0; i < FEATURES.length; i++) {
            try {
                Class.forName(FEATURES[i]).getMethod("start", new Class[0]).invoke(null, new Object[0]);
            } catch (Throwable t) {
                // not installed, or failed: Android Auto goes on as stock
            }
        }
    }

    public ServiceConfiguration createServiceConfiguration() {
        return new ServiceConfiguration();
    }

    public BluetoothServiceAnnouncement createBluetoothServiceAnnouncement() {
        return new BluetoothServiceAnnouncement();
    }
}
