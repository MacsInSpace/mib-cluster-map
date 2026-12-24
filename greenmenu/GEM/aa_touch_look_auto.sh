#!/bin/sh
# Green menu: the Android Auto touchpad cursor, CLUSTERMAP_AA_TOUCH_LOOK=0:
# the phone's picture when the cockpit map runs, else the car.
# AaTouch reads it again within 2 s.
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_AA_TOUCH_LOOK 0 now "Cursor look: automatic"
exit 0
