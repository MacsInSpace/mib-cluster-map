#!/bin/sh
# Green menu switch for the speed badge over the cockpit map (player/badge.h,
# fed by SpeedBadge in ClusterMapSpeed.jar): the player and the jar read it
# again within a few seconds. The badge is drawn with OpenGL, so the unit's
# hardware decoder must decode into memory, not straight to the cockpit
# (GAL_PLAYER_NVSS_DIRECT=0); only when this entry has to change that does it
# count from the next phone connection, and it leaves a mark so OFF puts it
# back. ClusterMapSpeed 1 runs it for type 1 (the text
# alone); speed_badge_circle.sh (2) runs it with 2 (a white circle).
. "`dirname "$0"`/common.sh"
STYLE=${1:-1}
case "$STYLE" in
    2) NAME="type 2, white circle" ;;
    *) STYLE=1; NAME="type 1, text" ;;
esac
MARK="$PKG/GEM/speed_badge_direct.mark"
sh "$PKG/lsd_jar.sh" loaded ClusterMapSpeed.jar ||
    echo "Note: the speed badge's jar (ClusterMapSpeed.jar) is not loaded yet, so there is no speed to show. Install (ClusterMap > 2) and reboot."
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
DIRECT=`sed -n "s/^[ 	]*GAL_PLAYER_NVSS_DIRECT[ 	]*=[ 	]*\([0-9]*\).*/\1/p" "$CONF" 2>/dev/null | sed -n '1p'`
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_SPEED_BADGE 1 now "Speed badge: ON"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_SPEED_BADGE_STYLE "$STYLE" now "Speed badge: $NAME"
if [ "$DIRECT" != 0 ]; then
    sh "$PKG/scripts/menu_switch.sh" GAL_PLAYER_NVSS_DIRECT 0 phone "Hardware decoder: decodes into memory, so the badge can be drawn (only matters with the hardware decoder)"
    if [ $? -eq 0 ]; then
        : > "$MARK"
    fi
fi
exit 0
