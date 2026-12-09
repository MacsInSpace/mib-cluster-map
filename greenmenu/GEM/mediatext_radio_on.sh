#!/bin/sh
# Green menu switch for the cockpit's media and radio tabs (scripts/menu_switch.sh;
# MediaText in ClusterMapWheelZoom.jar reads the lines again within a few
# seconds).
. "`dirname "$0"`/common.sh"
sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar ||
    echo "Note: the steering-wheel zoom jar is not loaded, so the cockpit tabs stay stock. Install again (ClusterMap > 2) and reboot."
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_MEDIA_TEXT_RADIO 1 now "Radio tab: Station: Artist - Title (FM RadioText+, DAB DL+): ON"
exit 0
