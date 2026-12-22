package de.audi.app.terminalmode.dsi.androidauto2;

import org.dsi.ifc.androidauto2.BluetoothServiceAnnouncement;
import org.dsi.ifc.androidauto2.ServiceConfiguration;

/**
 * mib-cluster-map: replaces the stock class of this name, which makes two
 * empty objects for Android Auto, to start the package's own Java features
 * (ClusterMapStart.jar). The stock HMI's Android Auto app creates it once per
 * start (TerminalModeApplication's injector). Both methods are as stock.
 *
 * Its constructor starts each feature whose jar the installer added, by
 * name, so a missing one is skipped: local.clustermap.SpeedBadge and
 * SpeedPlace (ClusterMapSpeed.jar, the speed over the cockpit map). Each
 * does nothing until its own setting is on. Nothing here may stop Android
 * Auto from starting.
 */
public class DSIAndroidAuto2TransferObjectFactory implements IDSIAndroidAuto2TransferObjectFactory {
    private static final String[] FEATURES = {
        "local.clustermap.SpeedBadge", "local.clustermap.SpeedPlace",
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
