#!/bin/sh
# Green menu switch for the test log (scripts/menu_switch.sh): the Android
# Auto input log (AaInputLog, in ClusterMapAaTouch.jar), which reads its
# line again within 10 s.
. "`dirname "$0"`/common.sh"
sh "$PKG/lsd_jar.sh" loaded ClusterMapAaTouch.jar ||
    echo "Note: ClusterMapAaTouch.jar is not loaded yet, so nothing is logged. Install (ClusterMap > 2) and reboot."
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_AA_INPUT_LOG 1 now "Android Auto input test log: ON (/tmp/clustermap-aainput.log)"
exit 0
