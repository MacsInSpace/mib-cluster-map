#!/bin/sh
# Green menu: restart the cluster map without a reboot (scripts/soft_restart.sh).
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/soft_restart.sh"
exit 0
