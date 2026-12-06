#!/bin/sh
# Green menu: the next icon before the media tab's "Artist - Title"
# (CLUSTERMAP_MEDIA_TEXT_ICON; scripts/menu_switch.sh), in turn: 118 media
# (the default), 91 audio player, 106 music file, 0 none. Signs of the
# cockpit's own font (CombiSign); the stock media screens use none, so this
# finds the one the cockpit draws.
. "`dirname "$0"`/common.sh"
sh "$PKG/lsd_jar.sh" loaded ClusterMapWheelZoom.jar ||
    echo "Note: the steering-wheel zoom jar is not loaded, so the cockpit tabs stay stock. Install again (ClusterMap > 2) and reboot."
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
I=`sed -n "s/^[ 	]*CLUSTERMAP_MEDIA_TEXT_ICON[ 	]*=[ 	]*\([0-9][0-9]*\).*/\1/p" "$CONF" 2>/dev/null | sed -n '1p'`
case "$I" in
    91) N=106; WHAT="music file (106)" ;;
    106) N=0; WHAT="none (0)" ;;
    0) N=118; WHAT="media (118)" ;;
    *) N=91; WHAT="audio player (91)" ;;
esac
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_MEDIA_TEXT_ICON "$N" now "Media tab icon: $WHAT (with Artist - Title in the tab)"
exit 0
