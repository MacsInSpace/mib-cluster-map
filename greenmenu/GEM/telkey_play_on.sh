#!/bin/sh
# Green menu switch for the console TEL key (scripts/menu_switch.sh;
# ClusterMapWheelZoom.jar reads the line again within a few seconds).
. "`dirname "$0"`/common.sh"
sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar ||
    echo "Note: the steering-wheel zoom jar is not loaded, so the TEL key stays stock. Install again (ClusterMap > 2) and reboot."
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_TEL_KEY_PLAY 1 now "TEL starts CarPlay's music: ON (needs CarPlay calls ON)"
exit 0
