#!/bin/sh
# Green menu: the speed badge's settings, the speed it shows now and its
# log's last lines.
. "`dirname "$0"`/common.sh"
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
setting()
{
    v=`sed -n "s/^$1=\([^ 	]*\).*/\1/p" "$CONF" 2>/dev/null | sed -n '1p'`
    echo "${v:-0}"
}
if sh "$PKG/lsd_jar.sh" loaded ClusterMapSpeed.jar && sh "$PKG/lsd_jar.sh" loaded ClusterMapStart.jar; then
    echo "Speed jars: loaded (ClusterMapStart.jar, ClusterMapSpeed.jar)"
else
    echo "Speed jars: not loaded; turn the badge ON, install again (ClusterMap > 2) and reboot (A6/A7 C7.5 K3663, A6 P3634 so far)."
fi
if [ "`setting CLUSTERMAP_SPEED_BADGE`" = 1 ]; then
    direct=`setting GAL_PLAYER_NVSS_DIRECT`
    [ "$direct" = 0 ] || direct=1
    style=`setting CLUSTERMAP_SPEED_BADGE_STYLE`
    [ "$style" = 2 ] && style="2 (white circle)" || style="1 (text)"
    echo "CLUSTERMAP_SPEED_BADGE: ON, type $style (GAL_PLAYER_NVSS_DIRECT=$direct; 1 = no badge with the hardware decoder)"
    red=`sed -n 's/^CLUSTERMAP_SPEED_BADGE_RED=\([01]\).*/\1/p' "$CONF" 2>/dev/null | sed -n '1p'`
    over=`sed -n 's/^CLUSTERMAP_SPEED_BADGE_OVER=\([0-9]*\).*/\1/p' "$CONF" 2>/dev/null | sed -n '1p'`
    if [ "$red" = 0 ]; then
        echo "Red over the limit: OFF"
    else
        echo "Red over the limit: ON, more than ${over:-10} over"
    fi
    l=`grep ' limit: ' /tmp/clustermap-speedbadge.log 2>/dev/null | tail -1`
    if [ -n "$l" ]; then echo "Last limit line: $l"; fi
    if [ -r /tmp/clustermap-speed.state ]; then
        echo "Speed badge now (speed, unit 1 km/h 2 mph, limit, night 1): `cat /tmp/clustermap-speed.state`"
    else
        echo "Speed badge: no speed yet (it starts with the centre screen; car speed and limit within a few seconds)."
    fi
else
    echo "CLUSTERMAP_SPEED_BADGE: OFF"
fi
f=/tmp/clustermap-speedbadge.log
if [ -r "$f" ]; then
    echo "Last lines of $f:"
    tail -5 "$f" | sed 's/^/  /'
else
    echo "No $f yet (it starts with the centre screen, once ON)."
fi
exit 0
