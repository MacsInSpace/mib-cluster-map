package local.clustermap;

/**
 * mib-cluster-map: work an add-on hands to the HMI's own thread (AaHmi.post).
 * The int says which job; hmiRun must not block.
 */
interface AaHmiJob {
    void hmiRun(int job);
}
