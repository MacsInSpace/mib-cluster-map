#!/bin/sh
# Green menu switch for the test log (scripts/menu_switch.sh).
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_AA_INPUT_LOG 0 now "Android Auto input test log: OFF"
exit 0
