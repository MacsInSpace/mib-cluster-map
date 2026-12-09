#!/bin/sh
# Green menu switch for the cockpit's media screen (scripts/menu_switch.sh;
# MediaText in ClusterMapWheelZoom.jar reads the lines again within a few
# seconds).
. "`dirname "$0"`/common.sh"
sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar ||
    echo "Note: the steering-wheel zoom jar is not loaded, so the media screen stays stock. Install again (ClusterMap > 2) and reboot."
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_MEDIA_TEXT_TAB 0 now "Track title in the orange tab: OFF (Media)"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_MEDIA_TEXT_ROWS 0 now "Plain rows: OFF (Track:/Artist:/Album: as stock)"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_MEDIA_TEXT_HEADER 0 now "Hide the Apple CarPlay line: OFF (as stock)"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_MEDIA_TEXT_RADIO 0 now "Radio tab: OFF (station name as stock)"
exit 0
