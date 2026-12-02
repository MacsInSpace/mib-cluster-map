package org.osgi.framework;
public interface BundleContext {
    ServiceReference getServiceReference(String name);
    Object getService(ServiceReference r);
}
