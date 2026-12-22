#!/bin/sh
# Green menu: speed badge place, "Back to the built-in place" (speed_place.sh reset).
. "`dirname "$0"`/common.sh"
sh "$PKG/GEM/speed_place.sh" reset
exit 0
