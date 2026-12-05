#!/bin/sh
# Green menu: the cockpit tab's scrolling window 4 characters narrower
# (CLUSTERMAP_MEDIA_TEXT_WIDTH, 8 to 80, default 24; scripts/menu_switch.sh).
# The cockpit's font is proportional, so this is tuned by eye in the car: wider
# until the cockpit adds "..." at the window's end, then one step back.
. "`dirname "$0"`/common.sh"
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
W=`sed -n "s/^[ 	]*CLUSTERMAP_MEDIA_TEXT_WIDTH[ 	]*=[ 	]*\([0-9][0-9]*\).*/\1/p" "$CONF" 2>/dev/null | sed -n '1p'`
[ -n "$W" ] || W=24
W=`expr $W - 4` || :
[ "$W" -lt 8 ] 2>/dev/null && W=8
[ "$W" -gt 80 ] 2>/dev/null && W=80
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_MEDIA_TEXT_WIDTH "$W" now "Tab text window: $W characters"
exit 0
