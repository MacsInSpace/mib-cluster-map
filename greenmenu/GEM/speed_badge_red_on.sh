#!/bin/sh
# Green menu: the speed badge's number turns red when the speed is more than
# CLUSTERMAP_SPEED_BADGE_OVER (10 unless set) over the limit (the default).
# The player reads it at the next phone connection.
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_SPEED_BADGE_RED 1 phone "Speed badge: red over the limit + 10 ON"
exit 0
