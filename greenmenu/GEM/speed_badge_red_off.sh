#!/bin/sh
# Green menu: the speed badge's number never turns red. The player reads it
# again within a few seconds.
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_SPEED_BADGE_RED 0 now "Speed badge: red over the limit OFF"
exit 0
