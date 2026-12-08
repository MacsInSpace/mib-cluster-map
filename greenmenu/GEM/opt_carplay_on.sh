#!/bin/sh
# Green menu switch for the CarPlay map (#225). CarPlay's part is set up by
# the install (its preload in the supervisor config), so the switch runs the
# install again; menu_switch.sh also saves the choice for later installs.
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_CARPLAY 1 reboot "CarPlay map: ON, where the CarPlay library on this unit is a known build"
case $? in
    0) echo "Installing again with the new setting..."
       sh "$PKG/GEM/install.sh" ;;
    3) ;;
    *) echo "Nothing was changed." ;;
esac
exit 0
