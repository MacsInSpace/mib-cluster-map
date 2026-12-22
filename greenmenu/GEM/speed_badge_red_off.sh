#!/bin/sh
# Green menu: the speed badge's number never turns red. The player reads it
# at the next phone connection.
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_SPEED_BADGE_RED 0 phone "Speed badge: red over the limit OFF"
exit 0
