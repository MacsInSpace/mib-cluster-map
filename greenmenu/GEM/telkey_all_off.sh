#!/bin/sh
# Green menu switch for the console TEL key and its light together
# (scripts/menu_switch.sh, once per setting; TelKey in
# ClusterMapWheelZoom.jar reads the lines again within a few seconds).
. "`dirname "$0"`/common.sh"
sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar ||
    echo "Note: the steering-wheel zoom jar is not loaded, so the TEL key stays stock. Install again (ClusterMap > 2) and reboot."
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_TEL_KEY 0 now "TEL key: OFF (TEL as stock)"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_TEL_KEY_LED 0 now "TEL light: OFF (key lights as stock)"
exit 0
