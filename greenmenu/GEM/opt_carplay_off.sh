#!/bin/sh
# Green menu switch for the CarPlay map (#225). CarPlay's part is set up by
# the install (its preload in the supervisor config), so the switch runs the
# install again; menu_switch.sh also saves the choice for later installs.
. "`dirname "$0"`/common.sh"
sh "$PKG/scripts/menu_switch.sh" CLUSTERMAP_CARPLAY 0 reboot "CarPlay map: OFF. CarPlay works as before, and the Android Auto map stays"
case $? in
    0) echo "Installing again with the new setting..."
       sh "$PKG/GEM/install.sh" ;;
    3) ;;
    *) echo "Nothing was changed." ;;
esac
exit 0
