#!/bin/sh
# Green menu switch for holding the console RADIO key (scripts/menu_switch.sh;
# HeaterKey in ClusterMapWheelZoom.jar reads the line again within a few seconds).
. "`dirname "$0"`/common.sh"
sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar ||
    echo "Note: the steering-wheel zoom jar is not loaded, so the RADIO key stays stock. Install again (ClusterMap > 2) and reboot."
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_HEATER_KEY toggle now "RADIO key: ON (hold RADIO to switch the auxiliary heater on / off)"
exit 0
