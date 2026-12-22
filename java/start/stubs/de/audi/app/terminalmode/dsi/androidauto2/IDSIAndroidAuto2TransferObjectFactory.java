package de.audi.app.terminalmode.dsi.androidauto2;

import org.dsi.ifc.androidauto2.BluetoothServiceAnnouncement;
import org.dsi.ifc.androidauto2.ServiceConfiguration;

/* Compile-only stand-in for the stock interface. */
public interface IDSIAndroidAuto2TransferObjectFactory {
    ServiceConfiguration createServiceConfiguration();
    BluetoothServiceAnnouncement createBluetoothServiceAnnouncement();
}
