#!/bin/sh
. "`dirname "$0"`/common.sh"
echo "Phone map on the digital cluster: uninstall and restore the original state"
CONFIG=/mnt/system/etc/eso/production/smartphone_integrator.json
RC=0
# The settings page, when this menu put it there.
if [ -f /mnt/app/eso/hmi/lsd/mibsettings/BY_CLUSTERMAP ] && [ -r "$PKG/scripts/lib_settings_app.sh" ]; then
    . "$PKG/scripts/lib_settings_app.sh"
    settings_app_off || RC=1
fi
# Anything of ours on the unit, including what an install that stopped part
# way left (#66): the system file is then untouched and only files go.
LEFT=
for F in /mnt/app/eso/lib/gal_dualscreen /mnt/app/eso/lib/libdmdt_flush.so /mnt/app/navigation/stream-player \
         /mnt/app/navigation/opengl-render-qnx.clustermap-off /mnt/app/root/mibr-carplay111-safearea.conf /mnt/app/root/mibr-carplay111-viewareas.conf \
         /mnt/app/eso/hmi/lsd/.aacluster_*_added /mnt/app/eso/hmi/lsd/jars/NavActiveIgnore.jar.before_update; do
    if [ -e "$F" ]; then LEFT=1; fi
done
if grep -q 'libgal_hook.so' "$CONFIG" 2>/dev/null || grep -q 'libcarplay_cluster.so' "$CONFIG" 2>/dev/null || [ -n "$LEFT" ]; then
    sh "$PKG/disable_hook.sh"
    RC=$?
else
    echo "The cluster map is not installed: nothing of it is on the unit."
fi
# The turn-by-turn arrows, when this package installed them instead of the map.
if [ -f /mnt/app/eso/hmi/lsd/.aacluster_tbt_added ]; then
    sh "$PKG/turn_by_turn.sh" uninstall || RC=1
fi
# The menu screen the update copied. Its files stay on the card, and a
# COLLECT.txt update brings it back for Save logs.
ENGDEFS=/mnt/app/eso/hmi/engdefs
# Removed in every state (owner 2026-12-01), a failed restore included; logs
# can still be collected from the card (COLLECT.txt), which also brings the
# screen back.
if [ -f $ENGDEFS/cluster-map.esd ]; then
    if mount -uw /mnt/app 2>/dev/null; then
        rm -f $ENGDEFS/cluster-map.esd && echo "Removed the menu screen."
        mount -ur /mnt/app 2>/dev/null
    else
        echo "Could not remove the menu screen (harmless): $ENGDEFS/cluster-map.esd"
    fi
fi
echo
if [ $RC -eq 0 ]; then
    echo "CLUSTERMAP_UNINSTALL_OK"
    echo "Hold the power button for 10 seconds to reboot the unit."
else
    echo "CLUSTERMAP_UNINSTALL_FAILED (code $RC). Read the messages above."
    echo "To send logs: put an empty file named COLLECT.txt in the ClusterMap folder"
    echo "of the card and run the SD update again; then attach ClusterMap/update_result.txt."
fi
exit 0
