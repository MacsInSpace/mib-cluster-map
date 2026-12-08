#!/bin/sh
# Green menu switch for the CarPlay call features (scripts/menu_switch.sh;
# CallLog and MediaText in ClusterMapWheelZoom.jar read the line again).
. "`dirname "$0"`/common.sh"
sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar ||
    echo "Note: the steering-wheel zoom jar is not loaded, so calls stay stock. Install again (ClusterMap > 2) and reboot."
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_CALL_LOG 1 now "CarPlay calls: ON (wheel keys answer / refuse / hang up during a call)"
exit 0
