#!/bin/sh
# Green menu switch for the cockpit's media and radio tabs (scripts/menu_switch.sh;
# MediaText in ClusterMapWheelZoom.jar reads the lines again within a few
# seconds).
. "`dirname "$0"`/common.sh"
sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar ||
    echo "Note: the steering-wheel zoom jar is not loaded, so the cockpit tabs stay stock. Install again (ClusterMap > 2) and reboot."
# FORMAT counts only while the tab is on, so this entry switches the tab on
# too: one press shows it, whatever the tab line held before (an owner on a
# pre-release build kept TAB=full, read as off, and > 10 alone did nothing).
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_MEDIA_TEXT_TAB 1 now "Track title in the orange tab: ON"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_MEDIA_TEXT_FORMAT artist_title now "Orange tab: Artist - Title"
exit 0
