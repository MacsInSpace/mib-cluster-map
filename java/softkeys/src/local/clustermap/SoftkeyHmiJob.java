package local.clustermap;

/**
 * mib-cluster-map: work an add-on hands to the HMI's own thread (SoftkeyHmi.post).
 * The int says which job; hmiRun must not block.
 */
interface SoftkeyHmiJob {
    void hmiRun(int job);
}
