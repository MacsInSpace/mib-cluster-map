#!/bin/sh
# Green menu switch for the wheel keys (scripts/menu_switch.sh; WheelKeys
# in ClusterMapWheelZoom.jar reads the line again within a few seconds).
. "`dirname "$0"`/common.sh"
sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar ||
    echo "Note: the steering-wheel zoom jar is not loaded, so the wheel keys do nothing yet. Install again (ClusterMap > 2) and reboot."
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_WHEEL_KEYS log now "Wheel keys: log only (presses logged, buttons as stock)"
exit 0
