package local.clustermap;

/**
 * mib-cluster-map: work an add-on hands to the HMI's own thread (Hmi.post).
 * The int says which job; hmiRun must not block.
 */
interface HmiJob {
    void hmiRun(int job);
}
