#!/bin/sh
# Green menu switch for the CarPlay call features (scripts/menu_switch.sh;
# ClusterMapWheelZoom.jar reads the line again within a few seconds).
. "`dirname "$0"`/common.sh"
sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar ||
    echo "Note: the steering-wheel zoom jar is not loaded, so calls stay stock. Install again (ClusterMap > 2) and reboot."
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_AUDIO_FIX 0 now "Music back on the speakers after a call: OFF"
exit 0
