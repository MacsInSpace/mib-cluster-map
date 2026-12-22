#!/bin/sh
# Green menu switch for the speed badge over the cockpit map (player/badge.h,
# fed by SpeedBadge in ClusterMapWheelZoom.jar): the player reads it at the
# next phone connection, the jar within 10 s. The badge is drawn with OpenGL,
# so the unit's hardware decoder must decode into memory, not straight to the
# cockpit (GAL_PLAYER_NVSS_DIRECT=0). When this entry is what changed that,
# it leaves a mark so OFF puts it back. ClusterMapSpeed 1 runs it for type 1 (the text
# alone); speed_badge_circle.sh (2) runs it with 2 (a white circle).
. "`dirname "$0"`/common.sh"
STYLE=${1:-1}
case "$STYLE" in
    2) NAME="type 2, white circle" ;;
    *) STYLE=1; NAME="type 1, text" ;;
esac
MARK="$PKG/GEM/speed_badge_direct.mark"
sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar ||
    echo "Note: the interface jar (ClusterMapWheelZoom.jar) is not loaded, so there is no speed to show. Install again (ClusterMap > 2) and reboot."
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_SPEED_BADGE 1 phone "Speed badge: ON"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_SPEED_BADGE_STYLE "$STYLE" phone "Speed badge: $NAME"
sh "$PKG/scripts/menu_switch.sh" GAL_PLAYER_NVSS_DIRECT 0 phone "Hardware decoder: decodes into memory, so the badge can be drawn (only matters with the hardware decoder)"
[ $? -eq 0 ] && : > "$MARK"
exit 0
