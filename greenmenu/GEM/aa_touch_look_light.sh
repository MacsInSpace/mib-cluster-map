#!/bin/sh
# Green menu: the Android Auto touchpad cursor, CLUSTERMAP_AA_TOUCH_LOOK=2:
# always for a light picture (dark dot).
# AaTouch reads it again within 2 s.
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_AA_TOUCH_LOOK 2 now "Cursor look: for a light picture"
exit 0
