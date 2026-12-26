#!/bin/sh
# Green menu: the Android Auto touchpad cursor, CLUSTERMAP_AA_TOUCH_DRAG=2:
# tap, then press and move; clicks wait 0.3 s.
# AaTouch reads it again within 2 s.
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_AA_TOUCH_DRAG 2 now "Drag: tap, then press and move"
exit 0
