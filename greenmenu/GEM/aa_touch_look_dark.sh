#!/bin/sh
# Green menu: the Android Auto touchpad cursor, CLUSTERMAP_AA_TOUCH_LOOK=3:
# always for a dark picture (white dot).
# AaTouch reads it again within 2 s.
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_AA_TOUCH_LOOK 3 now "Cursor look: for a dark picture"
exit 0
