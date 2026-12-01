#!/bin/sh
# Green menu switch for holding the console CAR key (scripts/menu_switch.sh;
# CarKey in ClusterMapWheelZoom.jar reads the line again within a few seconds).
. "`dirname "$0"`/common.sh"
sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar ||
    echo "Note: the steering-wheel zoom jar is not loaded, so the CAR key stays stock. Install again (ClusterMap > 2) and reboot."
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_CAR_KEY_POPUP 1 now "CAR key banner: ON (Raising car / Lowering car on screen)"
exit 0
