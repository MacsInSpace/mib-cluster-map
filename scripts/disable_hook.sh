#!/bin/sh

# A non-interactive shell -- ssh "host command", or anything not started
# from a login shell -- does not inherit the firmware's PATH, so dirname,
# wc, grep and the unit's own binaries are simply absent and this script
# fails in confusing ways partway through. Set it before any external
# command runs, including the dirname below.
PATH=/proc/boot:/bin:/usr/bin:/usr/sbin:/sbin:/mnt/app/armle/bin:/mnt/app/armle/sbin:/mnt/app/armle/usr/bin:/mnt/app/armle/usr/sbin:$PATH
export PATH

# dmdt links libdmdt_core.so from /eso/lib. Without this it dies with
# "ldd:FATAL: Could not load library libdmdt_core.so" -- and because the
# dmdt calls below are best-effort, that failure is otherwise silent.
LD_LIBRARY_PATH=/proc/boot:/lib:/lib/dll:/usr/lib:/mnt/app/root/lib-target:/mnt/app/usr/lib:/mnt/app/armle/lib:/mnt/app/armle/lib/dll:/mnt/app/armle/usr/lib:/eso/lib:/mnt/app/eso/lib
export LD_LIBRARY_PATH

set -eu

CARD_ROOT=`cd "\`dirname "$0"\`" && pwd`
SYSTEM_MOUNT=/mnt/system
TARGET_CONFIG=$SYSTEM_MOUNT/etc/eso/production/smartphone_integrator.json
PERSISTENT_BACKUP=$TARGET_CONFIG.gal-dualscreen.original
ORIGINAL="$CARD_ROOT/backups/smartphone_integrator.json.original"
JSONLINT=/mnt/app/eso/bin/jsonlint
VALIDATOR_LD_LIBRARY_PATH=/proc/boot:/lib:/lib/dll:/usr/lib:/mnt/app/root/lib-target:/mnt/app/usr/lib:/mnt/app/armle/lib:/mnt/app/armle/lib/dll:/mnt/app/armle/usr/lib:/eso/lib:/mnt/app/eso/lib
SYSTEM_WRITABLE=0
SYSTEM_TEMP=
# See lib_app_mount.sh (shared with enable_hook.sh) for the path
# constants and why /eso/lib was chosen over /navigation.
if [ -f "$CARD_ROOT/scripts/lib_app_mount.sh" ]; then
    . "$CARD_ROOT/scripts/lib_app_mount.sh"
elif [ -f "$CARD_ROOT/lib_app_mount.sh" ]; then
    . "$CARD_ROOT/lib_app_mount.sh"
else
    echo "ERROR: lib_app_mount.sh not found in $CARD_ROOT" >&2
    exit 1
fi

finish()
{
    if [ "$SYSTEM_WRITABLE" -eq 1 ]; then
        if [ -n "$SYSTEM_TEMP" ]; then
            rm -f "$SYSTEM_TEMP" 2>/dev/null || true
            SYSTEM_TEMP=
        fi
        mount -ur "$SYSTEM_MOUNT" 2>/dev/null || true
        SYSTEM_WRITABLE=0
    fi
    app_mount_finish
}

trap finish 0 1 2 15

# CLUSTERMAP_DM_FOLLOW (Audi TT/R8): the display manager's start line in
# /etc/boot/startup.sh back as it was, and its library removed. First, on its
# own: it is the one change outside the phone-map files, and a start line that
# cannot be put back must stop the uninstall here, with the unit as it is.
DMF_LIB_SH=
for f in "$CARD_ROOT/scripts/lib_dm_follow.sh" "$CARD_ROOT/lib_dm_follow.sh"; do
    if [ -f "$f" ]; then DMF_LIB_SH=$f; break; fi
done
if [ -n "$DMF_LIB_SH" ]; then
    . "$DMF_LIB_SH"
    if dmf_installed || [ -d "$DMF_DIR" ]; then
        mount -uw "$SYSTEM_MOUNT" 2>/dev/null || {
            echo "Cannot remount $SYSTEM_MOUNT read-write to put back the display manager's start line; nothing was changed." >&2
            exit 1
        }
        SYSTEM_WRITABLE=1
        if ! dmf_uninstall /tmp; then
            echo "Nothing else was removed. Please open an issue with this report." >&2
            exit 1
        fi
        mount -ur "$SYSTEM_MOUNT" 2>/dev/null || true
        SYSTEM_WRITABLE=0
    fi
elif grep -q "clustermap dm-follow" /mnt/system/etc/boot/startup.sh 2>/dev/null; then
    echo "lib_dm_follow.sh is missing from the card, and the display manager's start line is changed: use the full ClusterMap folder of the release you installed." >&2
    exit 1
fi

# The system file is restored only when it loads something of ours. An install
# that stopped before changing it (v1.2.0 on a full /mnt/app, #66) left no
# backup because none was needed: then only our files are removed below.
[ -r "$TARGET_CONFIG" ] || {
    echo "Cannot read the system file $TARGET_CONFIG: nothing was changed or removed." >&2
    exit 1
}
CONFIG_HOOKED=0
if grep -q 'libgal_hook.so' "$TARGET_CONFIG" 2>/dev/null ||
   grep -q 'libcarplay_cluster.so' "$TARGET_CONFIG" 2>/dev/null; then
    CONFIG_HOOKED=1
fi
if [ "$CONFIG_HOOKED" -eq 1 ]; then
    [ -r "$ORIGINAL" ] || [ -r "$PERSISTENT_BACKUP" ] || {
        echo "The system file $TARGET_CONFIG still loads the cluster map," >&2
        echo "and neither recovery copy is there: $ORIGINAL, $PERSISTENT_BACKUP" >&2
        echo "Nothing was removed, so Android Auto keeps working as it does now." >&2
        echo "Please open an issue with this report and the ClusterMap/logs folder." >&2
        exit 1
    }
    [ -x "$JSONLINT" ] || {
        echo "Required firmware validator is missing: $JSONLINT" >&2
        exit 1
    }

    # The unit's own copy first (it is this unit's), then the card's. A copy
    # is used only when it is not empty, loads nothing of ours and passes the
    # firmware's own validator; a bad one is skipped, not fatal, while the
    # other is good (a /mnt/system that filled up while it was written).
    RESTORE_SOURCE=
    for CAND in "$PERSISTENT_BACKUP" "$ORIGINAL"; do
        if [ ! -s "$CAND" ]; then
            continue
        fi
        if grep -q 'libgal_hook.so' "$CAND" 2>/dev/null ||
           grep -q 'libcarplay_cluster.so' "$CAND" 2>/dev/null; then
            echo "Skipped a recovery copy that loads the hook: $CAND" >&2
            continue
        fi
        if LD_LIBRARY_PATH="$VALIDATOR_LD_LIBRARY_PATH" "$JSONLINT" --file "$CAND" >/dev/null 2>&1; then
            RESTORE_SOURCE=$CAND
            break
        fi
        echo "Skipped a recovery copy the firmware's validator refuses: $CAND" >&2
    done
    [ -n "$RESTORE_SOURCE" ] || {
        echo "No usable recovery copy of $TARGET_CONFIG." >&2
        echo "Nothing was removed, so Android Auto keeps working as it does now." >&2
        echo "Please open an issue with this report and the ClusterMap/logs folder." >&2
        exit 1
    }
    mount -uw "$SYSTEM_MOUNT" 2>/dev/null || {
        echo "Cannot remount $SYSTEM_MOUNT read-write" >&2
        exit 1
    }
    SYSTEM_WRITABLE=1
    SYSTEM_TEMP="$TARGET_CONFIG.gal-dualscreen-restore"
    cp "$RESTORE_SOURCE" "$SYSTEM_TEMP" || {
        echo "Could not stage restore file: $SYSTEM_TEMP" >&2
        exit 1
    }
    chmod 644 "$SYSTEM_TEMP" 2>/dev/null || true
    mv "$SYSTEM_TEMP" "$TARGET_CONFIG" || {
        echo "Could not atomically restore $TARGET_CONFIG" >&2
        exit 1
    }
    SYSTEM_TEMP=
    carplay_pf_close

    # Track whether the route restore actually happened. These are
    # best-effort by design (the config restore above is the part that
    # matters, and it is already done), but reporting success when dmdt
    # never ran would be actively misleading during a real recovery -- an
    # observed failure mode: without LD_LIBRARY_PATH set, dmdt dies with
    # "ldd:FATAL: Could not load library libdmdt_core.so" and this block
    # silently did nothing while still printing success.
    # The VC's display id for dmdt sc/sb is 4, NOT the 1 that `dmdt gs`
    # prints as its index. dmdt accepts the wrong id and does nothing, so a
    # restore issued with 1 leaves the cockpit wherever the test left it --
    # during a real recovery, which is the worst time to find out.
    # Confirmed by VcMOSTRenderMqb's stream player (dc 70 3 / sc 4 70,
    # restoring with dc 70 33 / sc 4 70) and by on-car notes.
    # Those are VW/SEAT/Skoda numbers; a car whose settings name another
    # cockpit context (Audi, #14) is restored with its own.
    vc_setting()
    {
        v=
        for f in "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" "$CARD_ROOT/gal_dualscreen.conf"; do
            [ -r "$f" ] || continue
            v=`sed -n "s/^$1=\([0-9][0-9]*\)[ 	]*\r*$/\1/p" "$f" 2>/dev/null | tail -1`
            if [ -n "$v" ]; then break; fi
        done
        echo "${v:-$2}"
    }
    VC_CTX=`vc_setting GAL_VC_CONTEXT 70`
    VC_DISP=`vc_setting GAL_VC_DISPLAY 4`
    VC_STOCK=`vc_setting GAL_VC_RESTORE_DISPLAYABLE_ID 33`
    # GAL_VC_LAYOUTS (Audi TT, #99) lists "context:show:stock" entries separated
    # by /: each context gets its own stock windows back instead of the one dc.
    VC_LAYOUTS=
    for f in "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" "$CARD_ROOT/gal_dualscreen.conf"; do
        [ -r "$f" ] || continue
        VC_LAYOUTS=`sed -n "s|^GAL_VC_LAYOUTS=\([0-9,:/]*\)[ 	]*\r*$|\1|p" "$f" 2>/dev/null | tail -1`
        if [ -n "$VC_LAYOUTS" ]; then break; fi
    done
    restore_layout()
    {
        lctx=${1%%:*}
        lstock=`echo "${1##*:}" | sed 's/,/ /g'`
        [ -n "$lctx" ] && [ "$lctx" != "$1" ] && [ -n "$lstock" ] || return 1
        (cd /eso && IPL_CONFIG_DIR=/etc/eso/production ./bin/apps/dmdt dc $lctx $lstock)
    }
    VC_ROUTE_RESTORED=0
    if [ -x /eso/bin/apps/dmdt ]; then
        if [ -n "$VC_LAYOUTS" ]; then
            VC_ROUTE_RESTORED=1
            for entry in `echo "$VC_LAYOUTS" | sed 's|/| |g'`; do
                restore_layout "$entry" || VC_ROUTE_RESTORED=0
            done
        elif (cd /eso && IPL_CONFIG_DIR=/etc/eso/production ./bin/apps/dmdt dc $VC_CTX $VC_STOCK) &&
           (cd /eso && IPL_CONFIG_DIR=/etc/eso/production ./bin/apps/dmdt sc $VC_DISP $VC_CTX); then
            VC_ROUTE_RESTORED=1
        fi
    fi
    sync
    mount -ur "$SYSTEM_MOUNT" 2>/dev/null || true
    SYSTEM_WRITABLE=0
    if [ "$VC_ROUTE_RESTORED" -eq 1 ]; then
        echo "Original persistent smartphone_integrator.json restored and VC route set to stock displayable 33."
    else
        echo "Original persistent smartphone_integrator.json restored."
        echo "  WARNING: could not set the VC route back to stock displayable 33 via dmdt." >&2
        echo "  If the cockpit was switched to displayable 3, restore it manually with:" >&2
        echo "    cd /eso && IPL_CONFIG_DIR=/etc/eso/production ./bin/apps/dmdt dc $VC_CTX $VC_STOCK" >&2
        echo "    cd /eso && IPL_CONFIG_DIR=/etc/eso/production ./bin/apps/dmdt sc $VC_DISP $VC_CTX" >&2
    fi
    echo "  restored from: $RESTORE_SOURCE"
else
    echo "The system file $TARGET_CONFIG was never changed by this package: nothing to restore."
    if grep -q "$CARPLAY_PF_MARK" /mnt/system/etc/pf*.conf 2>/dev/null &&
       mount -uw "$SYSTEM_MOUNT" 2>/dev/null; then
        SYSTEM_WRITABLE=1
        carplay_pf_close
        mount -ur "$SYSTEM_MOUNT" 2>/dev/null || true
        SYSTEM_WRITABLE=0
    fi
fi

# Best-effort cleanup of the preload copy enable_hook.sh placed under
# /mnt/app/eso/lib. The critical restore above is already complete and
# reported; a failure here is not fatal, just untidy, since the config no
# longer references it either way. Left under the same trap as the
# critical section above so an interrupt here still remounts /mnt/app
# back read-only rather than leaving it writable.
#
# Existence check happens before remounting, not after: /mnt/app is
# readable regardless of its rw/ro state, so there is no reason to open a
# writable window on the internal system partition on a run that has
# nothing to clean up (a disable without a prior enable, or a second
# disable in a row).
if [ -d "$PRELOAD_WRITE_DIR" ] || [ -f "$APP_MOUNT/eso/lib/libdmdt_flush.so" ] ||
   [ -f "$APP_MOUNT/navigation/stream-player" ] ||
   [ -f "$APP_MOUNT/navigation/opengl-render-qnx.clustermap-off" ]; then
    if mount -uw "$APP_MOUNT" 2>/dev/null; then
        APP_WRITABLE=1
        rm -f "$APP_MOUNT/eso/lib/libdmdt_flush.so" 2>/dev/null || true
        # The CarPlay map's safe area, read only by its hook.
        rm -f "$APP_MOUNT/root/mibr-carplay111-safearea.conf" 2>/dev/null || true
        rm -f "$APP_MOUNT/root/mibr-carplay111-recenter.enabled" 2>/dev/null || true
        rm -f "$APP_MOUNT/root/mibr-carplay111-viewareas.conf" 2>/dev/null || true
        rm -f "$APP_MOUNT/root/mibr-carplay111-nav-query.enabled" "$APP_MOUNT/root/mibr-carplay111-nav."* 2>/dev/null || true
        # The older cluster renderer the install switched off (enable_hook.sh):
        # back as it was, started again by its own startup line at the next boot.
        if [ -f "$APP_MOUNT/navigation/opengl-render-qnx.clustermap-off" ] &&
           [ ! -f "$APP_MOUNT/navigation/opengl-render-qnx" ] &&
           mv "$APP_MOUNT/navigation/opengl-render-qnx.clustermap-off" "$APP_MOUNT/navigation/opengl-render-qnx" 2>/dev/null; then
            echo "  put back: $APP_MOUNT/navigation/opengl-render-qnx (older cluster renderer)"
        fi
        # enable_hook.sh put the player here; nothing else on the unit uses it.
        if rm -f "$APP_MOUNT/navigation/stream-player" 2>/dev/null; then
            echo "  removed player: $APP_MOUNT/navigation/stream-player"
        fi
        if [ -d "$PRELOAD_WRITE_DIR" ]; then
            if rm -rf "$PRELOAD_WRITE_DIR" 2>/dev/null; then
                echo "  removed preload copy: $PRELOAD_WRITE_DIR"
            else
                echo "  warning: could not remove $PRELOAD_WRITE_DIR (harmless, unreferenced)" >&2
            fi
        fi
        mount -ur "$APP_MOUNT" 2>/dev/null || true
        APP_WRITABLE=0
    else
        echo "  warning: could not remount $APP_MOUNT to clean up $PRELOAD_WRITE_DIR (harmless, unreferenced)" >&2
    fi
fi
trap - 0 1 2 15

# Full revert of the Java start-up script, so the unit ends up as it was before
# the install: put the turn-by-turn jar's line back if the installer took it
# out, and take NavActiveIgnore out again if the installer added it. Skipped
# A failure leaves lsd.sh untouched and is reported. --keep-jar-removed (the
# switch to turn-by-turn arrows, which adds that jar itself next) skips only
# the turn-by-turn restore: everything the installer added still comes out,
# or the arrows jar would be loaded beside the music or turns jar, which
# carry the same classes, and no later uninstall would find them.
if [ -r "$CARD_ROOT/lsd_jar.sh" ]; then
    echo
    if [ "${1:-}" != "--keep-jar-removed" ] && [ -f /mnt/app/eso/hmi/lsd/.aacluster_tbt_removed ]; then
        sh "$CARD_ROOT/turn_by_turn.sh" restore || \
            echo "WARNING: could not restore the turn-by-turn jar line; lsd.sh is unchanged." >&2
    fi
    if [ -f /mnt/app/eso/hmi/lsd/.aacluster_navignore_added ] && [ -d /mnt/app/carplaymaps ] && \
       ! sh "$CARD_ROOT/lsd_jar.sh" loaded CarPlayNavigationPatch.jar; then
        # CarPlay Maps VC found this patch at its install and uses it instead
        # of its own copy. The marker stays, so a later uninstall removes it.
        echo "Kept NavActiveIgnore: the CarPlay map needs it too."
        NAV_KEPT=1
    elif [ -f /mnt/app/eso/hmi/lsd/.aacluster_navignore_added ]; then
        if sh "$CARD_ROOT/lsd_jar.sh" remove NavActiveIgnore.jar; then
            mount -uw /mnt/app 2>/dev/null && {
                rm -f /mnt/app/eso/hmi/lsd/.aacluster_navignore_added /mnt/app/eso/hmi/lsd/jars/NavActiveIgnore.jar
                mount -ur /mnt/app 2>/dev/null || true
            }
            echo "Removed the NavActiveIgnore patch the installer had added."
        else
            echo "WARNING: could not remove the NavActiveIgnore line; lsd.sh is unchanged." >&2
        fi
    fi
    # Only the jar file went in, behind a line that was already there (#24):
    # take the file out and leave the line, as before the install (#318).
    if [ -f /mnt/app/eso/hmi/lsd/.aacluster_navignore_jar_added ] && [ "${NAV_KEPT:-0}" -eq 0 ]; then
        mount -uw /mnt/app 2>/dev/null || :
        if rm -f /mnt/app/eso/hmi/lsd/jars/NavActiveIgnore.jar; then
            rm -f /mnt/app/eso/hmi/lsd/.aacluster_navignore_jar_added
            echo "Removed the NavActiveIgnore.jar the installer had put behind the existing line."
        else
            echo "WARNING: could not remove the NavActiveIgnore.jar the installer had added." >&2
        fi
        mount -ur /mnt/app 2>/dev/null || :
    fi
    # The owner's own NavActiveIgnore.jar that an install replaced (on Audi
    # the toolbox's VW build, swapped for the Audi build, #155): lsd_jar.sh
    # kept it beside the jar; put it back.
    NAV_OLD=/mnt/app/eso/hmi/lsd/jars/NavActiveIgnore.jar.before_update
    if [ -f "$NAV_OLD" ] && [ "${NAV_KEPT:-0}" -eq 0 ]; then
        mount -uw /mnt/app 2>/dev/null || :
        if mv "$NAV_OLD" /mnt/app/eso/hmi/lsd/jars/NavActiveIgnore.jar; then
            echo "Put back the NavActiveIgnore.jar that was there before the install."
        else
            echo "WARNING: could not put back $NAV_OLD." >&2
        fi
        mount -ur /mnt/app 2>/dev/null || :
    fi
    # The music and turns jars go with the map (CLUSTERMAP_MUSIC_INFO,
    # CLUSTERMAP_TURN_INFO), and so does the CarPlay map's steering-wheel
    # zoom (ClusterMapWheelZoom.jar, ClusterMapNavAsiaZoom.jar on K1006_2),
    # but only the ones the installer added.
    for EXTRA in music:VCAndroidAutoMusic.jar turns:VCAndroidAutoTurns.jar wheelzoom:ClusterMapWheelZoom.jar navasiazoom:ClusterMapNavAsiaZoom.jar gfxkeep:ClusterMapGfxKeep.jar aacover:AAcoverart_hook.jar vcviewsync:VCViewSwitch.jar a3java:A3JavaBootstrap.jar; do
        EXTRA_MARKER=/mnt/app/eso/hmi/lsd/.aacluster_${EXTRA%%:*}_added
        EXTRA_JAR=${EXTRA#*:}
        if [ ! -f "$EXTRA_MARKER" ]; then
            continue
        fi
        if sh "$CARD_ROOT/lsd_jar.sh" remove $EXTRA_JAR; then
            mount -uw /mnt/app 2>/dev/null && {
                rm -f "$EXTRA_MARKER"
                mount -ur /mnt/app 2>/dev/null || true
            }
            echo "Removed $EXTRA_JAR, which the installer had added."
        else
            echo "WARNING: could not remove $EXTRA_JAR; lsd.sh is unchanged." >&2
        fi
    done
    if [ -f /mnt/app/root/vcaa_turn_text ]; then
        if mount -uw /mnt/app 2>/dev/null; then
            rm -f /mnt/app/root/vcaa_turn_text
            mount -ur /mnt/app 2>/dev/null || true
        fi
    fi
fi
echo "Reboot the unit to run GAL without the hook."
