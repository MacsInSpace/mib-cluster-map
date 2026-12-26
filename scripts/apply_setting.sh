#!/bin/sh
# The settings page's writer for everything that needs more than its line
# changed (mib-settings, "writer KEY VALUE"). Runs on the unit from the
# installer's own copy (gal_dualscreen/pkg), so no card is needed.
#
#   apply_setting.sh KEY VALUE
#
# Quick: what CarPlay shows and the two maps' offsets, a file or a line each,
# read when the phone connects. Install: CarPlay on or off and its size, the
# route map and the turn arrows run the unit's copy of the installer, with
# every check and backup of an install from the card; they need a restart.
# The last line is what the page shows. Exit 0: done. Anything else: the
# setting is as it was.
PATH=/proc/boot:/bin:/usr/bin:/usr/sbin:/sbin:/mnt/app/armle/bin:/mnt/app/armle/sbin:/mnt/app/armle/usr/bin:/mnt/app/armle/usr/sbin:$PATH
export PATH
HERE=`cd "\`dirname "$0"\`" && pwd`
PKG=${HERE%/*}
. "$HERE/lib_app_mount.sh"
. "$HERE/lib_carplay_view.sh"
. "$HERE/lib_unit.sh"
CONF="$PRELOAD_WRITE_DIR/gal_dualscreen.conf"
OWNER="$PRELOAD_WRITE_DIR/gal_dualscreen.owner.conf"
CONFIG=/mnt/system/etc/eso/production/smartphone_integrator.json
OUT=/tmp/clustermap_apply.log
SAVED=/tmp/clustermap_apply_owner.conf
SAVED_CONF=/tmp/clustermap_apply_conf.conf
KEY=${1:-}
VAL=${2:-}

# Not named "stop": the unit's shell has an alias of that name.
refuse() { echo "$1"; exit 1; }
now() { sed -n "s/^$1=\\([^ 	]*\\)[ 	]*\$/\\1/p" "$CONF" 2>/dev/null | tail -1; }

HOW=
case "$KEY=$VAL" in
    CLUSTERMAP_CARPLAY_VIEW=iphone|CLUSTERMAP_CARPLAY_VIEW=full|CLUSTERMAP_CARPLAY_VIEW=map|CLUSTERMAP_CARPLAY_VIEW=card) HOW=view ;;
    CLUSTERMAP_CARPLAY_CARD_POSITION=iphone|CLUSTERMAP_CARPLAY_CARD_POSITION=left|CLUSTERMAP_CARPLAY_CARD_POSITION=right|CLUSTERMAP_CARPLAY_CARD_POSITION=top) HOW=view ;;
    CLUSTERMAP_CARPLAY_SPEEDLIMIT=iphone|CLUSTERMAP_CARPLAY_SPEEDLIMIT=yes|CLUSTERMAP_CARPLAY_SPEEDLIMIT=no) HOW=view ;;
    CLUSTERMAP_CARPLAY_COMPASS=iphone|CLUSTERMAP_CARPLAY_COMPASS=yes|CLUSTERMAP_CARPLAY_COMPASS=no) HOW=view ;;
    CLUSTERMAP_CARPLAY_ETA=iphone|CLUSTERMAP_CARPLAY_ETA=yes|CLUSTERMAP_CARPLAY_ETA=no) HOW=view ;;
    CLUSTERMAP_CARPLAY_HIDE_NAV=0|CLUSTERMAP_CARPLAY_HIDE_NAV=1) HOW=hidenav ;;
    CLUSTERMAP_CARPLAY=0|CLUSTERMAP_CARPLAY=1) HOW=install ;;
    CLUSTERMAP_ADD_NAVIGNORE=0|CLUSTERMAP_ADD_NAVIGNORE=1) HOW=install ;;
    CLUSTERMAP_KEEP_ARROWS=0|CLUSTERMAP_KEEP_ARROWS=1) HOW=install ;;
    CLUSTERMAP_FIT_DIALS=0|CLUSTERMAP_FIT_DIALS=1) HOW=install ;;
    # reset_aa_size.sh, reset_carplay_size.sh: the saved sizes and distances go,
    # and the installer works out this car's again.
    RESET_AA=1|RESET_CARPLAY=1) HOW=install ;;
esac
if [ -z "$HOW" ]; then
    case "$VAL" in ''|*[!0-9]*) refuse "$KEY=$VAL is not a setting this script changes." ;; esac
    if [ ${#VAL} -gt 4 ]; then refuse "$KEY=$VAL is out of range."; fi
    case "$KEY" in
        CLUSTERMAP_CARPLAY_SCALE)
            if [ "$VAL" -lt 70 ] || [ "$VAL" -gt 200 ]; then refuse "CarPlay's size goes from 70 to 200."; fi
            HOW=install ;;
        CLUSTERMAP_AA_TOP|CLUSTERMAP_AA_BOTTOM|CLUSTERMAP_AA_LEFT|CLUSTERMAP_AA_RIGHT) HOW=aa ;;
        CLUSTERMAP_CARPLAY_TOP|CLUSTERMAP_CARPLAY_BOTTOM|CLUSTERMAP_CARPLAY_LEFT|CLUSTERMAP_CARPLAY_RIGHT) HOW=carplay ;;
        *) refuse "$KEY is not a setting this script changes." ;;
    esac
fi
[ -r "$CONF" ] || refuse "The cluster map is not installed: install it first."

# The four offsets of one map, TOP BOTTOM LEFT RIGHT, with the changed one in.
offsets()   # $1: CLUSTERMAP_AA or CLUSTERMAP_CARPLAY
{
    T=`now $1_TOP`; B=`now $1_BOTTOM`; L=`now $1_LEFT`; R=`now $1_RIGHT`
    case "$KEY" in
        *_TOP) T=$VAL ;; *_BOTTOM) B=$VAL ;; *_LEFT) L=$VAL ;; *_RIGHT) R=$VAL ;;
    esac
    case "$T$B$L$R" in *[!0-9]*) refuse "The installed offsets are not numbers: install the cluster map again." ;; esac
    if [ -z "$T" ] || [ -z "$B" ] || [ -z "$L" ] || [ -z "$R" ]; then
        refuse "The installed cluster map does not list its offsets: install it again."
    fi
}
# CarPlay's frame as the installer worked it out: width, height, frame percent.
frame()
{
    CP_W=; CP_H=; CP_FRAME=
    set -- `now CLUSTERMAP_CARPLAY_FRAME | sed 's/[x:]/ /g'`
    CP_W=${1:-}; CP_H=${2:-}; CP_FRAME=${3:-}
    case "$CP_W$CP_H$CP_FRAME" in ''|*[!0-9]*) return 1 ;; esac
    [ -n "$CP_FRAME" ]
}

# Checks before any write.
case "$HOW" in
    aa)
        offsets CLUSTERMAP_AA
        # Leave it some map: the offsets count in Android Auto's 800x480 band,
        # with 720p and 1080p in the cockpit window's own pixels.
        MAX_TB=360; MAX_LR=640
        case "`now CLUSTERMAP_PICTURE`" in
            720p|1080p)
                set -- `now GAL_PLAYER_WINDOW | sed 's/x/ /'`
                case "${1:-}${2:-}" in
                    ''|*[!0-9]*) ;;
                    *) if [ "${1:-0}" -ge 480 ] && [ "${2:-0}" -ge 240 ]; then
                           MAX_LR=`expr $1 - 160`; MAX_TB=`expr $2 - 120`
                       fi ;;
                esac ;;
        esac
        if [ `expr $T + $B` -gt $MAX_TB ] || [ `expr $L + $R` -gt $MAX_LR ]; then
            refuse "That leaves too little of the map. Nothing changed."
        fi ;;
    carplay)
        offsets CLUSTERMAP_CARPLAY
        frame || refuse "The CarPlay map is not installed, so it has no offsets yet."
        if [ `expr $L + $R + 160` -gt "$CP_W" ] || [ `expr $T + $B + 120` -gt "$CP_H" ]; then
            refuse "That leaves too little of the map. Nothing changed."
        fi ;;
esac

cp "$CONF" $SAVED_CONF 2>/dev/null || refuse "Could not save the settings first. Nothing changed."
if [ -f "$OWNER" ]; then
    cp "$OWNER" $SAVED 2>/dev/null || refuse "Could not save the settings first. Nothing changed."
else
    : > $SAVED
fi
app_rw()
{
    mount -uw "$APP_MOUNT" 2>/dev/null || return 1
    APP_WRITABLE=1
}
trap app_mount_finish 0
trap 'exit 1' 1 2 15
app_rw || refuse "Cannot remount $APP_MOUNT read-write. Nothing changed."
can_write "$PRELOAD_WRITE_DIR" || refuse "$APP_MOUNT does not take a write. Nothing changed."

put_back()
{
    app_rw
    cp $SAVED_CONF "$CONF.new" 2>/dev/null && mv "$CONF.new" "$CONF"
    cp $SAVED "$OWNER.new" 2>/dev/null && mv "$OWNER.new" "$OWNER"
    sync
}
both() { conf_line "$OWNER" "$1" "$2" && conf_line "$CONF" "$1" "$2"; }
failed() { put_back; refuse "$1"; }

case "$HOW" in
    aa)
        both GAL_SECONDARY_INSETS "$T,$B,$L,$R" && conf_line "$CONF" "$KEY" "$VAL" ||
            failed "Could not write the settings. Nothing changed."
        # The owner's own numbers win over the fit to dials, at once.
        if grep '^GAL_SECONDARY_FIT_CLASSIC=' "$CONF" >/dev/null 2>&1; then
            sed '/^GAL_SECONDARY_FIT_CLASSIC=/d' "$CONF" > "$CONF.new" && mv "$CONF.new" "$CONF" ||
                failed "Could not write the settings. Nothing changed."
        fi ;;
    carplay)
        # A larger frame that came with the car's tested defaults is pinned:
        # these pixels count in it, and the next install would drop it.
        if [ "$CP_FRAME" -gt 100 ]; then
            both CLUSTERMAP_CARPLAY_FRAME_SCALE "$CP_FRAME" || failed "Could not write the settings. Nothing changed."
        fi
        both CLUSTERMAP_CARPLAY_INSETS_PX "$T,$B,$L,$R" && conf_line "$CONF" "$KEY" "$VAL" &&
            carplay_safearea "$CP_W" "$CP_H" "$T" "$B" "$L" "$R" ||
            failed "Could not write the settings. Nothing changed." ;;
    view)
        both "$KEY" "$VAL" || failed "Could not write the settings. Nothing changed."
        TRAIN=
        for f in /net/rcc/dev/shmem/version.txt /dev/shmem/version.txt; do
            if [ -r "$f" ]; then
                TRAIN=`grep "Current train" "$f" | sed 's/Current train = //' | sed -e 's|["'"'"']||g' | sed 's/\r//'`
                break
            fi
        done
        unit_make "$PRELOAD_WRITE_DIR/profiles.conf" "$TRAIN" || :
        # Only with the CarPlay map in the start-up; else the line waits for it.
        if grep libcarplay_cluster.so "$CONFIG" >/dev/null 2>&1; then
            carplay_view_files "${CAR_MAKE:-}"
        fi ;;
    hidenav)
        both "$KEY" "$VAL" || failed "Could not write the settings. Nothing changed."
        if [ "$VAL" = 1 ] && grep libcarplay_cluster.so "$CONFIG" >/dev/null 2>&1; then
            : > "$PRELOAD_WRITE_DIR/carplay_hide_nav"
        else
            rm -f "$PRELOAD_WRITE_DIR/carplay_hide_nav"
        fi ;;
esac
if [ "$HOW" != install ]; then
    sync
    echo "Saved. Reconnect the phone to use it."
    exit 0
fi

# ---- through the installer ---------------------------------------------------
[ -r "$PKG/enable_hook.sh" ] || refuse "The unit's copy of the installer is missing: install the cluster map again."
if [ "$KEY" = CLUSTERMAP_CARPLAY_SCALE ] && frame && [ "$CP_FRAME" -gt 100 ]; then
    # The larger frame replaces this size while it is set (it costs decoding
    # time): back to the window's own, the offsets kept where they are in it.
    T=`now CLUSTERMAP_CARPLAY_TOP`; B=`now CLUSTERMAP_CARPLAY_BOTTOM`
    L=`now CLUSTERMAP_CARPLAY_LEFT`; R=`now CLUSTERMAP_CARPLAY_RIGHT`
    if [ -n "$T" ] && [ -n "$B" ] && [ -n "$L" ] && [ -n "$R" ]; then
        T=`expr $T \* 100 / $CP_FRAME`; B=`expr $B \* 100 / $CP_FRAME`
        L=`expr $L \* 100 / $CP_FRAME`; R=`expr $R \* 100 / $CP_FRAME`
        conf_line "$OWNER" CLUSTERMAP_CARPLAY_INSETS_PX "$T,$B,$L,$R" || failed "Could not write the settings. Nothing changed."
    fi
    conf_line "$OWNER" CLUSTERMAP_CARPLAY_FRAME_SCALE 100 || failed "Could not write the settings. Nothing changed."
fi
drop_lines()   # keys: their lines leave the saved choices
{
    [ -f "$OWNER" ] || return 0
    cp "$OWNER" "$OWNER.new" || return 1
    for k in "$@"; do
        sed "/^$k=/d" "$OWNER.new" > "$OWNER.new2" && mv "$OWNER.new2" "$OWNER.new" || return 1
    done
    mv "$OWNER.new" "$OWNER"
}
case "$KEY" in
    RESET_AA)
        drop_lines GAL_SECONDARY_DPI GAL_SECONDARY_INSETS CLUSTERMAP_AA_TOP CLUSTERMAP_AA_BOTTOM \
            CLUSTERMAP_AA_LEFT CLUSTERMAP_AA_RIGHT ;;
    RESET_CARPLAY)
        drop_lines CLUSTERMAP_CARPLAY_SCALE CLUSTERMAP_CARPLAY_FRAME_SCALE CLUSTERMAP_CARPLAY_INSETS \
            CLUSTERMAP_CARPLAY_INSETS_PX CLUSTERMAP_CARPLAY_TOP CLUSTERMAP_CARPLAY_BOTTOM \
            CLUSTERMAP_CARPLAY_LEFT CLUSTERMAP_CARPLAY_RIGHT ;;
    *) conf_line "$OWNER" "$KEY" "$VAL" ;;
esac || failed "Could not write the settings. Nothing changed."
sync
# The installer only ever adds NavActiveIgnore; off takes out the one it added.
LSD_DIR=/mnt/app/eso/hmi/lsd
if [ "$KEY=$VAL" = CLUSTERMAP_ADD_NAVIGNORE=0 ] && [ -f $LSD_DIR/.aacluster_navignore_added ]; then
    if [ -d /mnt/app/carplaymaps ]; then failed "Kept: CarPlay Maps VC needs it too."; fi
    sh "$PKG/lsd_jar.sh" remove NavActiveIgnore.jar > $OUT 2>&1 || failed "Could not take it out: `tail -1 $OUT`"
    app_rw
    rm -f $LSD_DIR/.aacluster_navignore_added $LSD_DIR/jars/NavActiveIgnore.jar $LSD_DIR/jars_off/NavActiveIgnore.jar
    sync
fi
# The same for the arrows jar this package added: the installer alone would park
# it as if it were the owner's own, and the uninstall would put it back.
if [ "$KEY=$VAL" = CLUSTERMAP_KEEP_ARROWS=0 ] && [ -f $LSD_DIR/.aacluster_tbt_added ]; then
    sh "$PKG/turn_by_turn.sh" uninstall > $OUT 2>&1 || failed "Could not take it out: `tail -1 $OUT`"
    # A jar the owner had stays (put back just now, or parked by an older
    # install that kept no copy); only one that is certainly ours goes.
    if [ ! -f $LSD_DIR/.aacluster_tbt_removed ] && [ ! -f $LSD_DIR/jars/VCAndroidAuto.jar.before_update ]; then
        app_rw
        rm -f $LSD_DIR/jars/VCAndroidAuto.jar $LSD_DIR/jars_off/VCAndroidAuto.jar
        sync
    fi
fi
# To a file, not to the page: if the page stops waiting, the installer goes on
# to its end instead of dying on a closed pipe half way.
CLUSTERMAP_ON_UNIT=1 sh "$PKG/enable_hook.sh" > $OUT 2>&1
RC=$?
WHY=
if [ $RC -ne 0 ]; then
    WHY=`grep -v '^[ 	]*$' $OUT | tail -1`
elif [ "$KEY=$VAL" = CLUSTERMAP_CARPLAY=1 ] && ! grep libcarplay_cluster.so "$CONFIG" >/dev/null 2>&1; then
    WHY=`sed -n 's/^CarPlay map: not installed, //p' $OUT | tail -1`
    WHY="The CarPlay map was not installed: $WHY"
elif [ "$KEY" != RESET_AA ] && [ "$KEY" != RESET_CARPLAY ] && [ "`now $KEY`" != "$VAL" ]; then
    WHY="The installer did not keep $KEY=$VAL."
fi
if [ -n "$WHY" ]; then
    put_back
    CLUSTERMAP_ON_UNIT=1 sh "$PKG/enable_hook.sh" > $OUT.back 2>&1 ||
        refuse "Not changed, and putting the last settings back failed: install from the card. $WHY"
    refuse "$WHY"
fi
case "$KEY" in
    RESET_AA) echo "Back to this car's tested values. Reconnect the phone to use them." ;;
    RESET_CARPLAY) echo "Back to this car's tested values. Restart the unit to use them." ;;
    *) echo "Saved. Restart the unit to use it." ;;
esac
exit 0
