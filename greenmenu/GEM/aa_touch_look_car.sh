#!/bin/sh
# Green menu: the Android Auto touchpad cursor, CLUSTERMAP_AA_TOUCH_LOOK=1:
# the car's day or night design.
# AaTouch reads it again within 2 s.
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_AA_TOUCH_LOOK 1 now "Cursor look: the car's design"
exit 0
