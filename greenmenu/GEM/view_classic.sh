#!/bin/sh
# Insets per cockpit view (#183, kashavsehra): tells the hook which view the
# cockpit shows, and the phone gets that view's insets at once. Only does
# anything with GAL_SECONDARY_LARGE_INSETS or GAL_SECONDARY_SPORT_INSETS set.
. "`dirname "$0"`/common.sh"
# The CarPlay map's view areas (CLUSTERMAP_CARPLAY_VIEW_AREAS) follow this file.
echo classic > /tmp/clustermap_view
if [ -f /mnt/app/root/mibr-carplay111-viewareas.conf ]; then
    echo "CarPlay map: classic view sent (the iPhone redraws in a moment)."
fi
CONF=/mnt/app/eso/lib/gal_dualscreen/gal_dualscreen.conf
if grep -q '^GAL_SECONDARY_LARGE_INSETS=[0-9]' "$CONF" 2>/dev/null ||
   grep -q '^GAL_SECONDARY_SPORT_INSETS=[0-9]' "$CONF" 2>/dev/null; then
    echo classic > /tmp/gal_view
    echo "Map insets: classic view sent (the phone redraws in a moment)."
else
    echo "Map insets per view are off: set GAL_SECONDARY_LARGE_INSETS or"
    echo "GAL_SECONDARY_SPORT_INSETS in gal_dualscreen.conf and install again."
    echo "Nothing was changed: no insets per view are set."
fi
exit 0
