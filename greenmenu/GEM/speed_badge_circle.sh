#!/bin/sh
# Green menu: the speed badge ON as type 2, a white circle with the speed in
# black (speed_badge_on.sh does the rest).
. "`dirname "$0"`/common.sh"
sh "$PKG/GEM/speed_badge_on.sh" 2
exit 0
