#!/bin/sh
# Green menu: the Android Auto touchpad cursor, CLUSTERMAP_AA_TOUCH_DRAG=1:
# hold still 0.4 s, then move; clicks at once.
# AaTouch reads it again within 2 s.
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_AA_TOUCH_DRAG 1 now "Drag: hold still, then move"
exit 0
