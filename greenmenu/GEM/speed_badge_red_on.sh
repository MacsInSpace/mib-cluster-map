#!/bin/sh
# Green menu: the speed badge's number turns red when the speed is more than
# CLUSTERMAP_SPEED_BADGE_OVER (10 unless set) over the limit (the default).
# The player reads it again within a few seconds.
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_SPEED_BADGE_RED 1 now "Speed badge: red over the limit + 10 ON"
exit 0
