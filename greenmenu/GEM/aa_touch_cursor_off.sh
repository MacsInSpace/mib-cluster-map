#!/bin/sh
# Green menu switch for the Android Auto touchpad cursor (scripts/menu_switch.sh).
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_AA_TOUCH_CURSOR 0 reboot "AA touchpad cursor: OFF (touchpad stock again; the phone is told of a touchscreen until the reboot)"
exit 0
