#!/bin/sh

# A non-interactive shell -- ssh "host command", or anything not started
# from a login shell -- does not inherit the firmware's PATH, so dirname,
# wc, grep and the unit's own binaries are simply absent and this script
# fails in confusing ways partway through. Set it before any external
# command runs, including the dirname below.
PATH=/proc/boot:/bin:/usr/bin:/usr/sbin:/sbin:/mnt/app/armle/bin:/mnt/app/armle/sbin:/mnt/app/armle/usr/bin:/mnt/app/armle/usr/sbin:$PATH
export PATH

# Install the preload environment into the supervisor-owned GAL child.
# This script never launches a second GAL process.

set -eu

CARD_ROOT=`cd "\`dirname "$0"\`" && pwd`
SYSTEM_MOUNT=/mnt/system
TARGET_CONFIG=$SYSTEM_MOUNT/etc/eso/production/smartphone_integrator.json
PERSISTENT_BACKUP=$TARGET_CONFIG.gal-dualscreen.original
JSONLINT=/mnt/app/eso/bin/jsonlint
# Match the QNX login/startup loader path. In particular, libiplcommon.so,
# libosal.so, and libutil.so are supplied by /lib, not /mnt/app/eso/lib.
VALIDATOR_LD_LIBRARY_PATH=/proc/boot:/lib:/lib/dll:/usr/lib:/mnt/app/root/lib-target:/mnt/app/usr/lib:/mnt/app/armle/lib:/mnt/app/armle/lib/dll:/mnt/app/armle/usr/lib:/eso/lib:/mnt/app/eso/lib
BACKUP_DIR="$CARD_ROOT/backups"
ORIGINAL="$BACKUP_DIR/smartphone_integrator.json.original"
LOG_DIR="$CARD_ROOT/logs"
# CLUSTERMAP_ON_UNIT=1: run from the unit's own copy of this package
# (gal_dualscreen/pkg, below) by scripts/apply_setting.sh, for a setting
# changed on the settings page. No card: the working files go to /tmp (plain
# files only, it has no folders and no rename), and the settings are the last
# card's with every saved choice on top.
ON_UNIT=${CLUSTERMAP_ON_UNIT:-0}
if [ "$ON_UNIT" = 1 ]; then
    BACKUP_DIR=/tmp
    ORIGINAL=/tmp/smartphone_integrator.json.original
    LOG_DIR=/tmp
fi
DPI=140
DEBUG=0
SECOND_SINK=1
INJECT_META=1
AAP_MINOR=
CLUSTER_INPUT=1
OUTPUT=withhold
DISPLAYABLE=
LOG_PATH_REQUESTED=
STREAM=1
SYSTEM_WRITABLE=0
SYSTEM_TEMP=
KEEP_TBT=0
KEEP_NAVIGNORE=0
CARPLAY=1
# The CarPlay map: harman-f's cluster-stream hook (in libcarplay_cluster.so)
# patches functions of this exact CarPlay library, so it is installed only on
# a unit whose libairplay.so has this size (SHA-256 193a4fd9...46b5 on MU1440
# and MU1367). The hook also checks the function prologues itself and leaves
# CarPlay stock on a mismatch.
# Resolved below over the same folders the collector uses: a unit that keeps
# it only at /eso/lib would otherwise be reported as having no CarPlay at all.
AIRPLAY_LIB=/mnt/app/eso/lib/libairplay.so
AIRPLAY_SIZE=703688
# 694088: the build on the Audi A6/A7 C7.5 (K3663) and US P3662, car-tested
# on three A7s and a US Golf with CLUSTERMAP_CARPLAY_TRIAL before it was
# accepted here (#68, #10).
AIRPLAY_SIZE_2=694088
PROFILES=$CARD_ROOT/profiles.conf
CARPLAY_PRELOAD=/mnt/app/eso/lib/gal_dualscreen/libcarplay_cluster.so
CARPLAY_OK=0

# The preload target lives on the internal /mnt/app partition instead of the
# SD card. The SD card mounts read-only again on every fresh boot unless
# something remounts it before GAL starts; unlike the hook's own log path,
# there is no automatic fallback for a missing LD_PRELOAD target -- the
# dynamic linker just silently proceeds without it, so if the SD card is not
# yet mounted at the exact moment smartphone_integrator launches GAL, the
# hook never loads at all, with no error anywhere. See lib_app_mount.sh
# (shared with disable_hook.sh) for the path constants and why /eso/lib
# was chosen over /navigation.
if [ -f "$CARD_ROOT/scripts/lib_app_mount.sh" ]; then
    . "$CARD_ROOT/scripts/lib_app_mount.sh"
elif [ -f "$CARD_ROOT/lib_app_mount.sh" ]; then
    . "$CARD_ROOT/lib_app_mount.sh"
else
    echo "ERROR: lib_app_mount.sh not found in $CARD_ROOT" >&2
    exit 1
fi

if [ ! -r "$CARD_ROOT/scripts/lib_unit.sh" ] || [ ! -r "$PROFILES" ] || \
   [ ! -r "$CARD_ROOT/scripts/lib_cluster_frame.sh" ] || [ ! -r "$CARD_ROOT/scripts/lib_carplay_view.sh" ]; then
    echo "ERROR: scripts/lib_unit.sh, lib_cluster_frame.sh, lib_carplay_view.sh or profiles.conf not found in $CARD_ROOT" >&2
    exit 1
fi
. "$CARD_ROOT/scripts/lib_unit.sh"
. "$CARD_ROOT/scripts/lib_cluster_frame.sh"
. "$CARD_ROOT/scripts/lib_carplay_view.sh"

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

# Size of a file in bytes, or nothing when it is not there. "wc -c < file
# 2>/dev/null" still lets the shell print "cannot open" for a missing file
# (#100, #115 read it as a failed install), and under set -e a failing
# command in an assignment ends the script, so this always returns 0.
file_size()
{
    if [ -r "$1" ]; then wc -c < "$1" | sed 's/ //g'; fi
    return 0
}

usage()
{
    echo "Usage: $0 [--dpi NUMBER] [--debug|--no-debug]   (debug logging is off unless --debug)"
    echo "          [--no-second-sink] [--no-inject-meta] [--aap-minor N]"
    echo "          [--cluster-input]"
    echo "          [--output MODE] [--displayable N] [--log PATH]"
    echo
    echo "  Most settings come from a config FILE, which has no entry limit:"
    echo "  ClusterMap/gal_dualscreen.conf on the SD card, copied to the unit"
    echo "  by this script. Options given here are injected into the"
    echo "  environment and override the file."
    echo
    echo "  --keep-turn-by-turn  leave adi961's VCAndroidAuto.jar loaded. By"
    echo "                    default the installer removes its start-up line,"
    echo "                    because the cluster map fails when a route starts"
    echo "                    while that jar is active."
    echo "  --no-navignore    do not add the NavActiveIgnore patch when it is missing"
    echo "  --no-carplay      install the Android Auto map only, not the CarPlay map"
    echo "  --no-second-sink  register no second video service"
    echo "  --no-inject-meta  write no display_id/display_type fields"
    echo
    echo "  Bisect switches for the SERVICE_DISCOVERY_MISSING result: the"
    echo "  phone stopped answering discovery when the hook did BOTH. Run"
    echo "  each alone to find which the phone objects to."
    echo
    echo "  --aap-minor N     advertise AAP 1.N instead of the stock 1.2."
    echo "                    DHU negotiates 1.7 and gets a working cluster."
    echo "                    Risky: claims protocol this receiver does not"
    echo "                    implement. Verify Android Auto still works."
    echo
    echo "  --cluster-input   also advertise an InputSourceService for the"
    echo "                    cluster (display id 1). Proven necessary in a"
    echo "                    DHU subtractive test: removing it from a"
    echo "                    working two-display session stops the phone"
    echo "                    responding. Pair this with --aap-minor 7."
    echo
    echo "  --output MODE     what to do with the secondary sink's video:"
    echo "                      gal       forward to GAL. Reconfigures the one"
    echo "                                shared renderer and blanks the main"
    echo "                                screen. Stock path."
    echo "                      withhold  do not forward, do not decode. Frames"
    echo "                                still arrive and are counted; main"
    echo "                                screen untouched."
    echo "                      own       decode the frames ourselves into a"
    echo "                                private NvSS instance on the cluster"
    echo "                                displayable. Main screen untouched."
    echo "                      own-ack   NOT currently available for the"
    echo "                                secondary sink -- falls back to own."
    echo "                                (as own, but GAL is still told playback"
    echo "                                started, with the handler's renderer"
    echo "                                job stubbed out via a private vtable."
    echo "                    Default gal. Use own."
    echo "  --log PATH        write the hook log here. Omitted by default so"
    echo "                    the environment array stays short; the hook then"
    echo "                    uses its built-in path and falls back to"
    echo "                    /tmp/gal_dualscreen.log, which the status scripts"
    echo "                    search for anyway."
    echo "  --displayable N   cluster displayable to decode onto. Default 3;"
    echo "                    33 is the stock Kombi map window, already 800x480"
    echo "                    and already routed to the cluster by context 70."
    echo "  --no-secondary-render  alias for --output withhold. Do not forward"
    echo "                    playbackStart to GAL. GAL owns one renderer, so"
    echo "                    forwarding it blanks the main screen; withholding"
    echo "                    keeps the main screen and still counts frames."
    echo
    echo "  The cluster map window's size is read from the display manager at"
    echo "  install time. Where it is not 800x480, the phone is asked to leave"
    echo "  margins so its map has that shape, and the player fills the window."
}

while [ $# -gt 0 ]; do
    case "$1" in
        --dpi)
            [ $# -ge 2 ] || { usage >&2; exit 2; }
            DPI=$2
            shift 2
            ;;
        --aap-minor)
            [ $# -ge 2 ] || { usage >&2; exit 2; }
            AAP_MINOR=$2
            case "$AAP_MINOR" in ''|*[!0-9]*) echo "--aap-minor needs a number" >&2; exit 2 ;; esac
            shift 2
            ;;
        --cluster-input) CLUSTER_INPUT=1; shift ;;
        --no-cluster-input) CLUSTER_INPUT=0; shift ;;
        --output)
            [ $# -ge 2 ] || { usage >&2; exit 2; }
            OUTPUT="$2"
            case "$OUTPUT" in
                own-ack)
                    # Accepted rather than rejected, because the hook falls
                    # back safely and the mode becomes real once the
                    # secondary gets a proper CVideoSinkCallbackHandler.
                    # But it must not look like it is doing something.
                    echo "NOTE: own-ack is not available for the secondary sink." >&2
                    echo "      This hook writes a CVideoSinkImpl into sink+0x38, so" >&2
                    echo "      playbackStart there dispatches to that class's slot 6" >&2
                    echo "      (ackFrames), not the callback handler's playbackStart" >&2
                    echo "      that own-ack stubs. The hook will refuse the patch and" >&2
                    echo "      run as 'own'. Use --output own." >&2
                    ;;
                own)
                    # The mode's SHAPE is right -- withhold from GAL,
                    # decode ourselves, ack ourselves -- but its decoder
                    # is NvSS, and the car proved on 2026-08-22 that a
                    # second NvSS stream cannot render: it dies at
                    # NvMediaVideoMixerBindOutput because GAL owns the
                    # only physical output. Accepted rather than rejected,
                    # because it becomes correct the moment the decoder is
                    # rebuilt on NvMedia + a KD stream, and the frame
                    # extraction and acking underneath it are already
                    # right. But nobody should spend a boot on it unaware.
                    echo "NOTE: --output own cannot display anything yet." >&2
                    echo "      Its decoder is NvSS, and a second NvSS stream cannot" >&2
                    echo "      render on this unit -- it fails at" >&2
                    echo "      NvMediaVideoMixerBindOutput because GAL owns the only" >&2
                    echo "      physical output. See the NvSS experiment in README.md." >&2
                    echo "      Expect own.open to succeed, a few own.decode lines, then" >&2
                    echo "      nothing on the cluster. The useful on-car test right now" >&2
                    echo "      is ./nvmedia_probe, which needs no install and no reboot." >&2
                    ;;
                gal|withhold) ;;
                *) echo "--output must be gal, withhold, own or own-ack" >&2; exit 2 ;;
            esac
            shift 2 ;;
        --log)
            [ $# -ge 2 ] || { usage >&2; exit 2; }
            HOOK_LOG_PATH="$2"; LOG_PATH_REQUESTED=1
            shift 2 ;;
        --displayable)
            [ $# -ge 2 ] || { usage >&2; exit 2; }
            DISPLAYABLE="$2"
            case "$DISPLAYABLE" in ''|*[!0-9]*) echo "--displayable needs a number" >&2; exit 2 ;; esac
            shift 2 ;;
        --stream) STREAM=1; shift ;;
        --no-stream) STREAM=0; shift ;;
        # Documented as "alias for --output withhold", and now implemented as
        # exactly that. It used to emit GAL_DUALSCREEN_SECONDARY_RENDER=0, a key
        # the hook stopped reading when the NvSS/own-render paths were removed --
        # so the flag spent one of the ~10 environment slots to say nothing.
        --no-secondary-render) OUTPUT=withhold; shift ;;
        --no-second-sink) SECOND_SINK=0; shift ;;
        --no-inject-meta) INJECT_META=0; shift ;;
        --debug) DEBUG=1; shift ;;
        --no-debug) DEBUG=0; shift ;;
        --keep-turn-by-turn) KEEP_TBT=1; shift ;;
        --no-navignore) KEEP_NAVIGNORE=1; shift ;;
        --no-carplay) CARPLAY=0; shift ;;
        -h|--help) usage; exit 0 ;;
        *) echo "Unknown option: $1" >&2; usage >&2; exit 2 ;;
    esac
done

case "$DPI" in
    ''|*[!0-9]*) echo "DPI must be a positive integer" >&2; exit 2 ;;
esac
[ "$DPI" -gt 0 ] || { echo "DPI must be greater than zero" >&2; exit 2; }
[ -r "$CARD_ROOT/libgal_hook.so" ] || {
    echo "Missing $CARD_ROOT/libgal_hook.so" >&2
    exit 1
}
[ -r "$TARGET_CONFIG" ] || {
    echo "Missing persistent supervisor config: $TARGET_CONFIG" >&2
    exit 1
}
[ -x "$JSONLINT" ] || {
    echo "Required firmware validator is missing: $JSONLINT" >&2
    exit 1
}
LD_LIBRARY_PATH="$VALIDATOR_LD_LIBRARY_PATH" "$JSONLINT" --file "$TARGET_CONFIG" || {
    echo "jsonlint could not validate the existing persistent supervisor config" >&2
    echo "No file has been modified" >&2
    exit 1
}

# On the unit both are /tmp, a link to shared memory: mkdir -p fails there with
# "File exists" (car, 2026-12-24), so only a folder that is missing is made.
{ [ -d "$BACKUP_DIR" ] || mkdir -p "$BACKUP_DIR"; } && { [ -d "$LOG_DIR" ] || mkdir -p "$LOG_DIR"; } || {
    echo "Cannot create $BACKUP_DIR / $LOG_DIR under $CARD_ROOT" >&2
    exit 1
}
# mkdir -p SUCCEEDS on an already-existing directory even when the
# filesystem is mounted read-only, so it cannot detect the SD card's
# default state after a power cycle. Relying on it meant the install got
# as far as staging the preload, then failed on the first real write with
# "cannot create ...: Read-only file system" and reported the misleading
# "Could not locate children.gal.envs" -- pointing at the config's
# structure rather than at the mount. Probe with an actual write, which
# is the thing that has to work, and fail here with the real reason.
WRITE_PROBE="$LOG_DIR/.write_probe.$$"
if ! : > "$WRITE_PROBE" 2>/dev/null; then
    echo "Cannot write $CARD_ROOT -- it is mounted read-only." >&2
    echo "The SD card returns to read-only on every boot; run this first:" >&2
    echo "    mount -uw $CARD_ROOT" >&2
    exit 1
fi
rm -f "$WRITE_PROBE"

# Before anything on the unit is written (#66): both of the unit's partitions
# take a real write, there is room on them and on the card, and the untouched
# supervisor config is saved on the card and on the unit. v1.2.0 saved it only
# just before changing the config, so an install that stopped earlier (a full
# /mnt/app) left no backup, and the uninstall then refused to run.
not_changed()
{
    echo "$1" >&2
    echo "Nothing on the unit was changed." >&2
    exit 1
}
# Bytes the install puts on /mnt/app, less what it replaces there, plus the
# largest file twice (it is staged beside the old one) and 1 MB to spare.
APP_SIZES=
for F in "$CARD_ROOT/libgal_hook.so":"$PRELOAD_WRITE_DIR/libgal_hook.so" \
         "$CARD_ROOT/stream-player":"$APP_MOUNT/navigation/stream-player" \
         "$CARD_ROOT/lib/libdmdt_flush.so":"$PRELOAD_WRITE_DIR/libdmdt_flush.so" \
         "$CARD_ROOT/lib/libdmdt_flush.so":"$APP_MOUNT/eso/lib/libdmdt_flush.so" \
         "$CARD_ROOT/carplay/libcarplay_cluster.so":"$PRELOAD_WRITE_DIR/libcarplay_cluster.so" \
         "$CARD_ROOT/carplay/carplay_cluster.sh":"$PRELOAD_WRITE_DIR/carplay_cluster.sh" \
         "$CARD_ROOT/carplay/carplay_cover":"$PRELOAD_WRITE_DIR/carplay_cover" \
         "$CARD_ROOT/gal_dualscreen.conf":"$PRELOAD_WRITE_DIR/gal_dualscreen.conf" \
         "$PROFILES":"$PRELOAD_WRITE_DIR/profiles.conf" \
         "$APP_MOUNT/eso/hmi/lsd/lsd.sh":"" ; do
    APP_SIZES="$APP_SIZES `file_size "${F%%:*}"`:`file_size "${F#*:}"`"
done
for F in "$CARD_ROOT"/carplay/*.jar "$CARD_ROOT"/thirdparty/*/*.jar; do
    [ -r "$F" ] || continue
    APP_SIZES="$APP_SIZES `file_size "$F"`:`file_size "$APP_MOUNT/eso/hmi/lsd/jars/${F##*/}"`"
done
# The unit's own copy of this package (UNIT_PKG, below), for the settings page.
UNIT_PKG="$PRELOAD_WRITE_DIR/pkg"
unit_pkg_files()
{
    ( cd "$CARD_ROOT" && for F in enable_hook.sh lsd_jar.sh turn_by_turn.sh profiles.conf profile_check \
          libgal_hook.so stream-player lib/* carplay/* thirdparty/* scripts/*; do
        if [ -f "$F" ]; then echo "$F"; fi
    done )
}
if [ "$ON_UNIT" != 1 ]; then
    for F in `unit_pkg_files`; do
        APP_SIZES="$APP_SIZES `file_size "$CARD_ROOT/$F"`:`file_size "$UNIT_PKG/$F"`"
    done
fi
APP_NEED_KB=`echo "$APP_SIZES" | awk '{ for (i = 1; i <= NF; i++) { split($i, f, ":"); n += f[1]; o += f[2]; if (f[1] + 0 > m) m = f[1] + 0 } }
    END { d = n - o; if (d < 0) d = 0; print int((d + m) / 1024 + 1024) }'`
SYS_NEED_KB=`file_size "$TARGET_CONFIG" | awk '{ print int(($1 / 1024 + 1) * 3 + 64) }'`
CARD_MOUNT=${CARD_ROOT%/*}
APP_FREE=`free_kb "$APP_MOUNT"`
SYS_FREE=`free_kb "$SYSTEM_MOUNT"`
CARD_FREE=`free_kb "$CARD_MOUNT"`
if [ -n "$APP_FREE$SYS_FREE$CARD_FREE" ]; then
    echo "Free space: $APP_MOUNT ${APP_FREE:-?} KB (needs $APP_NEED_KB), $SYSTEM_MOUNT ${SYS_FREE:-?} KB (needs $SYS_NEED_KB), card ${CARD_FREE:-?} KB"
else
    echo "Free space: not known (no df on this unit); every copy is checked instead."
fi
if [ -n "$APP_FREE" ] && [ "$APP_FREE" -lt "$APP_NEED_KB" ]; then
    not_changed "Not enough room on $APP_MOUNT: $APP_FREE KB free, about $APP_NEED_KB KB needed."
fi
if [ -n "$SYS_FREE" ] && [ "$SYS_FREE" -lt "$SYS_NEED_KB" ]; then
    not_changed "Not enough room on $SYSTEM_MOUNT: $SYS_FREE KB free, about $SYS_NEED_KB KB needed."
fi
if [ -n "$CARD_FREE" ] && [ "$CARD_FREE" -lt 4096 ]; then
    not_changed "Not enough room on the SD card: $CARD_FREE KB free, 4096 KB needed for logs and backups."
fi
# A real write on both partitions; a remount can succeed on one that still
# refuses writes.
mount -uw "$APP_MOUNT" 2>/dev/null || not_changed "Cannot remount $APP_MOUNT read-write."
APP_WRITABLE=1
can_write "$APP_MOUNT/eso/lib" || not_changed "$APP_MOUNT does not take a write (read-only or full)."
mount -ur "$APP_MOUNT" 2>/dev/null || true
APP_WRITABLE=0
mount -uw "$SYSTEM_MOUNT" 2>/dev/null || not_changed "Cannot remount $SYSTEM_MOUNT read-write."
SYSTEM_WRITABLE=1
can_write "${TARGET_CONFIG%/*}" || not_changed "$SYSTEM_MOUNT does not take a write (read-only or full)."

TARGET_IS_HOOKED=0
if grep -q 'libgal_hook.so' "$TARGET_CONFIG" 2>/dev/null; then
    TARGET_IS_HOOKED=1
fi

# The untouched supervisor config. The unit's own copy (beside the target) is
# the truth; the card's copy is refreshed from the unit at every install,
# because a card can have been in another car, or the unit's firmware can
# have been updated since the card's copy was made. Rebuilding a repeat
# install from a stale card copy would write another unit's config here.
# Never label an already-injected file as the original.
PERSISTENT_OK=0
if [ -r "$PERSISTENT_BACKUP" ] && ! grep -q 'libgal_hook.so' "$PERSISTENT_BACKUP" 2>/dev/null &&
   ! grep -q 'libcarplay_cluster.so' "$PERSISTENT_BACKUP" 2>/dev/null; then
    PERSISTENT_OK=1
fi
if [ "$TARGET_IS_HOOKED" -eq 0 ] && ! grep -q 'libcarplay_cluster.so' "$TARGET_CONFIG" 2>/dev/null; then
    cp "$TARGET_CONFIG" "$ORIGINAL" || not_changed "Could not save $ORIGINAL on the card."
    echo "Saved untouched supervisor config: $ORIGINAL"
elif [ "$PERSISTENT_OK" -eq 1 ]; then
    cp "$PERSISTENT_BACKUP" "$ORIGINAL" || not_changed "Could not save $ORIGINAL on the card."
    echo "Saved untouched supervisor config (from the unit's own copy): $ORIGINAL"
elif [ -r "$ORIGINAL" ]; then
    echo "NOTE: the unit has no untouched copy of its supervisor config; using the card's: $ORIGINAL"
else
    echo "Active config is already injected and no untouched backup is available" >&2
    not_changed "Refusing to overwrite or mislabel the original firmware config."
fi

if grep -q 'libgal_hook.so' "$ORIGINAL" 2>/dev/null; then
    not_changed "SD recovery copy is not untouched: $ORIGINAL"
fi
LD_LIBRARY_PATH="$VALIDATOR_LD_LIBRARY_PATH" "$JSONLINT" --file "$ORIGINAL" || {
    not_changed "SD recovery copy failed jsonlint: $ORIGINAL"
}


# The unit's own copy, beside the config: written now, before anything else,
# and again each time the config is untouched, so a firmware update or another
# unit's stale copy never survives here. Uninstall restores from this file.
if [ "$PERSISTENT_OK" -eq 0 ] || [ "$TARGET_IS_HOOKED" -eq 0 ]; then
    if ! cp "$ORIGINAL" "$PERSISTENT_BACKUP.new" 2>/dev/null ||
       [ "`file_size "$PERSISTENT_BACKUP.new"`" != "`file_size "$ORIGINAL"`" ] ||
       ! mv "$PERSISTENT_BACKUP.new" "$PERSISTENT_BACKUP" 2>/dev/null; then
        rm -f "$PERSISTENT_BACKUP.new" 2>/dev/null
        not_changed "Could not save the unit's recovery copy: $PERSISTENT_BACKUP"
    fi
fi
sync
mount -ur "$SYSTEM_MOUNT" 2>/dev/null || true
SYSTEM_WRITABLE=0
echo "Saved before any change: $ORIGINAL and $PERSISTENT_BACKUP"

# Stage the preload target on the internal partition before touching the
# persistent supervisor config at all: if this fails, nothing has been
# modified yet, matching the fail-closed pattern used throughout this
# script. Always copy fresh rather than trusting an existing copy, so an
# updated libgal_hook.so on the SD card is never silently ignored.
#
# On a repeat install, PRELOAD_SO_REAL is not a fresh file -- it is the
# exact path the live LD_PRELOAD alias already resolves to, in active use
# by whatever GAL session is currently running. Stage to a temp name in
# the same directory, verify it, and only then atomically rename it onto
# the live path -- the same stage-then-atomic-rename shape used for
# TARGET_CONFIG below -- so an interrupted or partial copy (disk full,
# power loss mid-write) can never leave that live, already-relied-upon
# file half-written. A direct cp onto the live path could.
mount -uw "$APP_MOUNT" 2>/dev/null || {
    echo "Cannot remount $APP_MOUNT read-write" >&2
    exit 1
}
APP_WRITABLE=1
mkdir -p "$PRELOAD_WRITE_DIR" || {
    echo "Cannot create $PRELOAD_WRITE_DIR" >&2
    exit 1
}
# Belt-and-braces alongside the file-level chmod below: mkdir -p honors
# umask for the directory's own mode bits, and this directory needs to
# stay traversable regardless of the invoking shell's umask.
chmod 755 "$PRELOAD_WRITE_DIR" 2>/dev/null || true
PRELOAD_SO_TEMP="$PRELOAD_WRITE_DIR/libgal_hook.so.new.$$"
cp "$CARD_ROOT/libgal_hook.so" "$PRELOAD_SO_TEMP" || {
    rm -f "$PRELOAD_SO_TEMP"
    echo "Could not stage libgal_hook.so to $PRELOAD_SO_TEMP" >&2
    exit 1
}
chmod 755 "$PRELOAD_SO_TEMP" 2>/dev/null || true
# Byte-for-byte where available: a same-size but corrupted copy would pass
# a size-only check. This unit's firmware image ships neither cmp nor
# diff at all -- confirmed against the full extracted firmware tree, not
# just a PATH gap on this shell -- so probe for cmp and fall back to the
# size-only comparison this project used before cmp was assumed available,
# rather than hard-failing every install on a tool this target never had.
if command -v cmp >/dev/null 2>&1; then
    cmp -s "$CARD_ROOT/libgal_hook.so" "$PRELOAD_SO_TEMP" || {
        rm -f "$PRELOAD_SO_TEMP"
        echo "Staged libgal_hook.so does not match $CARD_ROOT/libgal_hook.so" >&2
        exit 1
    }
else
    SRC_SIZE=`wc -c < "$CARD_ROOT/libgal_hook.so"` || {
        rm -f "$PRELOAD_SO_TEMP"
        echo "Could not read size of $CARD_ROOT/libgal_hook.so" >&2
        exit 1
    }
    DST_SIZE=`wc -c < "$PRELOAD_SO_TEMP"` || {
        rm -f "$PRELOAD_SO_TEMP"
        echo "Could not read size of staged $PRELOAD_SO_TEMP" >&2
        exit 1
    }
    [ "$SRC_SIZE" -eq "$DST_SIZE" ] || {
        rm -f "$PRELOAD_SO_TEMP"
        echo "Staged libgal_hook.so size ($DST_SIZE) does not match $CARD_ROOT/libgal_hook.so ($SRC_SIZE)" >&2
        exit 1
    }
    echo "Note: cmp is not available on this unit; verified staged copy by size only."
fi
mv "$PRELOAD_SO_TEMP" "$PRELOAD_SO_REAL" || {
    rm -f "$PRELOAD_SO_TEMP"
    echo "Could not atomically install $PRELOAD_SO_REAL" >&2
    exit 1
}
# Confirm the short /eso alias actually resolves to what was just written,
# not just that the write under /mnt/app/eso succeeded -- catches a wrong
# assumption about the /eso alias before it ever reaches the persistent
# config, rather than silently deploying a dead LD_PRELOAD path.
[ -r "$PRELOAD_SO_ALIAS" ] || {
    echo "$PRELOAD_SO_ALIAS is not readable through the short alias path" >&2
    echo "Wrote to $PRELOAD_WRITE_DIR but /eso does not resolve to it as expected" >&2
    exit 1
}
# Install libdmdt_flush.so interposer to PRELOAD_WRITE_DIR and /mnt/app/eso/lib
if [ -r "$CARD_ROOT/lib/libdmdt_flush.so" ]; then
    # Not needed for the map, so a failure is not fatal, but it is reported:
    # v1.2.0 hid these, and the next copy then failed on a full /mnt/app (#66).
    DMDT_OK=1
    for DMDT_DST in "$PRELOAD_WRITE_DIR/libdmdt_flush.so" "$APP_MOUNT/eso/lib/libdmdt_flush.so"; do
        if cp "$CARD_ROOT/lib/libdmdt_flush.so" "$DMDT_DST" 2>/dev/null &&
           [ "`file_size "$DMDT_DST"`" = "`file_size "$CARD_ROOT/lib/libdmdt_flush.so"`" ]; then
            chmod 755 "$DMDT_DST" 2>/dev/null || true
        else
            echo "WARNING: could not copy libdmdt_flush.so to $DMDT_DST" >&2
            DMDT_OK=0
        fi
    done
    if [ "$DMDT_OK" -eq 1 ]; then
        echo "Installed dmdt flush interposer to: $PRELOAD_WRITE_DIR/libdmdt_flush.so"
    fi
fi

# The profiles the hook matches gal against, and the script the player runs
# when the cockpit's map window is not the size in the settings.
cp "$PROFILES" "$PRELOAD_WRITE_DIR/profiles.conf" && chmod 644 "$PRELOAD_WRITE_DIR/profiles.conf" || {
    echo "Could not copy profiles.conf to $PRELOAD_WRITE_DIR" >&2
    exit 1
}
cp "$CARD_ROOT/scripts/window_fix.sh" "$PRELOAD_WRITE_DIR/window_fix.sh" 2>/dev/null || true
chmod 755 "$PRELOAD_WRITE_DIR/window_fix.sh" 2>/dev/null || true
cp "$CARD_ROOT/scripts/lib_cluster_frame.sh" "$PRELOAD_WRITE_DIR/lib_cluster_frame.sh" 2>/dev/null || true
chmod 644 "$PRELOAD_WRITE_DIR/lib_cluster_frame.sh" 2>/dev/null || true
# The settings page runs these from the unit, card or not: the picture choice
# (full_frame.sh as its writer, with the two libraries it sources) and
# "Restart the cluster map now". The uninstaller removes this whole folder.
for f in full_frame.sh lib_app_mount.sh soft_restart.sh; do
    cp "$CARD_ROOT/scripts/$f" "$PRELOAD_WRITE_DIR/$f" 2>/dev/null && chmod 755 "$PRELOAD_WRITE_DIR/$f" 2>/dev/null || true
done

TRAIN=unknown
for f in /net/rcc/dev/shmem/version.txt /dev/shmem/version.txt; do
    if [ -r "$f" ]; then
        TRAIN=`grep "Current train" "$f" | sed 's/Current train = //' | sed -e 's|["'"'"']||g' | sed 's/\r//'`
        break
    fi
done

# The settings owners have tested, by make (profiles.conf): read here, before
# the settings copy, which needs the make's "auto" values; used again below.
unit_make "$PROFILES" "$TRAIN" || :

# Internal copy of the settings file: the hook reads the SD card first and
# falls back to this one, so the tuned values still apply without the card.
# Every setting below is read from this copy, which is written without the
# carriage returns a Windows editor adds: with them none of the installer's
# own readers matched a line, while the hook (which strips them) still did,
# so a CRLF file was half-applied without a word.
#
# The owner's own lines from the last install are put back where this card
# still has the shipped default (scripts/lib_keep_settings.sh), with one
# exception: on the SAME package as the last install, a setting whose line
# on the card has changed since that install is the owner's edit and is used
# as it is, also when the edit was putting it back to the shipped value
# (#19: FRAME_SCALE commented out on the card, yet 135 came back each time).
CONF_COPY="$PRELOAD_WRITE_DIR/gal_dualscreen.conf"
OWNER_SAVED="$PRELOAD_WRITE_DIR/gal_dualscreen.owner.conf"
CARD_LAST="$PRELOAD_WRITE_DIR/gal_dualscreen.card.conf"
CONF_DEFAULT="$CARD_ROOT/scripts/gal_dualscreen.default.conf"
PKG_SAVED="$PRELOAD_WRITE_DIR/package_version.txt"
PKG_NOW=`head -1 "$CARD_ROOT/scripts/package_version.txt" 2>/dev/null || :`
PKG_LAST=`head -1 "$PKG_SAVED" 2>/dev/null || :`
CARD_SAVED_NEW=
CARD_CONF="$CARD_ROOT/gal_dualscreen.conf"
if [ "$ON_UNIT" = 1 ]; then
    CARD_CONF="$CARD_LAST"
    if [ ! -r "$CARD_CONF" ]; then CARD_CONF="$CONF_DEFAULT"; fi
fi
if [ -r "$CARD_CONF" ]; then
    if awk '{ sub(/\r$/, ""); print }' "$CARD_CONF" > "$CONF_COPY.card" 2>/dev/null &&
       [ -s "$CONF_COPY.card" ]; then
        :
    else
        cp "$CARD_CONF" "$CONF_COPY.card" 2>/dev/null || true
    fi
    KEEP_SETTINGS=`sed -n 's/^CLUSTERMAP_KEEP_SETTINGS=\([01]\)[ 	]*$/\1/p' "$CONF_COPY.card" 2>/dev/null | tail -1`
    KEEP_FROM=
    KEEP_BASE="$CONF_DEFAULT"
    if [ "$ON_UNIT" = 1 ]; then
        # Every saved choice counts, also over a line the card had changed:
        # it is newer than the card.
        KEEP_SETTINGS=1
        KEEP_BASE=/tmp/clustermap_keep_base.conf
        if [ ! -r "$CARD_ROOT/scripts/lib_keep_settings.sh" ] || ! cp "$CONF_COPY.card" "$KEEP_BASE" 2>/dev/null; then
            echo "Could not read the saved settings; nothing was applied." >&2
            exit 1
        fi
        . "$CARD_ROOT/scripts/lib_keep_settings.sh"
        if [ -r "$OWNER_SAVED" ]; then
            cp "$OWNER_SAVED" /tmp/clustermap_owner_prev.conf 2>/dev/null && KEEP_FROM=saved || :
        fi
    elif [ "$KEEP_SETTINGS" != 0 ] && [ -r "$CONF_DEFAULT" ] && [ -r "$CARD_ROOT/scripts/lib_keep_settings.sh" ] &&
       [ -r "$OWNER_SAVED" ]; then
        . "$CARD_ROOT/scripts/lib_keep_settings.sh"
        if [ -n "$PKG_NOW" ] && [ "$PKG_NOW" = "$PKG_LAST" ] && [ -r "$CARD_LAST" ]; then
            keep_unedited "$OWNER_SAVED" "$CONF_COPY.card" "$CARD_LAST" > /tmp/clustermap_owner_prev.conf 2>/dev/null &&
                KEEP_FROM=saved || :
        else
            cp "$OWNER_SAVED" /tmp/clustermap_owner_prev.conf 2>/dev/null && KEEP_FROM=saved || :
        fi
    elif [ "$KEEP_SETTINGS" != 0 ] && [ ! -r "$OWNER_SAVED" ] && [ -r "$CONF_COPY" ]; then
        # Installed by a release that saved no owner lines (v1.1.1, beta18 or
        # older). Its copy cannot tell the owner's lines from the ones that
        # installer wrote or shipped, so nothing is carried over.
        echo "Settings: the previous install was from an older release; its settings are not carried over. This card's gal_dualscreen.conf is used."
    fi
    # The card's file as it is now, for the comparison at the next install.
    # Moved into place only when this install has finished.
    if [ "$ON_UNIT" != 1 ]; then
        if cp "$CONF_COPY.card" "$CARD_LAST.new" 2>/dev/null; then CARD_SAVED_NEW=1; fi
    fi
    mv "$CONF_COPY.card" "$CONF_COPY" 2>/dev/null || cp "$CARD_CONF" "$CONF_COPY" 2>/dev/null || true
    chmod 644 "$CONF_COPY" 2>/dev/null || true
    echo "Installed settings copy: $CONF_COPY"
    if [ -n "$KEEP_FROM" ]; then
        KEPT=`keep_apply "$CONF_COPY" /tmp/clustermap_owner_prev.conf "$KEEP_BASE"` || {
            KEPT=; echo "WARNING: could not carry over your previous settings; using the card's as they are." >&2; }
        if [ -n "$KEPT" ]; then
            echo "Kept from your previous install (change them on the card to override, or CLUSTERMAP_KEEP_SETTINGS=0 for a clean install):"
            echo "$KEPT" | sed 's/^/  /'
        fi
    elif [ "$KEEP_SETTINGS" = 0 ]; then
        echo "CLUSTERMAP_KEEP_SETTINGS=0: installed the card's settings only."
    fi
    rm -f /tmp/clustermap_owner_prev.conf /tmp/clustermap_keep_base.conf 2>/dev/null
    # The owner's lines for the next install, before this installer adds its own.
    # Not on the unit's own run: there they are the source.
    if [ "$ON_UNIT" != 1 ] && [ -r "$CONF_DEFAULT" ] && [ -r "$CARD_ROOT/scripts/lib_keep_settings.sh" ]; then
        . "$CARD_ROOT/scripts/lib_keep_settings.sh"
        keep_owner_lines "$CONF_COPY" "$CONF_DEFAULT" > "$OWNER_SAVED.new" 2>/dev/null &&
            mv "$OWNER_SAVED.new" "$OWNER_SAVED" 2>/dev/null || rm -f "$OWNER_SAVED.new" 2>/dev/null
    fi
else
    echo "NOTE: no gal_dualscreen.conf beside this script; the hook will run on built-in defaults."
fi
# CLUSTERMAP_KEEP_ARROWS=1: keep the turn-arrows jar with the map, adding it
# when missing. On SEAT the two work together; on VW the map goes blank when
# a route starts.
WITH_ARROWS=0
if [ "`sed -n 's/^CLUSTERMAP_KEEP_ARROWS=\([01]\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`" = 1 ]; then
    WITH_ARROWS=1; KEEP_TBT=1
fi
# CLUSTERMAP_CARPLAY_TRIAL=<size in bytes>: install the CarPlay map on a unit
# whose libairplay.so is a different build from the one the hook was written
# against, for testing. This is the CarPlay equivalent of GAL_PROFILE_TRIAL.
#
# It is a weaker gate than it looks, in the safe direction: the hook attaches
# by exported symbol name (AirPlayReceiverSessionStart and nine others), not
# by address, and it compares the first eight bytes of every function it
# trampolines before touching it -- "prologue mismatch" in its log, and
# CarPlay stays stock. That is not proof the build fits: 857735 (Audi K3346,
# VWG11 K3342) passes both checks with 26 AirPlay functions changed, Setup
# among them. So nothing suggests this any more; it stays for a developer
# with a build they have checked. Asked for in #10 (US P3662, which worked).
AIRPLAY_TRIAL=`sed -n 's/^CLUSTERMAP_CARPLAY_TRIAL=\([0-9]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
for d in /mnt/app/eso/lib /eso/lib /mnt/app/armle/lib /mnt/app/usr/lib /mnt/app/root/lib-target; do
    if [ -r "$d/libairplay.so" ]; then AIRPLAY_LIB="$d/libairplay.so"; break; fi
done
AIRPLAY_NOW=`file_size "$AIRPLAY_LIB"`
AIRPLAY_ALLOWED=0
[ "$AIRPLAY_NOW" = "$AIRPLAY_SIZE" ] && AIRPLAY_ALLOWED=1
[ "$AIRPLAY_NOW" = "$AIRPLAY_SIZE_2" ] && AIRPLAY_ALLOWED=1
[ -n "$AIRPLAY_TRIAL" ] && [ "$AIRPLAY_NOW" = "$AIRPLAY_TRIAL" ] && AIRPLAY_ALLOWED=1
# A build that is car-tested on this train only: a "carplay<size>" word on its
# train line in profiles.conf (857735 on VW K3342: #62, #111; the same size
# gave a black centre screen on an Audi K3346, #14, so it is not accepted
# everywhere).
AIRPLAY_BY_TRAIN=0
if [ -n "$AIRPLAY_NOW" ] && train_has "$PROFILES" "$TRAIN" "carplay$AIRPLAY_NOW"; then
    AIRPLAY_ALLOWED=1
    AIRPLAY_BY_TRAIN=1
fi
# A build checked offline against this train's own firmware package, not yet
# run on a car: a "carplay" line in profiles.conf (tools/carplay_check.py:
# every symbol the hook resolves, the prologues it patches, and
# SetSecurityInfo's AES_CBCFrame_Init call). The hook still checks the
# prologues itself on the unit and leaves CarPlay stock on a mismatch.
AIRPLAY_CHECKED=0
if [ "$AIRPLAY_ALLOWED" -ne 1 ] && [ -n "$AIRPLAY_NOW" ] && carplay_checked "$PROFILES" "$TRAIN" "$AIRPLAY_NOW"; then
    AIRPLAY_ALLOWED=1
    AIRPLAY_CHECKED=1
fi
# CLUSTERMAP_CARPLAY=0: the Android Auto map only. CarPlay's preload and
# firewall rule are left out, for wireless adapters that do not get along
# with them (#55, #56). The same as --no-carplay, from the card.
if [ "`sed -n 's/^CLUSTERMAP_CARPLAY=\([01]\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`" = 0 ]; then
    CARPLAY=0
fi

# The settings owners have tested, by make (unit_make above): the cockpit
# map window, then DPI and insets. Used for "auto" in gal_dualscreen.conf
# (#41) and, for the window, when the display manager does not list it (#15,
# #19: a SEAT and a Skoda drew stripes in an 800x480 window). Values:
# docs/Install.md.

# The cluster map window. The cluster's encoder expects the window it shows
# to be this size; an 800x480 window on a cluster whose map window is, say,
# 1010x376 arrives as stripes (SEAT P4708, issue #4). So the player opens its
# window at the stock Kombi map window's size: Android Auto's 800x480 frame
# is drawn into it at its own shape, and CarPlay is asked for that size
# outright. dmdt gd prints one line per window: ID, type, "W x H", buffers,
# name; 33 is the stock Kombi map.
MAP_SIZE=`( cd /eso && LD_PRELOAD="$PRELOAD_WRITE_DIR/libdmdt_flush.so" \
    LD_LIBRARY_PATH=/eso/lib:/lib:/usr/lib IPL_CONFIG_DIR=/etc/eso/production \
    ./bin/apps/dmdt gd ) 2>/dev/null | awk '
    $1 == 33 {
        for (i = 2; i < NF; i++) if ($i == "x") { print $(i - 1) "x" $(i + 1); exit }
    }'`
# A GAL_PLAYER_WINDOW line in the card's settings wins over the display
# manager: the owner set it (#19: a SEAT that never reported its 1010x376;
# #290: a Q7 K0730 whose window 33 is listed as 1440x455, odd, where the make
# line's even 1440x454 fills the cockpit). On a train whose "train" line says makewindow,
# the profile's "make" window wins over the display manager too (K0730).
MAP_DM=$MAP_SIZE
MAP_SET=`sed -n 's/^GAL_PLAYER_WINDOW=\([0-9]*x[0-9]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
MAP_FROM="display manager"
MAP_GUESSED=
if [ -n "$MAP_SET" ]; then
    MAP_SIZE=$MAP_SET
    MAP_FROM="GAL_PLAYER_WINDOW in gal_dualscreen.conf"
elif [ -n "$CAR_WINDOW" ] && train_has "$PROFILES" "$TRAIN" makewindow; then
    MAP_SIZE=$CAR_WINDOW
    MAP_FROM="usual size on $TRAIN (profiles.conf)"
fi
if [ -n "$MAP_DM" ] && [ "$MAP_DM" != "$MAP_SIZE" ]; then
    echo "  (the display manager lists window 33 as $MAP_DM)"
fi
# A size chosen on purpose (the owner's GAL_PLAYER_WINDOW, or a makewindow
# train) is kept: the player otherwise "corrects" it to the window it finds
# at start (window_fix.sh), which on a Q7 K0730 put 1440x542 back after
# every install (#290). window_keep holds the size; it goes with the folder
# at uninstall.
rm -f "$PRELOAD_WRITE_DIR/window_keep" 2>/dev/null || true
if [ -n "$MAP_SET" ] || { [ -n "$CAR_WINDOW" ] && [ "$MAP_SIZE" = "$CAR_WINDOW" ] && train_has "$PROFILES" "$TRAIN" makewindow; }; then
    echo "$MAP_SIZE" > "$PRELOAD_WRITE_DIR/window_keep" 2>/dev/null || true
fi
# The window the player found on this cockpit at an earlier start
# (window_fix.sh saves it; #95: a Tiguan's 1010x376 never listed at install).
MAP_SEEN=`sed -n 's/^\([0-9]*x[0-9]*\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/player_window" 2>/dev/null | tail -1`
if [ -z "$MAP_SIZE" ] && [ -n "$MAP_SEEN" ]; then
    MAP_SIZE=$MAP_SEEN
    MAP_FROM="player's last start on this cockpit"
fi
if [ -z "$MAP_SIZE" ] && [ -n "$CAR_WINDOW" ]; then
    MAP_SIZE=$CAR_WINDOW
    MAP_FROM="usual size on $CAR_MAKE; the display manager did not list it"
    MAP_GUESSED=1
fi
MAP_W=`echo "$MAP_SIZE" | sed -n 's/^\([0-9][0-9]*\)x[0-9][0-9]*$/\1/p'`
MAP_H=`echo "$MAP_SIZE" | sed -n 's/^[0-9][0-9]*x\([0-9][0-9]*\)$/\1/p'`
if [ -n "$MAP_W" ] && [ -n "$MAP_H" ] && [ "$MAP_W" -ge 320 ] && [ "$MAP_W" -le 1920 ] && \
   [ "$MAP_H" -ge 160 ] && [ "$MAP_H" -le 1080 ]; then
    echo "Cluster map window: ${MAP_W}x${MAP_H} (from the $MAP_FROM)"
    if [ -n "$MAP_GUESSED" ]; then
        # #52: a VW cockpit with a 1010x376 window took the 800x480 guess.
        echo "  This size is a guess, and not every $CAR_MAKE cockpit has it. If the map"
        echo "  does not appear, put the cockpit in map view with the car's own"
        echo "  navigation and install again, or set GAL_PLAYER_WINDOW in"
        echo "  gal_dualscreen.conf (dmdt_gd.txt in Save logs lists window 33)."
    fi
else
    MAP_W=800; MAP_H=480
    echo "Cluster map window: not reported by the display manager; using 800x480."
    echo "  The stock map window is only listed once the cockpit has shown its"
    echo "  own map. If your cockpit map is not 800x480, the picture can arrive"
    echo "  as stripes or the wrong shape. To get the right size: put the"
    echo "  cockpit in map view with the car's own navigation, then run this"
    echo "  install again. If it still is not listed, set the size yourself in"
    echo "  gal_dualscreen.conf, e.g. GAL_PLAYER_WINDOW=1010x376 on SEAT and Skoda."
fi
# Standard Android Auto uses 800x480. Optional 720p and 1080p test modes use
# margins that leave the cockpit window's pixels visible.
# The settled values for this make and this window, when a make line names
# the window (VW 1010x376); otherwise those of the first make line stay.
unit_make_window "$PROFILES" "$TRAIN" "${MAP_W}x${MAP_H}" || :
# auto (the shipped value): the make line's fullframe word; 0 or 1 as written.
FULL_FRAME=`sed -n 's/^CLUSTERMAP_FULL_FRAME=\([01a-z]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
if [ "$FULL_FRAME" = auto ]; then
    FULL_FRAME=${CAR_FULLFRAME:-0}
    if [ "$FULL_FRAME" = 1 ]; then
        echo "CLUSTERMAP_FULL_FRAME: on, the settled value for $CAR_MAKE ${MAP_W}x${MAP_H} (0 in gal_dualscreen.conf, or Sharper map OFF in the green menu, turns it off)."
    fi
fi
[ "$FULL_FRAME" = 1 ] || FULL_FRAME=0
HD720=`sed -n 's/^CLUSTERMAP_720P=\([01]\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
HD1080=`sed -n 's/^CLUSTERMAP_1080P=\([01]\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
# CLUSTERMAP_1080P=auto (the shipped value): 1 on a train whose line in
# profiles.conf has the "hd1080" word (owners drove it there), 0 elsewhere.
HD1080_AUTO=
if [ "`sed -n 's/^CLUSTERMAP_1080P=\([a-z]*\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`" = auto ] &&
   [ "$HD720" != 1 ] && train_has "$PROFILES" "$TRAIN" hd1080; then
    HD1080=1
    HD1080_AUTO=1
fi
[ "$HD720" = 1 ] || HD720=0
[ "$HD1080" = 1 ] || HD1080=0
if [ "$HD1080" = 1 ] && [ "$HD720" = 1 ]; then
    echo "Both high-resolution modes were enabled; using 1080p."
    HD720=0
fi
# The owner's choice is saved as it is even where this window cannot use it:
# when the player finds the real window later, window_fix.sh applies it.
FULL_FRAME_ASKED=$FULL_FRAME
if [ "$FULL_FRAME" = 1 ] && ! frame_full_ok $MAP_W $MAP_H; then
    echo "CLUSTERMAP_FULL_FRAME: the ${MAP_W}x${MAP_H} window is not wider than the frame's 5:3, so it gets no full frame; kept on in case the cockpit's window turns out wider."
    FULL_FRAME=0
fi
# 1080p needs the hardware decoder (software manages about 15 pictures a
# second, #125): hw in the card's file, or auto on a train with hwdecode.
if [ "$HD1080" = 1 ]; then
    HD_DECODER=`sed -n 's/^GAL_PLAYER_DECODER=\([a-z]*\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | head -1`
    if [ "$HD_DECODER" = auto ] && train_has "$PROFILES" "$TRAIN" hwdecode; then HD_DECODER=hw; fi
    if [ "$HD_DECODER" != hw ]; then
        echo "CLUSTERMAP_1080P: needs the hardware decoder (GAL_PLAYER_DECODER=hw); using the standard frame."
        HD1080=0
    fi
fi
if [ "$HD1080" = 1 ] && ! frame_hd_ok "$MAP_W" "$MAP_H" 1920 1080; then
    echo "CLUSTERMAP_1080P: helps only on a window larger than 800x480 that fits in 1920x1080, not ${MAP_W}x${MAP_H}; using the standard frame."
    HD1080=0
fi
if [ "$HD720" = 1 ] && ! frame_hd_ok "$MAP_W" "$MAP_H" 1280 720; then
    echo "CLUSTERMAP_720P: helps only on a window larger than 800x480 that fits in 1280x720, not ${MAP_W}x${MAP_H}; using the standard frame."
    HD720=0
fi
if ! frame_write_conf "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" \
        "$MAP_W" "$MAP_H" "$FULL_FRAME_ASKED" "$HD720" "$HD1080"; then
    if [ "$FULL_FRAME" = 1 ]; then
        echo "WARNING: could not edit the settings copy; CLUSTERMAP_FULL_FRAME ignored, using margins."
    fi
    FULL_FRAME=0
    HD720=0
    HD1080=0
    frame_geometry "$MAP_W" "$MAP_H" 0 0 0
fi
# The settings page's picture choice: the current one, and the ones this car
# can use (CLUSTERMAP_PICTURE_FITS; the page offers only those). std always;
# full when the window is wider than 5:3; 720p/1080p when the window is larger
# than 800x480 and fits; 1080p only with the hardware decoder (hw set, or auto
# on a train with hwdecode), as full_frame.sh asks.
PIC=std
if [ "$FULL_FRAME" = 1 ]; then PIC=full; fi
if [ "$HD720" = 1 ]; then PIC=720p; fi
if [ "$HD1080" = 1 ]; then PIC=1080p; fi
PIC_FITS=std
if frame_full_ok "$MAP_W" "$MAP_H"; then PIC_FITS="$PIC_FITS full"; fi
if frame_hd_ok "$MAP_W" "$MAP_H" 1280 720; then PIC_FITS="$PIC_FITS 720p"; fi
PIC_DEC=`sed -n 's/^GAL_PLAYER_DECODER=\([a-z]*\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | head -1`
if [ "$PIC_DEC" = auto ] && train_has "$PROFILES" "$TRAIN" hwdecode; then PIC_DEC=hw; fi
if [ "$PIC_DEC" = hw ] && frame_hd_ok "$MAP_W" "$MAP_H" 1920 1080; then PIC_FITS="$PIC_FITS 1080p"; fi
# What this unit has, for the settings page: it hides the rows that can't work
# here (CLUSTERMAP_HAS, "needs" in mib-settings' mib-cluster-map.msd).
#   hwdecode  the unit's decoder is known to work on this train, or is set
#   arrows    the turn-arrows jar works on this train
#   carplay   this unit's CarPlay library is one the map knows (also when the
#             owner switched the CarPlay map off: the row must stay)
#   insets    insets per cockpit view are set
#   routefix  NavActiveIgnore can be added and taken out here (worked out below)
HAS=
if [ "$PIC_DEC" = hw ] || train_has "$PROFILES" "$TRAIN" hwdecode; then HAS="$HAS hwdecode"; fi
if train_has "$PROFILES" "$TRAIN" arrows; then HAS="$HAS arrows"; fi
if [ "$AIRPLAY_ALLOWED" -eq 1 ]; then HAS="$HAS carplay"; fi
if grep '^GAL_SECONDARY_LARGE_INSETS=[0-9]' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" >/dev/null 2>&1 ||
   grep '^GAL_SECONDARY_SPORT_INSETS=[0-9]' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" >/dev/null 2>&1; then
    HAS="$HAS insets"
fi
HAS=${HAS# }
if sed -e '/^[ 	]*CLUSTERMAP_PICTURE[ 	]*=/d' -e '/^[ 	]*CLUSTERMAP_PICTURE_FITS[ 	]*=/d' \
        -e '/^[ 	]*CLUSTERMAP_HAS[ 	]*=/d' \
        "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" > "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" 2>/dev/null &&
   { echo "CLUSTERMAP_PICTURE=$PIC"; echo "CLUSTERMAP_PICTURE_FITS=$PIC_FITS"
     echo "CLUSTERMAP_HAS=$HAS"; } >> "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" &&
   mv "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" "$PRELOAD_WRITE_DIR/gal_dualscreen.conf"; then
    echo "Picture sizes this car can use (settings page): $PIC_FITS; now $PIC."
else
    rm -f "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" 2>/dev/null
fi
# A frame step saved by the player's HD recovery (#169) belongs to the old
# settings: a fresh install starts again at the frame chosen above.
if [ -f "$PRELOAD_WRITE_DIR/hd_step" ]; then
    if rm -f "$PRELOAD_WRITE_DIR/hd_step"; then
        echo "HD recovery: the saved smaller frame was cleared; starting at the chosen frame again."
    fi
fi
if [ "$HD1080_AUTO" = 1 ] && [ "$FRAME_MODE" = 1080p ]; then
    echo "CLUSTERMAP_1080P: on, the tested default on $TRAIN (CLUSTERMAP_1080P=0 in gal_dualscreen.conf, or Sharper map OFF in the green menu, turns it off)."
fi
if [ "$FRAME_MODE" = 1080p ] || [ "$FRAME_MODE" = 720p ]; then
    echo "Android Auto: ${FRAME_W}x${FRAME_H} with ${MARGIN_W}x${MARGIN_H} margins, leaving the ${MAP_W}x${MAP_H} cockpit window to show 1:1 (test mode)."
elif [ "$FULL_FRAME" = 1 ]; then
    echo "Android Auto: whole 800x480 frame, pixel aspect ${PIXEL_ASPECT_E4}/10000, stretched to the window (CLUSTERMAP_FULL_FRAME; car-tested only on AMDFX60's Skoda Superb)."
elif [ "$MARGIN_W" -gt 0 ] || [ "$MARGIN_H" -gt 0 ]; then
    echo "Android Auto: 800x480 with ${MARGIN_W}x${MARGIN_H} margins, scaled to fill the window."
fi

# "auto" DPI and insets: the values owners settled on for this make and
# window. A number in the card's file is kept as it is. Rewritten in place
# because the hook keeps the first value it reads for a key.
if [ "$FRAME_MODE" = 1080p ] && unit_make_1080 "$PROFILES" "$TRAIN" "${MAP_W}x${MAP_H}"; then
    AUTO_FROM="tested on $CAR_MAKE, ${MAP_W}x${MAP_H} with the 1080p frame"
elif [ "${MAP_W}x${MAP_H}" = "$CAR_WINDOW" ]; then
    AUTO_FROM="tested on $CAR_MAKE, ${MAP_W}x${MAP_H}"
else
    CAR_DPI=125; CAR_INSETS=40,40,127,127
    AUTO_FROM="no tested values for this car and window; shipped defaults"
fi
CONF_DPI=`sed -n 's/^GAL_SECONDARY_DPI=\([^ 	]*\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | head -1`
CONF_INSETS=`sed -n 's/^GAL_SECONDARY_INSETS=\([^ 	]*\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | head -1`
if [ "$CONF_DPI" = auto ] || [ "$CONF_INSETS" = auto ]; then
    if sed -e "s/^GAL_SECONDARY_DPI=auto[ 	]*$/GAL_SECONDARY_DPI=$CAR_DPI/" \
           -e "s/^GAL_SECONDARY_INSETS=auto[ 	]*$/GAL_SECONDARY_INSETS=$CAR_INSETS/" \
           "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" > "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" &&
       mv "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" "$PRELOAD_WRITE_DIR/gal_dualscreen.conf"; then
        :
    else
        rm -f "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new"
        echo "WARNING: could not fill in the auto settings; the hook uses its built-in values." >&2
    fi
fi
# CLUSTERMAP_FIT_DIALS=1 (off as shipped): where the owner set no numbers, the
# part of the window the car maker's own map keeps clear of the dials, per view
# (profiles.conf "fit" lines). The hook turns these window pixels into insets
# for the frame in use (src/gal_hook.c, apply_fit); CarPlay's are below.
FIT=`sed -n 's/^CLUSTERMAP_FIT_DIALS=\([01]\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
FIT_HERE=
if unit_fit "$PROFILES" "$TRAIN" "${MAP_W}x${MAP_H}"; then FIT_HERE=1; fi
FIT_CLASSIC=; FIT_LARGE=; FIT_SPORT=
if [ "$FIT" = 1 ]; then
    if unit_fit "$PROFILES" "$TRAIN" "${MAP_W}x${MAP_H}"; then
        FIT_USED="$FIT_CLASSIC"
        if [ "$CONF_INSETS" != auto ] && [ -n "$CONF_INSETS" ]; then
            echo "Fit to dials: Classic view keeps your GAL_SECONDARY_INSETS=$CONF_INSETS."
            FIT_USED=
        fi
        if grep '^GAL_SECONDARY_LARGE_INSETS=[0-9]' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" >/dev/null 2>&1; then
            echo "Fit to dials: Large view keeps your GAL_SECONDARY_LARGE_INSETS."; FIT_LARGE=
        fi
        if grep '^GAL_SECONDARY_SPORT_INSETS=[0-9]' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" >/dev/null 2>&1; then
            echo "Fit to dials: Sport view keeps your GAL_SECONDARY_SPORT_INSETS."; FIT_SPORT=
        fi
        FIT_CLASSIC=$FIT_USED
        if sed '/^[ 	]*GAL_SECONDARY_FIT_[A-Z]*[ 	]*=/d' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" \
               > "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" 2>/dev/null &&
           { if [ -n "$FIT_CLASSIC" ]; then echo "GAL_SECONDARY_FIT_CLASSIC=${MAP_W}x${MAP_H}:$FIT_CLASSIC"; fi
             if [ -n "$FIT_LARGE" ]; then echo "GAL_SECONDARY_FIT_LARGE=${MAP_W}x${MAP_H}:$FIT_LARGE"; fi
             if [ -n "$FIT_SPORT" ]; then echo "GAL_SECONDARY_FIT_SPORT=${MAP_W}x${MAP_H}:$FIT_SPORT"; fi
           } >> "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" &&
           mv "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" "$PRELOAD_WRITE_DIR/gal_dualscreen.conf"; then
            echo "Fit to dials: on (test) for ${MAP_W}x${MAP_H}: classic ${FIT_CLASSIC:-yours}, large ${FIT_LARGE:-not set here}, sport ${FIT_SPORT:-not set here} (top,bottom,left,right in cockpit pixels)."
        else
            rm -f "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" 2>/dev/null
            FIT_CLASSIC=; FIT_LARGE=; FIT_SPORT=
            echo "WARNING: could not write the fit to dials; the insets stay as they were." >&2
        fi
    else
        echo "Fit to dials: no numbers for $TRAIN with a ${MAP_W}x${MAP_H} cockpit window yet; the insets stay as they are."
    fi
fi
# #96: in full frame the insets count from the edge of the old margin band's
# frame, so a top or bottom inset no larger than that band's margin (114
# lines on 1440x455) comes out as 0 and changing it does nothing.
if [ "$FRAME_MODE" = full-frame ] && [ "${BAND_MARGIN_H:-0}" -gt 0 ]; then
    FF_INSETS=`sed -n 's/^GAL_SECONDARY_INSETS=\([0-9]*,[0-9]*\),.*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | head -1`
    FF_TOP=${FF_INSETS%%,*}
    FF_BOTTOM=${FF_INSETS#*,}
    FF_BAND=`expr $BAND_MARGIN_H / 2 || :`
    if [ -n "$FF_INSETS" ] && { [ "$FF_TOP" -le "$FF_BAND" ] || [ "$FF_BOTTOM" -le "$FF_BAND" ]; }; then
        echo "NOTE: CLUSTERMAP_FULL_FRAME is on, and a top or bottom inset ($FF_TOP,$FF_BOTTOM) is $FF_BAND or less."
        echo "  In full frame those first $FF_BAND lines are taken off before the insets apply, so that"
        echo "  inset counts as 0 and changing it does nothing. Use a value above $FF_BAND, or"
        echo "  CLUSTERMAP_FULL_FRAME=0 in gal_dualscreen.conf for the insets as written."
    fi
fi
# GAL_PLAYER_DECODER=auto (the shipped value): hw on a train whose line in
# profiles.conf has the "hwdecode" word, sw everywhere else. A line the owner
# wrote as sw or hw, on the card or with the green menu's switch, is not
# touched. If this fails the line stays auto, which the player reads as sw.
CONF_DECODER=`sed -n 's/^GAL_PLAYER_DECODER=\([^ 	]*\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | head -1`
if [ "$CONF_DECODER" = auto ]; then
    if train_has "$PROFILES" "$TRAIN" hwdecode; then AUTO_DECODER=hw; else AUTO_DECODER=sw; fi
    if sed "s/^GAL_PLAYER_DECODER=auto[ 	]*$/GAL_PLAYER_DECODER=$AUTO_DECODER/" "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" \
           > "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" &&
       mv "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" "$PRELOAD_WRITE_DIR/gal_dualscreen.conf"; then
        if [ "$AUTO_DECODER" = hw ]; then
            echo "Decoder: the unit's own video decoder, the tested default on $TRAIN (GAL_PLAYER_DECODER=sw, or the green menu's Hardware decoder OFF, for software)."
        fi
    else
        rm -f "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new"
        echo "WARNING: could not fill in the decoder setting; the player uses software." >&2
    fi
fi
# Say which decoder really runs when it is not the one asked for: on VW, Skoda
# and SEAT the player decodes 720p and 1080p in software even with hw, unless
# GAL_PLAYER_HW_HD=1 (hw at 720p blacked out a Skoda's centre screen, #145).
# An owner reading "hw" in the file took it for hw (#125, #203).
DEC_NOW=`sed -n 's/^GAL_PLAYER_DECODER=\([^ 	]*\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | head -1`
DEC_HWHD=`sed -n 's/^GAL_PLAYER_HW_HD=\([01]\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
if [ "$DEC_NOW" = hw ] && [ "$DEC_HWHD" != 1 ] && { [ "$HD720" = 1 ] || [ "$HD1080" = 1 ]; }; then
    case "$TRAIN" in
        *_VWG*|*_SKG*|*_SEG*)
            if [ "$HD1080" = 1 ]; then DEC_HD=1080p; else DEC_HD=720p; fi
            echo "Decoder: $DEC_HD is decoded in SOFTWARE on this car, although GAL_PLAYER_DECODER=hw. The unit's decoder is used for the standard 800x480 picture only (CLUSTERMAP_720P=0 and CLUSTERMAP_1080P=0 for that)."
            ;;
    esac
fi
# GAL_PLAYER_PRIORITY_CAP=auto (the shipped value): 12 on a train with the
# "prioritycap" word, 0 (off) everywhere else. An owner's number is kept. If
# this fails the line stays auto, which the player reads as off.
CONF_PRIOCAP=`sed -n 's/^GAL_PLAYER_PRIORITY_CAP=\([^ 	]*\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | head -1`
if [ "$CONF_PRIOCAP" = auto ]; then
    if train_has "$PROFILES" "$TRAIN" prioritycap; then AUTO_PRIOCAP=12; else AUTO_PRIOCAP=0; fi
    if sed "s/^GAL_PLAYER_PRIORITY_CAP=auto[ 	]*$/GAL_PLAYER_PRIORITY_CAP=$AUTO_PRIOCAP/" "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" \
           > "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" &&
       mv "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" "$PRELOAD_WRITE_DIR/gal_dualscreen.conf"; then
        if [ "$AUTO_PRIOCAP" != 0 ]; then
            echo "Player priority: capped at $AUTO_PRIOCAP, the tested default on $TRAIN (GAL_PLAYER_PRIORITY_CAP=0 turns it off)."
        fi
    else
        rm -f "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new"
        echo "WARNING: could not fill in the player priority setting; it stays off." >&2
    fi
fi
# Settings shipped as "auto": the tested value where profiles.conf gives
# this train the word (confirmed on a second car of that train), 0 elsewhere.
# The owner's own value (on the card or from the green menu) is not "auto"
# and is left alone. Resolved after the owner's lines were saved above, so
# the next install still sees "auto" as the shipped default.
AUTO_ON=
auto_setting()
{
    grep -q "^$1=auto[ 	]*\$" "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null || return 0
    if train_has "$PROFILES" "$TRAIN" "$2"; then AS_VAL=$3; else AS_VAL=0; fi
    if sed "s/^$1=auto[ 	]*\$/$1=$AS_VAL/" "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" \
           > "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" &&
       mv "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" "$PRELOAD_WRITE_DIR/gal_dualscreen.conf"; then
        if [ "$AS_VAL" != 0 ]; then AUTO_ON="$AUTO_ON $1=$AS_VAL"; fi
    else
        rm -f "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new"
        echo "WARNING: could not fill in $1; it stays off." >&2
    fi
    return 0
}
# ackframe: Skoda P4526, two cars in #224 (2026-12).
auto_setting GAL_ACK_EVERY_FRAME ackframe 1
# k3663keys: Audi A6/A7 C7.5 K3663, the green menu's "all on" for each,
# confirmed on more cars (#254, #258). Read by the wheel-zoom jar. The TEL
# light already defaults to "any".
auto_setting CLUSTERMAP_WHEEL_KEYS k3663keys remap
auto_setting CLUSTERMAP_MEDIA_TEXT_TAB k3663keys 1
auto_setting CLUSTERMAP_MEDIA_TEXT_ROWS k3663keys 1
auto_setting CLUSTERMAP_MEDIA_TEXT_HEADER k3663keys 1
auto_setting CLUSTERMAP_TEL_KEY k3663keys smartphone
if [ -n "$AUTO_ON" ]; then
    echo "On by default on $TRAIN (tested there; set the line to 0 on the card, or use the green menu, to turn one off):$AUTO_ON"
fi
# Audi A4 B9 (AUG22) shows its cockpit map in context 72, not 70 (#14). The
# shipped 70 is changed in the installed copy; any other number is kept.
if [ "$CAR_CONTEXT" != 70 ] &&
   grep -q '^GAL_VC_CONTEXT=70[ 	]*$' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null; then
    if sed "s/^GAL_VC_CONTEXT=70[ 	]*$/GAL_VC_CONTEXT=$CAR_CONTEXT/" "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" \
           > "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" &&
       mv "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" "$PRELOAD_WRITE_DIR/gal_dualscreen.conf"; then
        echo "Cockpit context: $CAR_CONTEXT ($CAR_MAKE)"
    else
        rm -f "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new"
        echo "WARNING: could not set GAL_VC_CONTEXT=$CAR_CONTEXT; set it in gal_dualscreen.conf." >&2
    fi
fi
[ "$CONF_DPI" = auto ] && echo "Map DPI: $CAR_DPI ($AUTO_FROM)" || echo "Map DPI: ${CONF_DPI:-built-in} (from gal_dualscreen.conf)"
[ "$CONF_INSETS" = auto ] && echo "Map insets: $CAR_INSETS ($AUTO_FROM)" || echo "Map insets: ${CONF_INSETS:-built-in} (from gal_dualscreen.conf)"
# The DPI the hook will actually use, for the summary. --dpi goes into the
# environment, which the hook reads before the conf file, so it wins.
case "$CONF_DPI" in
    auto) EFFECTIVE_DPI=$CAR_DPI ;;
    '')   EFFECTIVE_DPI=built-in ;;
    *)    EFFECTIVE_DPI=$CONF_DPI ;;
esac
[ "$DPI" -ne 140 ] && EFFECTIVE_DPI=$DPI

# An older cluster renderer (OneB1t's VcMOSTRenderMqb: /navigation/
# opengl-render-qnx, started at every boot by a "# QNX VNC CLIENT" block in
# /etc/boot/startup.sh) creates window 3 too and switches the cockpit between
# 3 and 33 by itself. Every car that showed "loading" or lost the phone's map
# ran it (#105, #24, #25): the display manager listed window 3 twice. Its
# program is renamed, so the startup block finds nothing and starts nothing,
# and stopped; the uninstall puts it back. startup.sh is not touched.
RENDER_OLD="$APP_MOUNT/navigation/opengl-render-qnx"
RENDER_OFF="$RENDER_OLD.clustermap-off"
if [ -f "$RENDER_OLD" ]; then
    if mv "$RENDER_OLD" "$RENDER_OFF" 2>/dev/null; then
        slay -f opengl-render-qnx >/dev/null 2>&1 || :
        echo "Older cluster renderer (VcMOSTRenderMqb, /navigation/opengl-render-qnx): switched off, it takes the same cockpit window. The uninstall puts it back."
    else
        echo "WARNING: an older cluster renderer (/navigation/opengl-render-qnx) is installed and could not be switched off. It takes the same cockpit window: the map may show \"loading\" or go back to the car's map. Remove it (its startup.sh block) and install again." >&2
    fi
# By the program column only: "pidin ar | grep name" also lists the grep
# itself, whose arguments hold the name, so it matched on every unit (v1.2.7,
# A3 and Skoda install logs).
else
    # The matching process line is printed: v1.2.8 still warned on cars whose
    # Save logs list no such process (#157, #127), so the line shows what
    # really matched.
    RENDER_PS=`pidin ar 2>/dev/null | awk '$2 ~ /opengl-render-qnx$/ { print; exit }'`
    if [ -n "$RENDER_PS" ]; then
        echo "WARNING: an older cluster renderer (opengl-render-qnx) is running from somewhere else. It takes the same cockpit window: the map may show \"loading\" or go back to the car's map. Remove it and reboot." >&2
        echo "         Process: $RENDER_PS" >&2
    fi
fi

# A gal_dualscreen.conf in the root of a card is read by the hook before the
# installed one (for quick tests), so an old copy left there overrides this
# install whenever that card is in (#24: wrong map size only with the card in).
for ROOT_CONF in /fs/sda0/gal_dualscreen.conf /fs/sdb0/gal_dualscreen.conf; do
    if [ -f "$ROOT_CONF" ]; then
        echo "WARNING: $ROOT_CONF is read instead of the installed settings while that card is in. Delete it unless you put it there on purpose." >&2
    fi
done

# Install stream-player to /mnt/app/navigation
# Through a new file and a rename: copying over the old player fails while it
# runs, and would leave the old one in place.
if [ -x "$CARD_ROOT/stream-player" ]; then
    PLAYER_DST="$APP_MOUNT/navigation/stream-player"
    if cp "$CARD_ROOT/stream-player" "$PLAYER_DST.new" 2>/dev/null && \
       [ "`wc -c < $CARD_ROOT/stream-player`" = "`wc -c < $PLAYER_DST.new`" ] && \
       chmod 755 "$PLAYER_DST.new" && mv "$PLAYER_DST.new" "$PLAYER_DST"; then
        echo "Installed stream-player to: $PLAYER_DST"
    else
        rm -f "$PLAYER_DST.new"
        echo "WARNING: could not install stream-player to $PLAYER_DST; the previous player, if any, stays." >&2
    fi
fi

# The CarPlay map, when this unit's CarPlay library is the one the hook knows.
CARPLAY_WHY=
if [ "$CARPLAY" -eq 0 ]; then
    CARPLAY_WHY="turned off (--no-carplay or CLUSTERMAP_CARPLAY=0)"
elif [ ! -r "$CARD_ROOT/carplay/libcarplay_cluster.so" ] || [ ! -r "$CARD_ROOT/carplay/carplay_cluster.sh" ]; then
    CARPLAY_WHY="its files are not in this package"
elif [ "$AIRPLAY_ALLOWED" -ne 1 ]; then
    if [ -z "$AIRPLAY_NOW" ]; then
        CARPLAY_WHY="this unit has no $AIRPLAY_LIB"
    elif [ -n "$AIRPLAY_TRIAL" ]; then
        CARPLAY_WHY="this unit's CarPlay library is a different build ($AIRPLAY_NOW bytes), and CLUSTERMAP_CARPLAY_TRIAL says $AIRPLAY_TRIAL"
    elif [ "$AIRPLAY_NOW" = 857727 ]; then
        # Not "needs a port": the same build runs the map on a US A6/A7 (P3237,
        # #176); an owner reading "needs a port" waited instead (#157).
        CARPLAY_WHY="this unit's CarPlay library ($AIRPLAY_NOW bytes) is not car-tested on $TRAIN yet. It runs the CarPlay map on a US Audi A6/A7 (P3237): to try it, add CLUSTERMAP_CARPLAY_TRIAL=857727 to gal_dualscreen.conf and install again (remove the line to undo)"
    elif [ "$AIRPLAY_NOW" = 857735 ]; then
        CARPLAY_WHY="this unit's CarPlay library ($AIRPLAY_NOW bytes) is not car-tested on $TRAIN yet. It runs the CarPlay map on VW K3342 and Audi A6/A7 K3341/P3327, but left an Audi A4 K3346's CarPlay black (#14): CLUSTERMAP_CARPLAY_TRIAL=857735 tries it, as a test you can undo by removing the line"
    else
        CARPLAY_WHY="this unit's CarPlay library is a different build ($AIRPLAY_NOW bytes), which needs a port"
    fi
elif [ -d "$APP_MOUNT/carplaymaps" ] || grep -q carplaymaps "$APP_MOUNT/eso/bin/apps/dio_manager" 2>/dev/null; then
    CARPLAY_WHY="CarPlay Maps VC is installed; uninstall it first to use this one"
else
    cp "$CARD_ROOT/carplay/libcarplay_cluster.so" "$PRELOAD_WRITE_DIR/libcarplay_cluster.so.new" && \
        cp "$CARD_ROOT/carplay/carplay_cluster.sh" "$PRELOAD_WRITE_DIR/carplay_cluster.sh" && \
        [ "`wc -c < $CARD_ROOT/carplay/libcarplay_cluster.so`" = "`wc -c < $PRELOAD_WRITE_DIR/libcarplay_cluster.so.new`" ] && \
        chmod 755 "$PRELOAD_WRITE_DIR/libcarplay_cluster.so.new" "$PRELOAD_WRITE_DIR/carplay_cluster.sh" && \
        mv "$PRELOAD_WRITE_DIR/libcarplay_cluster.so.new" "$PRELOAD_WRITE_DIR/libcarplay_cluster.so" && CARPLAY_OK=1
    if [ "$CARPLAY_OK" -eq 1 ]; then
        echo "Installed the CarPlay map files to: $PRELOAD_WRITE_DIR"
        if [ "$AIRPLAY_BY_TRAIN" -eq 1 ]; then
            echo "CarPlay map: this unit's CarPlay library ($AIRPLAY_NOW bytes) is car-tested on $TRAIN."
        elif [ "$AIRPLAY_CHECKED" -eq 1 ]; then
            echo "CarPlay map: this unit's CarPlay library ($AIRPLAY_NOW bytes) was checked against"
            echo "             $TRAIN's firmware, but no car has run it yet. If CarPlay"
            echo "             misbehaves, add CLUSTERMAP_CARPLAY=0 to gal_dualscreen.conf,"
            echo "             install again, and please send the logs."
        elif [ "$AIRPLAY_NOW" != "$AIRPLAY_SIZE" ] && [ "$AIRPLAY_NOW" != "$AIRPLAY_SIZE_2" ]; then
            echo "CarPlay map: UNTESTED CarPlay library ($AIRPLAY_NOW bytes), allowed by"
            echo "             CLUSTERMAP_CARPLAY_TRIAL. The hook checks the names and first"
            echo "             bytes of the functions it attaches to. That does not prove this"
            echo "             build fits: if CarPlay misbehaves, remove the line and install"
            echo "             again."
        fi
    else
        rm -f "$PRELOAD_WRITE_DIR/libcarplay_cluster.so.new"
        CARPLAY_WHY="copying its files failed"
    fi
fi
[ "$CARPLAY_OK" -eq 1 ] || echo "CarPlay map: not installed, $CARPLAY_WHY."

# CLUSTERMAP_CARPLAY_SCALE=<percent>, 70 to 200: declare the display that
# much larger in millimetres than the 200 mm wide the hook declares by
# default. The iPhone picks its UI scale from pixels per millimetre, so a
# larger display at the same pixels gets a smaller UI and more map; below
# 100 the UI is larger. The frame stays the window's size, so it costs no
# decoding time (#19; ipaifix/mst2-carplay-scale and DiPlay found the same
# on the main screen).
#
# CLUSTERMAP_CARPLAY_FRAME_SCALE=<percent>, 100 to 200: the beta13 way, asked
# for by testers who preferred it (#10). The iPhone is asked for a frame that
# much larger, at the same pixel density, and the player shrinks it into the
# window. More map, smaller everything, at a cost in decoding time: the
# player decodes in software (#19). It replaces CLUSTERMAP_CARPLAY_SCALE.
#
# Trains with the "cpframe130" word (profiles.conf) get 130 and the insets
# measured with it, in a 1010x376 window, until the owner sets any of the four
# (CLUSTERMAP_CARPLAY_INSETS_PX counts too: its pixels are the owner's picture).
CP_DEFAULT=0
if [ "${MAP_W}x$MAP_H" = 1010x376 ] && train_has "$PROFILES" "$TRAIN" cpframe130 &&
   [ -z "`sed -n -e '/^CLUSTERMAP_CARPLAY_SCALE=/p' -e '/^CLUSTERMAP_CARPLAY_FRAME_SCALE=/p' \
        -e '/^CLUSTERMAP_CARPLAY_INSETS=/p' -e '/^CLUSTERMAP_CARPLAY_INSETS_PX=/p' \
        "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null`" ]; then
    CP_DEFAULT=1
fi
CP_SCALE=`sed -n 's/^CLUSTERMAP_CARPLAY_SCALE=\([0-9]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
case "$CP_SCALE" in
    '') CP_SCALE=100 ;;
esac
[ "$CP_SCALE" -lt 70 ] && CP_SCALE=70
[ "$CP_SCALE" -gt 200 ] && CP_SCALE=200
CP_FRAME=`sed -n 's/^CLUSTERMAP_CARPLAY_FRAME_SCALE=\([0-9]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
case "$CP_FRAME" in
    '') CP_FRAME=100 ;;
esac
if [ "$CP_DEFAULT" -eq 1 ]; then CP_FRAME=130; fi
[ "$CP_FRAME" -gt 200 ] && CP_FRAME=200
CP_W=$MAP_W; CP_H=$MAP_H
# Even sizes: H.264 frames are encoded in 2x2 chroma blocks.
if [ "$CP_FRAME" -gt 100 ]; then
    CP_SCALE=$CP_FRAME
    CP_W=`expr $MAP_W \* $CP_FRAME / 200 \* 2`
    CP_H=`expr $MAP_H \* $CP_FRAME / 200 \* 2`
fi
# The window itself can be odd (the Audi 1440x455): the iPhone ends every
# session about 80 ms after it is offered an odd-sized display, before any
# picture (Q2 P3243 #157, A4 P0623 #277, A4 K3345 #301; every even size
# streamed). Offer the even size below it; the player stretches the frame
# into the window, one pixel row is not visible.
CP_W=`expr $CP_W / 2 \* 2`
CP_H=`expr $CP_H / 2 \* 2`
if [ "$CP_W" != "$MAP_W" ] || [ "$CP_H" != "$MAP_H" ]; then
    if [ "$CARPLAY_OK" -eq 1 ] && [ "$CP_FRAME" -le 100 ]; then
        echo "CarPlay map: frame ${CP_W}x${CP_H}, the even size for the ${MAP_W}x${MAP_H} window"
    fi
fi
# CLUSTERMAP_CARPLAY_ZOOM=<percent>, 50 to 200: the cockpit display's
# zoomFactor, as RandomGenerated543's SEAT port sends it (70 there). Unset:
# not sent, as before.
CP_ZOOM=`sed -n 's/^CLUSTERMAP_CARPLAY_ZOOM=\([0-9]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
# if, not "[ ] &&": a false test ending a case arm stops the install under
# set -e on the unit (beta14 #52; cpzoom1 failed this way, #19).
if [ -n "$CP_ZOOM" ]; then
    if [ "$CP_ZOOM" -lt 50 ] || [ "$CP_ZOOM" -gt 200 ]; then CP_ZOOM=; fi
fi
CP_W_MM=`expr 200 \* $CP_SCALE / 100`
CP_H_MM=`expr $CP_W_MM \* $CP_H / $CP_W`
if [ "$CARPLAY_OK" -eq 1 ] && [ "$CP_FRAME" -gt 100 ]; then
    echo "CarPlay map: frame ${CP_W}x${CP_H} (${CP_FRAME} %), shown in the ${MAP_W}x${MAP_H} window"
    # A larger frame costs decoding time: 160 on a SEAT 1010x376 window fell
    # behind and the map jumped every few seconds (discussion #193).
    echo "  (CLUSTERMAP_CARPLAY_FRAME_SCALE costs decoding time; if the map stutters or jumps, use CLUSTERMAP_CARPLAY_SCALE instead: the same smaller look, no extra decoding.)"
elif [ "$CARPLAY_OK" -eq 1 ] && [ "$CP_SCALE" -ne 100 ]; then
    echo "CarPlay map: display declared as ${CP_W_MM}x${CP_H_MM} mm (${CP_SCALE} %) for the ${MAP_W}x${MAP_H} window"
fi

# CarPlay's safe area: the part of the window the dials do not cover, where
# the iPhone keeps the car and its instruction card. The same
# GAL_SECONDARY_INSETS (top,bottom,left,right) Android Auto uses, which are
# in its 800x480 frame, less the margins, scaled to the window. harman-f's hook
# reads it when the iPhone connects. Without it the whole window counts as
# visible (Golf R: card and car under the dials).
# cp_safe_px TOP BOTTOM LEFT RIGHT (Android Auto's 800x480 frame) to SAFE_Y
# SAFE_B SAFE_X SAFE_R, the same margins in pixels of the CarPlay window.
# The insets count from the edge of the whole 800x480 frame, margins of
# the band included; CarPlay has no margins, so take them off first (SEAT
# and Skoda: 91 px top and bottom, which had made the safe area too
# small). BAND_MARGIN, not MARGIN: with CLUSTERMAP_FULL_FRAME the Android
# Auto margins are 0, but the insets are still set for the band, and
# CarPlay knows nothing of full frame.
cp_safe_px()
{
    IN_T=`expr $1 - $BAND_MARGIN_H / 2 || :`; if [ "$IN_T" -lt 0 ]; then IN_T=0; fi
    IN_B=`expr $2 - $BAND_MARGIN_H / 2 || :`; if [ "$IN_B" -lt 0 ]; then IN_B=0; fi
    IN_L=`expr $3 - $BAND_MARGIN_W / 2 || :`; if [ "$IN_L" -lt 0 ]; then IN_L=0; fi
    IN_R=`expr $4 - $BAND_MARGIN_W / 2 || :`; if [ "$IN_R" -lt 0 ]; then IN_R=0; fi
    SAFE_Y=`expr $IN_T \* $CP_H / \( 480 - $BAND_MARGIN_H \) || :`
    SAFE_B=`expr $IN_B \* $CP_H / \( 480 - $BAND_MARGIN_H \) || :`
    SAFE_X=`expr $IN_L \* $CP_W / \( 800 - $BAND_MARGIN_W \) || :`
    SAFE_R=`expr $IN_R \* $CP_W / \( 800 - $BAND_MARGIN_W \) || :`
}
# cp_fit_px T,B,L,R: a "fit" line's cockpit window pixels, the same way.
cp_fit_px()
{
    set -- `echo "$1" | sed 's/,/ /g'`
    SAFE_Y=`expr $1 \* $CP_H / $MAP_H || :`
    SAFE_B=`expr $2 \* $CP_H / $MAP_H || :`
    SAFE_X=`expr $3 \* $CP_W / $MAP_W || :`
    SAFE_R=`expr $4 \* $CP_W / $MAP_W || :`
}
if [ "$CARPLAY_OK" -eq 1 ]; then
    # CLUSTERMAP_CARPLAY_INSETS (same four numbers) moves only CarPlay's
    # safe area, so Android Auto keeps GAL_SECONDARY_INSETS (#19: the ETA
    # line under the SEAT dials).
    INSETS=`sed -n 's/^CLUSTERMAP_CARPLAY_INSETS=\([0-9]*\),\([0-9]*\),\([0-9]*\),\([0-9]*\)[ 	]*$/\1 \2 \3 \4/p' \
        "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
    if [ -n "$INSETS" ]; then
        echo "CarPlay map: insets from CLUSTERMAP_CARPLAY_INSETS"
    elif [ "$CP_DEFAULT" -eq 1 ]; then
        INSETS="123 161 290 291"
        echo "CarPlay map: picture size and insets are the tested default on $TRAIN (CLUSTERMAP_CARPLAY_FRAME_SCALE=100 turns them off)"
    else
        INSETS=`sed -n 's/^GAL_SECONDARY_INSETS=\([0-9]*\),\([0-9]*\),\([0-9]*\),\([0-9]*\)[ 	]*$/\1 \2 \3 \4/p' \
            "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
    fi
    set -- ${INSETS:-40 40 127 127}
    cp_safe_px $1 $2 $3 $4
    if [ -n "$FIT_CLASSIC" ] && ! grep '^CLUSTERMAP_CARPLAY_INSETS=[0-9]' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" >/dev/null 2>&1; then
        cp_fit_px "$FIT_CLASSIC"
        echo "CarPlay map: insets from the fit to dials"
    fi
    # CLUSTERMAP_CARPLAY_INSETS_PX (top,bottom,left,right): CarPlay's own
    # window pixels, used as they are. The numbers above count in Android
    # Auto's 800x480 band, whose margins take a big bite on a wide, short
    # cockpit (Q7 K0730 at 1440x454: 228 px of band margin, so a top inset
    # under 114 came out as 0, #290).
    INSETS_PX=`sed -n 's/^CLUSTERMAP_CARPLAY_INSETS_PX=\([0-9]*\),\([0-9]*\),\([0-9]*\),\([0-9]*\)[ 	]*$/\1 \2 \3 \4/p' \
        "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
    if [ -n "$INSETS_PX" ]; then
        set -- $INSETS_PX
        SAFE_Y=$1; SAFE_B=$2; SAFE_X=$3; SAFE_R=$4
        echo "CarPlay map: insets from CLUSTERMAP_CARPLAY_INSETS_PX (window pixels of ${CP_W}x${CP_H})"
    fi
    if carplay_safearea "$CP_W" "$CP_H" "$SAFE_Y" "$SAFE_B" "$SAFE_X" "$SAFE_R"; then
        echo "CarPlay map: safe area ${SAFE_W}x${SAFE_H} at ${SAFE_X},${SAFE_Y} (from the insets)"
    else
        SAFE_X=0; SAFE_Y=0; SAFE_R=0; SAFE_B=0
        echo "CarPlay map: insets leave too little of the window; using all of it"
    fi
else
    rm -f "$CARPLAY_SAFEAREA" 2>/dev/null || true
fi

# CLUSTERMAP_CARPLAY_VIEW_AREAS=1 (off by default, not car-tested): CarPlay
# follows the cockpit's view (Classic, Large, Sport) as Android Auto's per-view
# insets do. Each view's insets (CLUSTERMAP_CARPLAY_LARGE_INSETS, else
# GAL_SECONDARY_LARGE_INSETS; the same for SPORT) become one more ViewArea the
# iPhone is told about; harman-f's hook then sends updateViewArea when the view
# in /tmp/clustermap_view changes (the A3 view sync or the green menu's view
# entries write it). Classic is the main safe area above. Idea from
# tayler-king/r8-wireless-carplay (GPL-3.0), which picks the phone's view area
# from the cockpit stage.
CARPLAY_VIEWAREAS=$APP_MOUNT/root/mibr-carplay111-viewareas.conf
rm -f "$CARPLAY_VIEWAREAS" 2>/dev/null || true
CP_VA=`sed -n 's/^CLUSTERMAP_CARPLAY_VIEW_AREAS=\([01]\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
# The fit to dials follows the view on CarPlay too, unless switched off (0).
if [ -z "$CP_VA" ] && [ -n "$FIT_LARGE$FIT_SPORT" ]; then CP_VA=1; fi
if [ "$CARPLAY_OK" -eq 1 ] && [ "$CP_VA" = 1 ]; then
    VA_N=0
    for VA in LARGE SPORT; do
        VA_IN=`sed -n "s/^CLUSTERMAP_CARPLAY_${VA}_INSETS=\([0-9]*\),\([0-9]*\),\([0-9]*\),\([0-9]*\)[ 	]*$/\1 \2 \3 \4/p" \
            "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
        if [ -z "$VA_IN" ]; then VA_IN=`sed -n "s/^GAL_SECONDARY_${VA}_INSETS=\([0-9]*\),\([0-9]*\),\([0-9]*\),\([0-9]*\)[ 	]*$/\1 \2 \3 \4/p" \
            "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`; fi
        case $VA in LARGE) VA_FIT=$FIT_LARGE ;; *) VA_FIT=$FIT_SPORT ;; esac
        if [ -n "$VA_IN" ]; then
            set -- $VA_IN
            cp_safe_px $1 $2 $3 $4
        elif [ -n "$VA_FIT" ]; then
            cp_fit_px "$VA_FIT"
        else
            continue
        fi
        SAFE_W=`expr $CP_W - $SAFE_X - $SAFE_R || :`
        SAFE_H=`expr $CP_H - $SAFE_Y - $SAFE_B || :`
        case $VA in LARGE) VA_NAME=large ;; *) VA_NAME=sport ;; esac
        if [ "$SAFE_W" -ge 160 ] && [ "$SAFE_H" -ge 120 ] &&
           echo "$VA_NAME $SAFE_X $SAFE_Y $SAFE_W $SAFE_H" >> "$CARPLAY_VIEWAREAS"; then
            VA_N=`expr $VA_N + 1`
            echo "CarPlay map: $VA_NAME view safe area ${SAFE_W}x${SAFE_H} at ${SAFE_X},${SAFE_Y}"
        else
            echo "CarPlay map: the $VA_NAME view's insets leave too little of the window; that view uses the main area"
        fi
    done
    if [ "$VA_N" -eq 0 ]; then
        rm -f "$CARPLAY_VIEWAREAS" 2>/dev/null || true
        echo "CarPlay map: view areas need GAL_SECONDARY_LARGE_INSETS or GAL_SECONDARY_SPORT_INSETS; left off"
    else
        echo "CarPlay map: follows the cockpit view ($VA_N more view areas; CLUSTERMAP_CARPLAY_VIEW_AREAS=0 turns it off)"
    fi
fi

# CLUSTERMAP_CARPLAY_RECENTER=1 (#290, off by default, not car-tested on an
# MHI2 yet): a second ViewArea and one updateViewArea to it and back a second
# after the cluster map appears, for a CarPlay map that stays off-centre.
CARPLAY_RECENTER=$APP_MOUNT/root/mibr-carplay111-recenter.enabled
rm -f "$CARPLAY_RECENTER" 2>/dev/null || true
if [ "$CARPLAY_OK" -eq 1 ] &&
   [ "`sed -n 's/^CLUSTERMAP_CARPLAY_RECENTER=\([01]\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`" = 1 ]; then
    if : > "$CARPLAY_RECENTER" 2>/dev/null; then
        echo "CarPlay map: recentring after start on (CLUSTERMAP_CARPLAY_RECENTER=1)"
    else
        echo "CarPlay map: could not turn recentring on; left off"
    fi
fi

# What the iPhone draws on the cluster, from gal_dualscreen.conf
# (scripts/lib_carplay_view.sh, shared with the settings page's writer).
carplay_view_clear
CP_CARD=
if [ "$CARPLAY_OK" -eq 1 ]; then
    carplay_view_files "$CAR_MAKE"
    if [ -n "$CP_VIEW$CP_QUERY" ]; then
        echo "CarPlay map: view ${CP_VIEW:-full};${CP_QUERY:- iPhone defaults}"
    fi
fi

mount -ur "$APP_MOUNT" 2>/dev/null || true
APP_WRITABLE=0
echo "Installed preload target: $PRELOAD_SO_ALIAS"

# The untouched config was saved before anything was written (above).

# A repeated install is rebuilt from the first untouched backup. This avoids
# accumulating duplicate LD_PRELOAD/environment entries.
# ORIGINAL was just refreshed from the unit (above), so it is this unit's.
SOURCE="$ORIGINAL"

TEMP="$LOG_DIR/smartphone_integrator.json.new.$$"

# Point the hook at the SD-card log path. The SD card is writable right
# now (this script required it), and stays writable across a GAL restart
# that does not go through a fresh boot. It mounts read-only again on the
# next boot unless something remounts it before GAL starts -- which is
# before any interactive login shell could run a .profile-based
# "mount -uw" workaround. libgal_hook.so's own hook_vlog() already
# handles that case: if opening this path fails, it falls back to
# /tmp/gal_dualscreen.log automatically. hook_status.sh and
# runtime_debug.sh both check the SD path first and fall back to /tmp the
# same way, so no separate configuration is needed here for that case.
[ -n "$LOG_PATH_REQUESTED" ] || HOOK_LOG_PATH="$LOG_DIR/gal_dualscreen.log"
# Only emit the variable when asked, so the default install is
# byte-identical to before this option existed.
#
# Emit ONLY variables that differ from their built-in defaults.
#
# smartphone_integrator silently drops entries past a limit in this
# array: with 11 entries the whole injection vanished -- GAL started with
# no LD_PRELOAD and no GAL_DUALSCREEN_* at all, keeping only the last two
# (the stock LD_LIBRARY_PATH and IPL_CONFIG_DIR_GAL), while the config on
# disk still looked correct. Nothing reports this; the hook simply never
# loads. Nine entries were fine, so keep this list as short as possible
# and never assume a new variable is free.
OPT_ENV=
# GAL_STREAM_ENABLE and GAL_DUALSCREEN_CLUSTER_INPUT both default ON inside
# the hook (environment_flag_default_on), so the OFF value is the one that has
# to be emitted -- the reverse of what these two lines used to do. Emitting the
# ON value spent a slot saying what the hook already assumed, and, far worse,
# --no-stream and --no-cluster-input emitted NOTHING and so did nothing at all:
# the hook fell back to its default and turned the feature on anyway, while the
# summary below dutifully reported it as 0.
[ "$STREAM" -eq 0 ] && OPT_ENV="$OPT_ENV\"GAL_STREAM_ENABLE=0\", "
[ -n "$AAP_MINOR" ] && OPT_ENV="$OPT_ENV\"GAL_DUALSCREEN_AAP_MINOR=$AAP_MINOR\", "
[ "$CLUSTER_INPUT" -eq 0 ] && OPT_ENV="$OPT_ENV\"GAL_DUALSCREEN_CLUSTER_INPUT=0\", "
[ "$SECOND_SINK" -eq 0 ] && OPT_ENV="$OPT_ENV\"GAL_DUALSCREEN_SECOND_SINK=0\", "
[ "$INJECT_META" -eq 0 ] && OPT_ENV="$OPT_ENV\"GAL_DUALSCREEN_INJECT_META=0\", "
# --output is the only knob on this axis now; --no-secondary-render folds
# into it at parse time above.
[ -n "$OUTPUT" ] && [ "$OUTPUT" != gal ] && \
    OPT_ENV="$OPT_ENV\"GAL_DUALSCREEN_OUTPUT=$OUTPUT\", "
# 3 is the hook's built-in default displayable; only send a different one.
[ -n "$DISPLAYABLE" ] && [ "$DISPLAYABLE" -ne 3 ] && \
    OPT_ENV="$OPT_ENV\"GAL_VC_DISPLAYABLE_ID=$DISPLAYABLE\", "
# 140 is the hook's built-in default, so emitting it wastes one of the few
# env slots available. Only send it when it differs -- and the two MUST
# agree: if this said 160 while the hook defaulted to 140, running without
# --dpi would emit nothing and silently apply 140 while every message here
# claimed 160. tools/verify_constants.sh checks they match.
DPI_ENV=
[ "$DPI" -ne 140 ] && DPI_ENV="\"GAL_SECONDARY_DPI=$DPI\", "
# GAL_HOOK_LOG costs one of the ~10 usable slots, and without it the hook
# uses its own compiled-in path and still falls back to /tmp when the card
# is read-only -- which it is on every boot. The status scripts search the
# built-in path too, so omitting it changes where the log lands but not
# whether the tooling finds it. Emitted only when --log asked for a path.
LOG_ENV=
[ -n "$LOG_PATH_REQUESTED" ] && LOG_ENV="\"GAL_HOOK_LOG=$HOOK_LOG_PATH\", "
# The master switch is the card's: the hook takes a key from its settings file
# only when the environment has none, so a fixed 1 here made
# GAL_DUALSCREEN_ENABLE=0 in gal_dualscreen.conf do nothing (#101).
HOOK_ENABLE=1
if [ "`sed -n 's/^GAL_DUALSCREEN_ENABLE=\([01]\)[ 	]*$/\1/p' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`" = 0 ]; then
    HOOK_ENABLE=0
    echo "GAL_DUALSCREEN_ENABLE=0: the hook is installed but switched off. Android Auto"
    echo "  runs as stock, with no map on the cockpit, until it is 1 again."
fi
# The full trace is the settings file's (GAL_DUALSCREEN_DEBUG, the page's "Full
# trace"): a fixed value here made that line do nothing. Only --debug forces it.
DEBUG_ENV=
if [ "$DEBUG" -eq 1 ]; then DEBUG_ENV="\"GAL_DUALSCREEN_DEBUG=1\", "; fi
INJECTION="\"LD_PRELOAD=$PRELOAD_SO_ALIAS\", \"GAL_DUALSCREEN_ENABLE=$HOOK_ENABLE\", $DEBUG_ENV$OPT_ENV$LOG_ENV$DPI_ENV"

# Refuse to write an array that smartphone_integrator would silently
# truncate. At 11 entries the ENTIRE injection was dropped once -- GAL ran
# with no LD_PRELOAD at all while this file still looked correct on disk,
# and the only symptom was a hook that never loaded. Failing loudly here is
# worth more than one extra option.
INJECTED_COUNT=`echo "$INJECTION" | awk -F'", ' '{print NF-1}'`
EXISTING_COUNT=`awk '
BEGIN { in_children=0; in_gal=0; in_envs=0; line="" }
{
    if ($0 ~ /"children"[ 	]*:/) in_children=1
    if (in_children && !in_gal && $0 ~ /^[ 	]*"gal"[ 	]*:/) in_gal=1
    # The array is on one line on the Golf, one entry per line on VWG11:
    # gather it up to the closing bracket either way.
    if (in_gal && !in_envs && $0 ~ /^[ 	]*"envs"[ 	]*:\[/) {
        in_envs=1; line=$0; sub(/^[^\[]*\[/, "", line)
    } else if (in_envs) line=line $0
    if (in_envs && line ~ /\]/) {
        sub(/\].*$/, "", line)
        n=split(line, parts, /"[ 	]*,[ 	]*"/)
        if (line ~ /^[ 	]*$/) n=0
        print n; exit
    }
}' "$SOURCE"`
[ -n "$EXISTING_COUNT" ] || EXISTING_COUNT=0
ENTRY_COUNT=`expr $INJECTED_COUNT + $EXISTING_COUNT`
echo "Environment entries: $INJECTED_COUNT injected + $EXISTING_COUNT already in the stock config"
if [ "$ENTRY_COUNT" -gt 10 ]; then
    echo "Refusing to install: $ENTRY_COUNT environment entries." >&2
    echo "smartphone_integrator silently drops the whole array past ~10," >&2
    echo "so the hook would never load and nothing would report it." >&2
    echo "Drop an option -- the default for --dpi costs nothing." >&2
    exit 3
fi
echo "Environment entries: $ENTRY_COUNT (limit 10)"

awk -v injection="$INJECTION" '
BEGIN { in_children=0; in_gal=0; patched=0 }
{
    if ($0 ~ /"children"[ 	]*:/) in_children=1
    if (in_children && !in_gal && $0 ~ /^[ 	]*"gal"[ 	]*:/) in_gal=1
    if (in_gal && !patched && $0 ~ /^[ 	]*"envs"[ 	]*:\[/) {
        sub(/\[/, "[" injection)
        patched=1
    }
    print
}
END { if (!patched) exit 3 }
' "$SOURCE" > "$TEMP" || {
    rm -f "$TEMP"
    echo "Could not locate children.gal.envs in $SOURCE" >&2
    exit 1
}

grep -q "LD_PRELOAD=$PRELOAD_SO_ALIAS" "$TEMP" || {
    rm -f "$TEMP"
    echo "Generated supervisor config failed verification" >&2
    exit 1
}

# CarPlay: the same edit, on the "carplay" child (dio_manager). Built into the
# same file because a repeated install starts again from the untouched
# original, and the uninstall puts that original back: both phones' entries
# always come and go together. CarPlay is asked for the cluster map
# window's size, read above, so its stream fills the player's window.
if [ "$CARPLAY_OK" -eq 1 ]; then
    CP_INJECTION="\"LD_PRELOAD=$CARPLAY_PRELOAD\", \"ALTSCREEN111_WIDTH=$CP_W\", \"ALTSCREEN111_HEIGHT=$CP_H\", "
    CP_ADDED=3
    if [ "$CP_SCALE" -ne 100 ]; then
        CP_INJECTION="$CP_INJECTION\"ALTSCREEN111_WIDTH_MM=$CP_W_MM\", \"ALTSCREEN111_HEIGHT_MM=$CP_H_MM\", "
        CP_ADDED=`expr $CP_ADDED + 2`
    fi
    if [ -n "$CP_ZOOM" ]; then
        CP_INJECTION="$CP_INJECTION\"ALTSCREEN111_ZOOM_FACTOR=$CP_ZOOM\", "
        CP_ADDED=`expr $CP_ADDED + 1`
    fi
    CP_EXISTING=`awk '
    BEGIN { in_children=0; in_cp=0; in_envs=0; line="" }
    {
        if ($0 ~ /"children"[ 	]*:/) in_children=1
        if (in_children && !in_cp && $0 ~ /^[ 	]*"carplay"[ 	]*:/) in_cp=1
        # One line on the Golf, one entry per line on VWG11 and Audi AUG22:
        # gathered up to the closing bracket, as for gal above. Reading only
        # the first line counted 0 there and missed another mod LD_PRELOAD.
        if (in_cp && !in_envs && $0 ~ /^[ 	]*"envs"[ 	]*:\[/) {
            in_envs=1; line=$0; sub(/^[^\[]*\[/, "", line)
        } else if (in_envs) line=line $0
        if (in_envs && line ~ /\]/) {
            sub(/\].*$/, "", line)
            if (line ~ /LD_PRELOAD/) { print "preload"; exit }
            n=split(line, parts, /"[ 	]*,[ 	]*"/)
            if (line ~ /^[ 	]*$/) n=0
            print n; exit
        }
    }' "$SOURCE"`
    if [ "$CP_EXISTING" = preload ]; then
        CARPLAY_OK=0; CARPLAY_WHY="CarPlay already has a preloaded library (another CarPlay mod?)"
    elif [ -z "$CP_EXISTING" ]; then
        CARPLAY_OK=0; CARPLAY_WHY="no carplay entry in the supervisor config"
    elif [ `expr $CP_EXISTING + $CP_ADDED` -gt 10 ]; then
        CARPLAY_OK=0; CARPLAY_WHY="its environment list would pass the limit of 10"
    else
        awk -v injection="$CP_INJECTION" '
        BEGIN { in_children=0; in_cp=0; patched=0 }
        {
            if ($0 ~ /"children"[ 	]*:/) in_children=1
            if (in_children && !in_cp && $0 ~ /^[ 	]*"carplay"[ 	]*:/) in_cp=1
            if (in_cp && !patched && $0 ~ /^[ 	]*"envs"[ 	]*:\[/) {
                sub(/\[/, "[" injection)
                patched=1
            }
            print
        }
        END { if (!patched) exit 3 }
        ' "$TEMP" > "$TEMP.cp" && grep -q "LD_PRELOAD=$CARPLAY_PRELOAD" "$TEMP.cp" && \
            grep -q "LD_PRELOAD=$PRELOAD_SO_ALIAS" "$TEMP.cp" && cp "$TEMP.cp" "$TEMP" && rm -f "$TEMP.cp" || {
            rm -f "$TEMP.cp"
            CARPLAY_OK=0; CARPLAY_WHY="the carplay entry could not be edited"
        }
    fi
    if [ "$CARPLAY_OK" -eq 1 ]; then
        echo "CarPlay map: added to dio_manager's start-up ($CP_EXISTING + $CP_ADDED environment entries)."
    else
        echo "CarPlay map: not installed, $CARPLAY_WHY. The Android Auto map is unaffected."
    fi
fi
LD_LIBRARY_PATH="$VALIDATOR_LD_LIBRARY_PATH" "$JSONLINT" --file "$TEMP" || {
    rm -f "$TEMP"
    echo "Generated supervisor config failed jsonlint validation" >&2
    exit 1
}

mount -uw "$SYSTEM_MOUNT" 2>/dev/null || {
    rm -f "$TEMP"
    echo "Cannot remount $SYSTEM_MOUNT read-write" >&2
    exit 1
}
SYSTEM_WRITABLE=1
if [ "$ON_UNIT" != 1 ]; then
    cp "$TARGET_CONFIG" "$BACKUP_DIR/smartphone_integrator.json.before_enable.$$"
fi
# The unit's recovery copy was written before anything else (above); check it
# again right before the config is replaced.
if grep -q 'libgal_hook.so' "$PERSISTENT_BACKUP" 2>/dev/null; then
    echo "Persistent recovery copy unexpectedly contains the hook: $PERSISTENT_BACKUP" >&2
    exit 1
fi
LD_LIBRARY_PATH="$VALIDATOR_LD_LIBRARY_PATH" "$JSONLINT" --file "$PERSISTENT_BACKUP" || {
    echo "Persistent recovery copy failed jsonlint: $PERSISTENT_BACKUP" >&2
    exit 1
}
SYSTEM_TEMP="$TARGET_CONFIG.gal-dualscreen-new"
cp "$TEMP" "$SYSTEM_TEMP" || {
    rm -f "$TEMP"
    echo "Could not stage $SYSTEM_TEMP" >&2
    exit 1
}
chmod 644 "$SYSTEM_TEMP" 2>/dev/null || true
grep -q "LD_PRELOAD=$PRELOAD_SO_ALIAS" "$SYSTEM_TEMP" || {
    rm -f "$TEMP"
    echo "Staged supervisor config failed verification" >&2
    exit 1
}
LD_LIBRARY_PATH="$VALIDATOR_LD_LIBRARY_PATH" "$JSONLINT" --file "$SYSTEM_TEMP" || {
    rm -f "$TEMP"
    echo "Staged supervisor config failed jsonlint validation" >&2
    exit 1
}
mv "$SYSTEM_TEMP" "$TARGET_CONFIG" || {
    rm -f "$TEMP"
    echo "Could not atomically install $TARGET_CONFIG" >&2
    exit 1
}
SYSTEM_TEMP=
LD_LIBRARY_PATH="$VALIDATOR_LD_LIBRARY_PATH" "$JSONLINT" --file "$TARGET_CONFIG" || {
    echo "Installed config failed validation; restoring persistent original" >&2
    if cp "$PERSISTENT_BACKUP" "$TARGET_CONFIG"; then
        echo "Restored $TARGET_CONFIG from $PERSISTENT_BACKUP" >&2
    else
        echo "CRITICAL: restore from $PERSISTENT_BACKUP also failed" >&2
        echo "CRITICAL: $TARGET_CONFIG is left in a state that failed jsonlint" >&2
        echo "CRITICAL: fix this file manually before rebooting the unit" >&2
    fi
    rm -f "$TEMP"
    exit 1
}
rm -f "$TEMP"
if [ "$CARPLAY_OK" -eq 1 ]; then carplay_pf_open; else carplay_pf_close; fi
sync
mount -ur "$SYSTEM_MOUNT" 2>/dev/null || true
SYSTEM_WRITABLE=0
trap - 0 1 2 15

echo "Hook environment installed for the supervisor-owned GAL."
echo "  persistent config: $TARGET_CONFIG"
echo "  persistent recovery: $PERSISTENT_BACKUP"
echo "  preload target: $PRELOAD_SO_ALIAS"
echo "    on the internal /mnt/app partition, not the SD card -- avoids the"
echo "    SD-card mount-timing race at GAL's boot-time launch."
echo "  output mode: $OUTPUT (video forwarded to stream-player)"
if [ "$FRAME_MODE" = 1080p ] || [ "$FRAME_MODE" = 720p ]; then
    echo "  cluster: Android Auto ${FRAME_W}x${FRAME_H} @ 30 fps (margins ${MARGIN_W}x${MARGIN_H}, 1:1 test), DPI $EFFECTIVE_DPI, ${MAP_W}x${MAP_H} window"
elif [ "$FULL_FRAME" = 1 ]; then
    echo "  cluster: Android Auto ${FRAME_W}x${FRAME_H} @ 30 fps (full frame, pixel aspect ${PIXEL_ASPECT_E4}/10000), DPI $EFFECTIVE_DPI, ${MAP_W}x${MAP_H} window"
else
    echo "  cluster: Android Auto ${FRAME_W}x${FRAME_H} @ 30 fps (margins ${MARGIN_W}x${MARGIN_H}), DPI $EFFECTIVE_DPI, ${MAP_W}x${MAP_H} window"
fi
if [ "$CARPLAY_OK" -eq 1 ]; then echo "  CarPlay map: installed, ${MAP_W}x${MAP_H}"; else echo "  CarPlay map: no ($CARPLAY_WHY)"; fi
echo "  debug logs: $DEBUG"
echo "  second sink: $SECOND_SINK   inject metadata: $INJECT_META"
# The hook reads GAL_DUALSCREEN_AAP_MINOR from its own copy of the settings at
# run time, so --aap-minor is not the only source. Without the flag this line
# used to say "2 (stock)" while the hook was in fact using the file's value --
# which sent two testers (#19, #37) chasing a protocol version they were not
# running. Report what will actually be used.
AAP_MINOR_CONF=`sed -n 's/^GAL_DUALSCREEN_AAP_MINOR=\([0-9]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
if [ -n "$AAP_MINOR" ]; then
    echo "  AAP minor version: $AAP_MINOR (--aap-minor)"
elif [ -n "$AAP_MINOR_CONF" ]; then
    echo "  AAP minor version: $AAP_MINOR_CONF (from gal_dualscreen.conf)"
else
    echo "  AAP minor version: 2 (stock)"
fi
echo "  stream forwarding: $STREAM"
echo "  cluster input service: $CLUSTER_INPUT"
echo "  hook log: $HOOK_LOG_PATH"
echo "    falls back to /tmp/gal_dualscreen.log (RAM-backed, does not survive"
echo "    a reboot) if the SD card is read-only when GAL starts -- true on"
echo "    every boot unless the SD card is remounted -uw before GAL starts."

# ---- Java interface: the two patches that decide whether the map stays up ----
# NavActiveIgnore must be loaded, and the turn-by-turn jar must not be. Both are
# single lines in the Java start-up script, edited through lsd_jar.sh, which
# checks every change before it replaces the file.
LSD_SH=/mnt/app/eso/hmi/lsd/lsd.sh
NAVIGNORE_MARKER=/mnt/app/eso/hmi/lsd/.aacluster_navignore_added
# Firmware where the bundled NavActiveIgnore.jar has been seen working. It is a
# Java patch: on a firmware it does not fit, the centre screen may not start,
# so it is never added automatically anywhere else.
# Where it is added without being asked is "navignore" in profiles.conf: trains
# where owners ran this same jar, or the toolbox's copy of it, and sent logs
# showing it loaded (#15). Those logs came from the green menu, which only runs
# once the centre screen has started, so the patch fits.
# CLUSTERMAP_ADD_NAVIGNORE=1 in gal_dualscreen.conf: add it on any other
# firmware too, when the owner asks. It is the same jar the toolbox applies,
# but done here it gets lsd.sh.before_* backups and is removed again by
# uninstall. Off by default: on a firmware it does not fit, the centre screen
# may not start (see docs/Install.md, Safety and recovery).
NAVIGNORE_ASKED=`sed -n 's/^CLUSTERMAP_ADD_NAVIGNORE=\([01]\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
# Never where profiles.conf says "nonavignore": with it, Android Auto stopped
# working on an S2125 (#39, FAILED_NO_GAL_DEVICE). Owners updated to
# MHI2_ER_VWG11_K3342 run it fine with Android Auto (#39, #28; the #28 freeze
# was an edited gal.json). The Audi A4/Q5 (AUG22) is no longer on that list:
# a K3344 drops the map at every route without it (#14), and a K3346 runs
# the Audi build from M.I.B., so there it is added when the owner asks.
NAVIGNORE_NEVER=0
if train_has "$PROFILES" "$TRAIN" nonavignore; then NAVIGNORE_NEVER=1; fi
# An Audi A6/A7 C7.5 train with no line in profiles.conf (one that installs
# through a GAL_PROFILE_TRIAL line): same interface as K3663 and K3341, where
# NavActiveIgnore and, for CarPlay, the hidden route keep the map during a
# route. Three owners lost the map at "Go" without them (#127 P3236, P3634,
# #168 P3327).
AU57X_UNLISTED=0
case "$TRAIN" in
    *_AU57x_*) if ! train_listed "$PROFILES" "$TRAIN"; then AU57X_UNLISTED=1; fi ;;
esac
# Which build: the toolbox's patches VW classes (de.vw.mib.asl.*), most of
# which the A6/A7 C7.5 interface does not have; there the Audi build M.I.B.
# installs (harman-f; thirdparty/navactiveignore-audi) goes in instead,
# under the same name on the unit.
NAVIGNORE_SRC="$CARD_ROOT/thirdparty/NavActiveIgnore.jar"
NAVIGNORE_BUILD="toolbox (VW)"
case "$TRAIN" in
    # Every Audi interface is de.audi.*: the A3 8V (AU37x) and A4/Q5 (AUG22)
    # get the Audi build too. Car-tested on the A7 only; elsewhere it is added
    # only when the owner asks (CLUSTERMAP_ADD_NAVIGNORE=1), never on a
    # "nonavignore" train.
    # Porsche (POG24, PCM 4.0) has the same de.audi.* classes the Audi build
    # replaces and none of de.vw.mib.asl.*: an owner ran this exact file on a
    # Panamera 971 K5137 (#322). Only when asked, as on Audi.
    *_AU*|*_POG*) NAVIGNORE_SRC="$CARD_ROOT/thirdparty/NavActiveIgnore_Audi.jar"; NAVIGNORE_BUILD="Audi" ;;
esac
# The installer only put the jar file behind a NavActiveIgnore line that was
# already in lsd.sh (#24 below): uninstall takes the file out again, and
# leaves the line, so the unit is as it was (#318).
NAVIGNORE_JAR_MARKER=/mnt/app/eso/hmi/lsd/.aacluster_navignore_jar_added
echo
if [ ! -r "$LSD_SH" ] || [ ! -r "$CARD_ROOT/lsd_jar.sh" ]; then
    echo "WARNING: cannot check the Java interface ($LSD_SH or lsd_jar.sh missing)." >&2
else
    NAV_HAVE=`file_size /mnt/app/eso/hmi/lsd/jars/NavActiveIgnore.jar`
    NAV_WANT=`file_size "$NAVIGNORE_SRC"`
    # The start-up line without the jar file behind it: Java skips a missing
    # jar without a word, so "loaded" was reported while the cockpit still
    # dropped the map at the first route (#24, a P4512_2 whose lsd/jars held
    # only the two stock jars). Put the file back before the checks below.
    # Not on VWG11 (K3342) unless the owner asked: there NavActiveIgnore stops
    # CarPlay connecting, and a line with no jar was doing nothing, so the
    # car's CarPlay worked; filling it in broke CarPlay, and uninstall left
    # the jar (#318).
    NAV_FILL=1
    case "$TRAIN" in
        *_VWG11_*) [ "$NAVIGNORE_ASKED" = 1 ] || NAV_FILL=0 ;;
    esac
    if [ -z "$NAV_HAVE" ] || [ "$NAV_HAVE" = 0 ]; then
        if [ "$NAV_FILL" -eq 0 ] && sh "$CARD_ROOT/lsd_jar.sh" loaded NavActiveIgnore.jar; then
            echo "Java check: NavActiveIgnore has its start-up line, but the jar file is missing."
            echo "  Left as it is: on $TRAIN NavActiveIgnore stops CarPlay connecting (#318)."
            echo "  For Android Auto only, CLUSTERMAP_ADD_NAVIGNORE=1 puts the jar in."
        elif sh "$CARD_ROOT/lsd_jar.sh" loaded NavActiveIgnore.jar && [ "$NAVIGNORE_NEVER" -eq 0 ] &&
           [ "$KEEP_NAVIGNORE" -eq 0 ]; then
            echo "Java check: NavActiveIgnore has its start-up line, but the jar file is missing."
            if [ -r "$NAVIGNORE_SRC" ] && sh "$CARD_ROOT/lsd_jar.sh" add NavActiveIgnore.jar "$NAVIGNORE_SRC"; then
                NAV_HAVE=`file_size /mnt/app/eso/hmi/lsd/jars/NavActiveIgnore.jar`
                if [ -n "$NAV_HAVE" ] && [ "$NAV_HAVE" != 0 ] && mount -uw /mnt/app 2>/dev/null; then
                    : > "$NAVIGNORE_JAR_MARKER"
                    mount -ur /mnt/app 2>/dev/null || true
                fi
            else
                echo "WARNING: could not copy NavActiveIgnore.jar; the cockpit will drop the map" >&2
                echo "         when the phone starts a route. Apply it from the toolbox:" >&2
                echo "         Customization > Navigation." >&2
            fi
        fi
    fi
    if sh "$CARD_ROOT/lsd_jar.sh" loaded NavActiveIgnore.jar && [ "$NAVIGNORE_NEVER" -eq 1 ] &&
       [ "$NAVIGNORE_BUILD" = Audi ] && [ -n "$NAV_WANT" ] && [ "$NAV_HAVE" = "$NAV_WANT" ]; then
        # An Audi owner's own M.I.B. install of the Audi build (a Q5 FY on
        # K3346 has it): the warning below is about the VW build.
        echo "Java check: NavActiveIgnore (Audi build) is loaded; left as it is."
    elif sh "$CARD_ROOT/lsd_jar.sh" loaded NavActiveIgnore.jar && [ "$NAVIGNORE_NEVER" -eq 1 ]; then
        echo "WARNING: NavActiveIgnore is loaded. On firmware $TRAIN it has stopped" >&2
        echo "         Android Auto (#39). If it does, remove it with the toolbox or" >&2
        echo "         this package's uninstall, or update to MHI2_ER_VWG11_K3342." >&2
    elif sh "$CARD_ROOT/lsd_jar.sh" loaded NavActiveIgnore.jar; then
        echo "Java check: NavActiveIgnore is loaded (it was already on the unit, or added above)."
        # A6/A7: the VW build there patches classes this interface lacks.
        case "$TRAIN" in
            *_AU*)
                if [ -n "$NAV_WANT" ] && [ "$NAV_HAVE" != "$NAV_WANT" ]; then
                    # The toolbox's VW build patches de.vw.* classes an Audi
                    # interface does not have, so it does nothing there and
                    # the cockpit still drops the map at a route (#155). When
                    # the owner asked for NavActiveIgnore, put the Audi build
                    # in its place; lsd_jar.sh keeps the old file beside it.
                    if [ "$NAVIGNORE_ASKED" = 1 ] && [ "$KEEP_NAVIGNORE" -eq 0 ] &&
                       sh "$CARD_ROOT/lsd_jar.sh" add NavActiveIgnore.jar "$NAVIGNORE_SRC"; then
                        echo "Java check: NavActiveIgnore.jar (${NAV_HAVE:-unreadable} bytes, the VW build) replaced"
                        echo "            by the Audi build ($NAV_WANT bytes), as CLUSTERMAP_ADD_NAVIGNORE=1 asks."
                    else
                        echo "WARNING: the loaded NavActiveIgnore.jar (${NAV_HAVE:-unreadable} bytes) is not the Audi" >&2
                        echo "         build this unit needs ($NAV_WANT bytes, as M.I.B. installs it)." >&2
                        echo "         CLUSTERMAP_ADD_NAVIGNORE=1 on the card puts the Audi build in its place." >&2
                    fi
                fi ;;
        esac
    elif sh "$CARD_ROOT/lsd_jar.sh" loaded CarPlayNavigationPatch.jar; then
        # CarPlay Maps VC ships the same nine classes under another name.
        echo "Java check: CarPlayNavigationPatch is loaded (the same patch as NavActiveIgnore)."
    elif [ "$NAVIGNORE_NEVER" -eq 1 ]; then
        echo "Java check: NavActiveIgnore is not loaded, and is never added on $TRAIN"
        if [ "$NAVIGNORE_ASKED" = 1 ]; then
            echo "            (CLUSTERMAP_ADD_NAVIGNORE=1 ignored: it broke Android Auto on this firmware, #39)."
            echo "            Owners updated to MHI2_ER_VWG11_K3342 have it working (#39, #28)."
        fi
    elif [ "$KEEP_NAVIGNORE" -eq 1 ]; then
        echo "Java check: NavActiveIgnore is NOT loaded and was left alone (--no-navignore)."
        echo "            The cluster will drop its map when the phone navigates."
    else
        NAV_OK=0
        NAV_WHY="firmware $TRAIN"
        if train_has "$PROFILES" "$TRAIN" navignore; then NAV_OK=1; fi
        if [ "$NAV_OK" -eq 0 ] && [ "$NAVIGNORE_ASKED" = 1 ]; then
            NAV_OK=1; NAV_WHY="asked for by CLUSTERMAP_ADD_NAVIGNORE=1 on $TRAIN"
        fi
        if [ "$NAV_OK" -eq 0 ] && [ "$AU57X_UNLISTED" -eq 1 ]; then
            NAV_OK=1; NAV_WHY="A6/A7 C7.5 firmware $TRAIN, as on K3663 and K3341"
        fi
        if [ "$NAV_OK" -eq 1 ]; then
            echo "Java check: NavActiveIgnore is not loaded; adding the $NAVIGNORE_BUILD build ($NAV_WHY)."
            if ! train_has "$PROFILES" "$TRAIN" navignore; then
                echo "            It changes the script that starts the centre screen, and is not"
                echo "            added by itself here: if the screen stays black after the reboot, run"
                echo "            this package's uninstall (an UNINSTALL file on the card, see"
                echo "            docs/Install.md), which takes it out again."
            fi
            if [ ! -r "$NAVIGNORE_SRC" ]; then
                echo "WARNING: the $NAVIGNORE_BUILD NavActiveIgnore build is not in this package; not added." >&2
            elif sh "$CARD_ROOT/lsd_jar.sh" add NavActiveIgnore.jar "$NAVIGNORE_SRC"; then
                if mount -uw /mnt/app 2>/dev/null; then : > "$NAVIGNORE_MARKER"; mount -ur /mnt/app 2>/dev/null || true; fi
            else
                echo "WARNING: could not add NavActiveIgnore; lsd.sh is unchanged." >&2
                echo "         Apply it from the toolbox: Customization > Navigation." >&2
            fi
        else
            echo "WARNING: NavActiveIgnore is NOT loaded, and it is not added automatically" >&2
            echo "         on firmware $TRAIN. Without it the cluster drops the map as" >&2
            echo "         soon as the phone starts a route. To have this installer add" >&2
            echo "         it, put CLUSTERMAP_ADD_NAVIGNORE=1 in gal_dualscreen.conf and" >&2
            echo "         install again; or apply it yourself:" >&2
            if [ "$NAVIGNORE_BUILD" = Audi ]; then
                echo "         M.I.B. > Navigation > NavActiveIgnore > Enable dual navigation" >&2
                echo "         (the Audi build; the MIB2 Toolbox one is for VW and does not fit)." >&2
            else
                echo "         MIB2 Toolbox > Customization > Navigation > Ignore" >&2
                echo "         navigation-active status." >&2
            fi
            echo "         It edits the script that starts the centre screen: check SSH" >&2
            echo "         works first, and keep a copy: cp $LSD_SH $LSD_SH.myback" >&2
        fi
    fi
    # VWG11 (K3342): with NavActiveIgnore loaded CarPlay no longer connects, on
    # four owners' cars (#62, #106, two on #111; dio_manager stops at start-up
    # in the one set of logs). Android Auto runs fine with it. Cause not found.
    case "$TRAIN" in
        *_VWG11_*)
            if [ "$NAVIGNORE_NEVER" -eq 0 ] && sh "$CARD_ROOT/lsd_jar.sh" loaded NavActiveIgnore.jar; then
                echo "NOTE: on $TRAIN, owners report that CarPlay no longer connects while"
                echo "      NavActiveIgnore is loaded (#62, #106, #111). Android Auto is not"
                echo "      affected. If you use an iPhone and it stops connecting, set"
                echo "      CLUSTERMAP_ADD_NAVIGNORE=0 and run this package's uninstall, then"
                echo "      install again (or remove it where you applied it: MIB2 Toolbox)."
            fi ;;
    esac
    TBT_OK=0
    if train_has "$PROFILES" "$TRAIN" arrows; then TBT_OK=1; fi
    # Loaded already and added by this package: replaced when the card has
    # another build (lsd_jar.sh add compares sizes).
    if [ "$WITH_ARROWS" -eq 1 ] && [ -f /mnt/app/eso/hmi/lsd/.aacluster_tbt_added ] &&
       sh "$CARD_ROOT/lsd_jar.sh" loaded VCAndroidAuto.jar; then
        sh "$CARD_ROOT/lsd_jar.sh" add VCAndroidAuto.jar "$CARD_ROOT/thirdparty/VCAndroidAuto.jar" ||
            echo "WARNING: could not update VCAndroidAuto.jar; the loaded copy stays." >&2
    fi
    if [ "$WITH_ARROWS" -eq 1 ] && ! sh "$CARD_ROOT/lsd_jar.sh" loaded VCAndroidAuto.jar; then
        if [ "$TBT_OK" -eq 1 ]; then
            echo "Java check: adding VCAndroidAuto.jar beside the map (CLUSTERMAP_KEEP_ARROWS=1)."
            if ! sh "$CARD_ROOT/turn_by_turn.sh" keep_own; then
                echo "WARNING: could not keep a copy of your own VCAndroidAuto.jar; the arrows were not added." >&2
            elif sh "$CARD_ROOT/lsd_jar.sh" add VCAndroidAuto.jar "$CARD_ROOT/thirdparty/VCAndroidAuto.jar"; then
                if mount -uw /mnt/app 2>/dev/null; then : > /mnt/app/eso/hmi/lsd/.aacluster_tbt_added; mount -ur /mnt/app 2>/dev/null || true; fi
            else
                echo "WARNING: could not add VCAndroidAuto.jar; lsd.sh is unchanged." >&2
            fi
        else
            echo "WARNING: CLUSTERMAP_KEEP_ARROWS=1 ignored: the arrows jar is not known to" >&2
            echo "         work on firmware $TRAIN." >&2
        fi
    fi
    if sh "$CARD_ROOT/lsd_jar.sh" loaded VCAndroidAuto.jar; then
        if [ "$KEEP_TBT" -eq 1 ]; then
            echo "Java check: VCAndroidAuto.jar is loaded and was kept with the map."
            case "$TRAIN" in
                *_VWG*) echo "            On VW, expect the cluster map to go blank when a route starts." ;;
            esac
        elif sh "$CARD_ROOT/turn_by_turn.sh" remove; then
            :
        else
            echo "WARNING: could not remove the VCAndroidAuto.jar line; lsd.sh is unchanged." >&2
            echo "         The hook is installed, but the map may fail when a route starts." >&2
        fi
    else
        echo "Java check: VCAndroidAuto.jar is not loaded (good)."
    fi
    # One extra build of the arrows jar beside the map, never together with
    # VCAndroidAuto.jar (they carry the same classes):
    #   CLUSTERMAP_TURN_INFO=1  VCAndroidAutoTurns.jar: turn data and track
    #     info, the cockpit's view (arrows or map) left to the stock logic so
    #     the map should stay up with the cockpit's arrow beside it.
    #   CLUSTERMAP_MUSIC_INFO=1 VCAndroidAutoMusic.jar: track info only, no
    #     turn data.
    # TURN_INFO wins when both are set. Each jar the installer adds gets a
    # marker, and only marked jars are ever removed.
    CONF_FILE="$PRELOAD_WRITE_DIR/gal_dualscreen.conf"
    TURNS_ASKED=`sed -n 's/^CLUSTERMAP_TURN_INFO=\([01]\)[ 	]*$/\1/p' "$CONF_FILE" 2>/dev/null | tail -1`
    MUSIC_ASKED=`sed -n 's/^CLUSTERMAP_MUSIC_INFO=\([01]\)[ 	]*$/\1/p' "$CONF_FILE" 2>/dev/null | tail -1`
    FULL_JAR=0
    if sh "$CARD_ROOT/lsd_jar.sh" loaded VCAndroidAuto.jar; then FULL_JAR=1; fi
    WANT_JAR=
    WANT_KEY=
    WANT_WHAT=
    if [ "$TURNS_ASKED" = 1 ]; then
        WANT_JAR=VCAndroidAutoTurns.jar
        WANT_KEY=CLUSTERMAP_TURN_INFO
        WANT_WHAT="turn info and track info, cockpit view left to the cockpit"
    elif [ "$MUSIC_ASKED" = 1 ]; then
        WANT_JAR=VCAndroidAutoMusic.jar
        WANT_KEY=CLUSTERMAP_MUSIC_INFO
        WANT_WHAT="track info on the cockpit, no turn data"
    fi
    # infok3342 (profiles.conf): the music and turn-info builds made for
    # K3342, whose stock code is older than the Golf's the other builds come
    # from (VCAndroidAutoMusic_K3342.jar, VCAndroidAutoTurns_K3342.jar on the
    # card). On the unit they keep the usual names, so updates and the
    # uninstall are the same.
    WANT_SRC=$WANT_JAR
    MUSIC_OWN_BUILD=0
    if [ -n "$WANT_JAR" ] && train_has "$PROFILES" "$TRAIN" infok3342; then
        case "$WANT_JAR" in
            VCAndroidAutoTurns.jar) WANT_SRC=VCAndroidAutoTurns_K3342.jar ;;
            *) WANT_SRC=VCAndroidAutoMusic_K3342.jar ;;
        esac
        MUSIC_OWN_BUILD=1
    fi
    if [ "$FULL_JAR" -eq 1 ] && [ -n "$WANT_JAR" ]; then
        echo "WARNING: $WANT_KEY=1 ignored: VCAndroidAuto.jar is loaded" >&2
        echo "         (CLUSTERMAP_KEEP_ARROWS=1) and carries the same classes." >&2
        WANT_JAR=
    fi
    FOREIGN_JAR=
    for EXTRA_JAR in VCAndroidAutoMusic.jar VCAndroidAutoTurns.jar; do
        case "$EXTRA_JAR" in
            VCAndroidAutoMusic.jar) EXTRA_MARKER=/mnt/app/eso/hmi/lsd/.aacluster_music_added ;;
            *) EXTRA_MARKER=/mnt/app/eso/hmi/lsd/.aacluster_turns_added ;;
        esac
        if [ "$EXTRA_JAR" = "$WANT_JAR" ]; then
            continue
        fi
        if ! sh "$CARD_ROOT/lsd_jar.sh" loaded $EXTRA_JAR; then
            continue
        fi
        if [ -f "$EXTRA_MARKER" ]; then
            echo "Java check: removing $EXTRA_JAR (not asked for in gal_dualscreen.conf)."
            if sh "$CARD_ROOT/lsd_jar.sh" remove $EXTRA_JAR; then
                if mount -uw /mnt/app 2>/dev/null; then rm -f "$EXTRA_MARKER"; mount -ur /mnt/app 2>/dev/null || true; fi
            else
                echo "WARNING: could not remove $EXTRA_JAR; lsd.sh is unchanged." >&2
            fi
        else
            FOREIGN_JAR=$EXTRA_JAR
            echo "WARNING: $EXTRA_JAR is loaded and this installer did not add it." >&2
            echo "         Never load two of VCAndroidAuto.jar, VCAndroidAutoMusic.jar and" >&2
            echo "         VCAndroidAutoTurns.jar together: they carry the same classes." >&2
        fi
    done
    # The music and turn-info jars also go on where only they were checked.
    INFO_OK=$TBT_OK
    if train_has "$PROFILES" "$TRAIN" info; then INFO_OK=1; fi
    if [ "$MUSIC_OWN_BUILD" -eq 1 ]; then INFO_OK=1; fi
    if [ -n "$WANT_JAR" ]; then
        case "$WANT_JAR" in
            VCAndroidAutoMusic.jar) WANT_MARKER=/mnt/app/eso/hmi/lsd/.aacluster_music_added ;;
            *) WANT_MARKER=/mnt/app/eso/hmi/lsd/.aacluster_turns_added ;;
        esac
        if [ "$INFO_OK" -ne 1 ]; then
            echo "WARNING: $WANT_KEY=1 ignored: $WANT_JAR is not known to" >&2
            echo "         work on firmware $TRAIN." >&2
        elif sh "$CARD_ROOT/lsd_jar.sh" loaded $WANT_JAR; then
            echo "Java check: $WANT_JAR is loaded ($WANT_WHAT)."
            # Loaded already: replaced when the card has another build
            # (lsd_jar.sh add compares sizes). Until v1.2.7 it never was, so
            # cars kept their first copy (#24). Only this package builds jars
            # by these two names, so no marker is needed to call it ours.
            sh "$CARD_ROOT/lsd_jar.sh" add $WANT_JAR "$CARD_ROOT/thirdparty/$WANT_SRC" ||
                echo "WARNING: could not update $WANT_JAR; the loaded copy stays." >&2
        elif [ -n "$FOREIGN_JAR" ]; then
            echo "WARNING: $WANT_KEY=1 ignored: remove $FOREIGN_JAR first." >&2
        else
            if [ "$WANT_SRC" != "$WANT_JAR" ]; then
                echo "Java check: adding $WANT_JAR, the build for this firmware ($WANT_SRC; $WANT_KEY=1: $WANT_WHAT)."
            else
                echo "Java check: adding $WANT_JAR ($WANT_KEY=1: $WANT_WHAT)."
            fi
            if sh "$CARD_ROOT/lsd_jar.sh" add $WANT_JAR "$CARD_ROOT/thirdparty/$WANT_SRC"; then
                if mount -uw /mnt/app 2>/dev/null; then : > "$WANT_MARKER"; mount -ur /mnt/app 2>/dev/null || true; fi
            else
                echo "WARNING: could not add $WANT_JAR; lsd.sh is unchanged." >&2
            fi
        fi
    fi
    # CLUSTERMAP_TURN_TEXT=auto|always|never: when the turns jar sends the
    # road name ("towards ...") to the cockpit. auto: only while the cockpit
    # is not showing the map, which already has Google's own card. The jar
    # reads it when the centre screen starts.
    TURN_TEXT_FILE=/mnt/app/root/vcaa_turn_text
    if [ "$WANT_JAR" = VCAndroidAutoTurns.jar ]; then
        TURN_TEXT=`sed -n 's/^CLUSTERMAP_TURN_TEXT=\([a-z]*\)[ 	]*$/\1/p' "$CONF_FILE" 2>/dev/null | tail -1`
        case "$TURN_TEXT" in
            auto|always|never) ;;
            "") TURN_TEXT=auto ;;
            *) echo "WARNING: CLUSTERMAP_TURN_TEXT=$TURN_TEXT is not auto, always or never; using auto." >&2
               TURN_TEXT=auto ;;
        esac
        if mount -uw /mnt/app 2>/dev/null; then
            echo "$TURN_TEXT" > "$TURN_TEXT_FILE" || echo "WARNING: could not write $TURN_TEXT_FILE" >&2
            mount -ur /mnt/app 2>/dev/null || true
        fi
        echo "Turn info: road name on the cockpit: $TURN_TEXT"
    elif [ -f "$TURN_TEXT_FILE" ]; then
        if mount -uw /mnt/app 2>/dev/null; then rm -f "$TURN_TEXT_FILE"; mount -ur /mnt/app 2>/dev/null || true; fi
    fi
fi

# ---- CarPlay map: the steering-wheel roller zooms it (AU57x cockpit) --------
# ClusterMapWheelZoom.jar replaces one small class of the stock navigation
# (the cockpit map's zoom timer), so a roller step goes to the CarPlay map
# while that covers the cockpit; libcarplay_cluster.so turns it into CarPlay's
# changeMapZoomLevel. A replaced class that does not fit the HMI stops the
# navigation, so it is added only where profiles.conf says "wheelzoom" AND
# lsd.jxe is the exact build it was checked against (tests/wheelzoom_check.sh).
# The Chinese K1006_2 has another navigation (de/audi/tghu/navasia), so
# "navasiazoom" there adds ClusterMapNavAsiaZoom.jar instead: a copy of the
# stock NavAsiaModelListener (tests/navasiazoom_check.sh) that logs each
# roller step's id and sends only the roller's (model 82137 in that lsd.jxe,
# from a car's log) to CarPlay. Trains with the VW navigation (Skoda P4526)
# have "vwwheelzoom": ClusterMapVWWheelZoom.jar replaces the cockpit-map
# state that gets the roller (MapViewerKombiStateVisible) with this
# project's own, which sends single steps to CarPlay
# (tests/vwwheelzoom_check.sh).
#   CLUSTERMAP_CARPLAY_WHEEL_ZOOM=auto (default) | 1 | reverse | 0
#   CLUSTERMAP_CARPLAY_WHEEL_ZOOM_ID=<number> (navasiazoom only; default 82137)
# WHEELZOOM_TRY_SIZES: lsd.jxe builds the wheelzoom jar passed
# tests/wheelzoom_check.sh against but no car has run yet. There it goes on
# only when the owner asks (1 or reverse), never with auto: K3341's
# (44051746, GavinPlusPlus #156, 2026-11-25); US A6/A7 C7.5 P3237's
# (44046185, BizzyDave #230, 2026-12-14: also the wheel keys, media and TEL
# classes' 30 classes and 43 members looked up by name, as on K3663).
WHEELZOOM_TRY_SIZES="44051746 44046185"
# The same for ClusterMapVWWheelZoom.jar (VW navigation, PR #333): lsd.jxe
# builds whose MapViewerKombiStateVisible is the same code as P4526's and that
# pass tests/vwwheelzoom_check.sh, but no car has run yet: VW Golf P4521
# (55840541), SEAT K4522 (55631081), Chinese VW48x P1102 (55915411).
VW_WHEELZOOM_TRY_SIZES="55840541 55631081 55915411"
WHEELZOOM_REVERSE=$PRELOAD_WRITE_DIR/wheel_zoom_reverse
WHEELZOOM_ID_FILE=$PRELOAD_WRITE_DIR/wheel_zoom_id
# CLUSTERMAP_WHEEL_KEYS (0 | log | remap, with _NEXT / _PREV model ids): the
# wheel-zoom jar also carries WheelKeys, which reads these lines from the
# unit's copy of gal_dualscreen.conf whenever it changes, so the green menu's
# ClusterMapWheelKeys switches count at once. Read here only to report them.
WK=`sed -n 's/^CLUSTERMAP_WHEEL_KEYS=\([a-z0-9]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
case "$WK" in
    remap|log) ;;
    ''|0|off) WK= ;;   # off by default until a second car confirms it
    *) echo "Wheel keys: CLUSTERMAP_WHEEL_KEYS=$WK not understood (0, log or remap); off"
       WK= ;;
esac
WK_NEXT=`sed -n 's/^CLUSTERMAP_WHEEL_KEYS_NEXT=\([0-9]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
WK_PREV=`sed -n 's/^CLUSTERMAP_WHEEL_KEYS_PREV=\([0-9]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
WK_NEXT=${WK_NEXT:-140001}
WK_PREV=${WK_PREV:-40961}
WZ=`sed -n 's/^CLUSTERMAP_CARPLAY_WHEEL_ZOOM=\([a-z0-9]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
WZ_ASKED=0
case "$WZ" in
    ''|auto) WZ=auto ;;
    1|on) WZ=auto WZ_ASKED=1 ;;
    reverse) WZ_ASKED=1 ;;
    0) ;;
    *) echo "CarPlay map: CLUSTERMAP_CARPLAY_WHEEL_ZOOM=$WZ not understood (auto, 1, reverse or 0); using auto"
       WZ=auto ;;
esac
WZ_ID=`sed -n 's/^CLUSTERMAP_CARPLAY_WHEEL_ZOOM_ID=\([0-9]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
WZ_LSD=`file_size /ifs/lsd.jxe`
WZ_NAME=
WZ_TRY_NOTE=
if train_has "$PROFILES" "$TRAIN" wheelzoom; then
    WZ_NAME=wheelzoom WHEELZOOM_JAR=ClusterMapWheelZoom.jar WHEELZOOM_LSD_SIZE=44688282
    WZ_ID=   # the roller id is for navasiazoom only
elif train_has "$PROFILES" "$TRAIN" navasiazoom; then
    WZ_NAME=navasiazoom WHEELZOOM_JAR=ClusterMapNavAsiaZoom.jar WHEELZOOM_LSD_SIZE=43229093
    WZ_ID=${WZ_ID:-82137}
elif train_has "$PROFILES" "$TRAIN" vwwheelzoom; then
    WZ_NAME=vwwheelzoom WHEELZOOM_JAR=ClusterMapVWWheelZoom.jar WHEELZOOM_LSD_SIZE=55840933
    WZ_ID=   # the roller id is for navasiazoom only
else
    for WZ_TRY in $WHEELZOOM_TRY_SIZES; do
        if [ "$WZ_LSD" = "$WZ_TRY" ]; then
            if [ "$WZ_ASKED" = 1 ]; then
                WZ_NAME=wheelzoom WHEELZOOM_JAR=ClusterMapWheelZoom.jar WHEELZOOM_LSD_SIZE=$WZ_TRY
                WZ_ID=
            else
                WZ_TRY_NOTE="checked against this unit's interface but not yet car-tested; CLUSTERMAP_CARPLAY_WHEEL_ZOOM=1 (or reverse) in gal_dualscreen.conf to try it"
            fi
        fi
    done
    for WZ_TRY in $VW_WHEELZOOM_TRY_SIZES; do
        if [ "$WZ_LSD" = "$WZ_TRY" ]; then
            if [ "$WZ_ASKED" = 1 ]; then
                WZ_NAME=vwwheelzoom WHEELZOOM_JAR=ClusterMapVWWheelZoom.jar WHEELZOOM_LSD_SIZE=$WZ_TRY
                WZ_ID=
            else
                WZ_TRY_NOTE="checked against this unit's interface but not yet car-tested; CLUSTERMAP_CARPLAY_WHEEL_ZOOM=1 (or reverse) in gal_dualscreen.conf to try it"
            fi
        fi
    done
fi
WZ_WHY=
if [ "$WZ" = 0 ]; then
    WZ_WHY="turned off (CLUSTERMAP_CARPLAY_WHEEL_ZOOM=0)"
elif [ "$CARPLAY_OK" -ne 1 ]; then
    WZ_WHY="the CarPlay map is not installed"
elif [ -z "$WZ_NAME" ] && [ -n "$WZ_TRY_NOTE" ]; then
    WZ_WHY=$WZ_TRY_NOTE
elif [ -z "$WZ_NAME" ]; then
    WZ_WHY="not made for $TRAIN"
elif [ "$WZ_LSD" != "$WHEELZOOM_LSD_SIZE" ]; then
    WZ_WHY="this unit's interface (lsd.jxe, ${WZ_LSD:-unreadable} bytes) is not the $WHEELZOOM_LSD_SIZE-byte build it was made for"
elif [ ! -r "$CARD_ROOT/carplay/$WHEELZOOM_JAR" ] || [ ! -r "$LSD_SH" ] || [ ! -r "$CARD_ROOT/lsd_jar.sh" ]; then
    WZ_WHY="its files are not in this package"
fi
# Taken out again only where this installer put it: any zoom jar but the one
# that fits now.
for WZ_EXTRA in wheelzoom:ClusterMapWheelZoom.jar navasiazoom:ClusterMapNavAsiaZoom.jar vwwheelzoom:ClusterMapVWWheelZoom.jar; do
    WZ_OLD=${WZ_EXTRA%%:*}
    WZ_OLD_JAR=${WZ_EXTRA#*:}
    WZ_OLD_MARKER=/mnt/app/eso/hmi/lsd/.aacluster_${WZ_OLD}_added
    [ -z "$WZ_WHY" ] && [ "$WZ_OLD" = "$WZ_NAME" ] && continue
    if [ -f "$WZ_OLD_MARKER" ] && sh "$CARD_ROOT/lsd_jar.sh" loaded $WZ_OLD_JAR; then
        if sh "$CARD_ROOT/lsd_jar.sh" remove $WZ_OLD_JAR; then
            if mount -uw /mnt/app 2>/dev/null; then rm -f "$WZ_OLD_MARKER" "$WHEELZOOM_REVERSE" "$WHEELZOOM_ID_FILE"; mount -ur /mnt/app 2>/dev/null || true; fi
        else
            echo "WARNING: could not remove $WZ_OLD_JAR; lsd.sh is unchanged." >&2
        fi
    fi
done
if [ -z "$WZ_WHY" ]; then
    if sh "$CARD_ROOT/lsd_jar.sh" add $WHEELZOOM_JAR "$CARD_ROOT/carplay/$WHEELZOOM_JAR"; then
        if mount -uw /mnt/app 2>/dev/null; then
            : > "/mnt/app/eso/hmi/lsd/.aacluster_${WZ_NAME}_added"
            if [ "$WZ" = reverse ]; then : > "$WHEELZOOM_REVERSE"; else rm -f "$WHEELZOOM_REVERSE"; fi
            if [ "$WZ_NAME" = navasiazoom ] && [ -n "$WZ_ID" ]; then
                echo "$WZ_ID" > "$WHEELZOOM_ID_FILE"
            else
                rm -f "$WHEELZOOM_ID_FILE"
            fi
            mount -ur /mnt/app 2>/dev/null || true
        fi
        echo "CarPlay map: steering-wheel zoom on${WZ:+ ($WZ)}${WZ_ID:+, roller id $WZ_ID}: the roller zooms the CarPlay map while it is on the cockpit."
        if [ "$WZ_NAME" = wheelzoom ] && [ "$WK" = remap ]; then
            echo "Wheel keys: remap: next track button ${WK_NEXT}, previous track button $WK_PREV (0 = stock; log: /tmp/clustermap-wheelkeys.log). A double tap gives a key its own job back. Green menu > ClusterMap > ClusterMapWheelKeys switches them."
        elif [ "$WZ_NAME" = wheelzoom ] && [ "$WK" = log ]; then
            echo "Wheel keys: log only: presses go to /tmp/clustermap-wheelkeys.log and on to the car unchanged."
        elif [ "$WZ_NAME" = wheelzoom ]; then
            echo "Wheel keys: off (green menu > ClusterMap > ClusterMapWheelKeys > 2, or CLUSTERMAP_WHEEL_KEYS=remap, turns them on)."
        elif [ -n "$WK" ]; then
            echo "Wheel keys: not installed, they need the steering-wheel zoom jar (wheelzoom), not $WZ_NAME."
        fi
        if [ "$WZ_NAME" = wheelzoom ]; then
            # Read by the jar itself (MediaText, TelKey, CarKey); these lines only say
            # where they are switched on.
            echo "Cockpit media tab: as set in gal_dualscreen.conf (auto: on for K3663); green menu > ClusterMap > ClusterMapMediaText switches on the track title in the tab, rows without Track:/Artist:/Album: and the hidden Apple CarPlay line, together (2) or one by one."
            echo "TEL key: as set in gal_dualscreen.conf (auto: on for K3663); green menu > ClusterMap > ClusterMapTelKey (6: all on) makes TEL open the phone's screen while CarPlay or Android Auto is connected, and light up."
            echo "CAR key: off by default; green menu > ClusterMap > ClusterMapCarKey (2: on) makes holding CAR raise or lower a car with air suspension (lift mode)."
        fi
    else
        echo "WARNING: could not add $WHEELZOOM_JAR; lsd.sh is unchanged. The roller zooms the stock map only." >&2
    fi
else
    case "$TRAIN" in
        *_AU57x_*|*_SKG13_P4526|*_VWG13_P4521*|*_SEG11_K4522*|*_VW48x_P1102*) echo "CarPlay map: steering-wheel zoom not installed, $WZ_WHY." ;;
    esac
fi

# ---- CarPlay map: put the cockpit in its map view (AU57x cockpit) -----------
# ClusterMapGfxKeep.jar replaces one tiny event class of the stock navigation
# (UpdateGfxState) and starts a small watcher with it. The player only
# replaces the cockpit's MAP view picture (context 73), but the nav tab can be
# on COMPASS (no video) or on the route map (KDK, context 75): its own menu
# decides, and few owners have ever set it to MAP (and on a unit not coded for
# a MOST cluster the stock MAP choice is refused). On an RS7 C7.5 (K3663) the
# CarPlay map therefore never showed: the compass, or a blank tab during an
# Audi route. While the CarPlay map is up the watcher puts the tab in MAP view
# the stock way (GfxStreamController.switchViewMode); 4 s after it ends it
# puts the tab back to the view it was in. Every step goes to
# /tmp/clustermap-gfxstate.log. Added when the owner asks for it
# (CLUSTERMAP_CARPLAY_GFX_KEEP=1; car-tested on one RS7 so far, so off by
# default) where profiles.conf says "gfxkeep" AND lsd.jxe is the build it was
# checked against.
# The same jar puts Android Auto's turns on the factory HUD and cockpit
# (GAL_NAV_RGD_STATE=1: the hook writes /tmp/clustermap-rgd.state and the jar
# reads it; car-tested on one A6, so off by default, #215). So it is also
# added for that, without the CarPlay map; each part reads its own setting
# from gal_dualscreen.conf and stays off without it.
GK=`sed -n 's/^CLUSTERMAP_CARPLAY_GFX_KEEP=\([a-z0-9]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
GK_RGD=`sed -n 's/^GAL_NAV_RGD_STATE=\([a-z0-9]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
GK_JAR=ClusterMapGfxKeep.jar
# lsd.jxe sizes it was checked against: K3663 MU1425 (car-tested) and P3634
# MU0910 (every replaced class the same code, 2026-12-24; not car-tested).
gk_size_ok()
{
    case "$1" in 44688282|44686159) return 0 ;; esac
    return 1
}
GK_MARKER=/mnt/app/eso/hmi/lsd/.aacluster_gfxkeep_added
GK_WHY=
GK_VIEW=0
if [ "$GK" = 1 ] && [ "$CARPLAY_OK" -eq 1 ]; then GK_VIEW=1; fi
if [ "$GK_VIEW" -ne 1 ] && [ "$GK_RGD" != 1 ]; then
    if [ "$GK" = 1 ]; then
        GK_WHY="the CarPlay map is not installed"
    else
        GK_WHY="off (CLUSTERMAP_CARPLAY_GFX_KEEP=1 or GAL_NAV_RGD_STATE=1 turns it on)"
    fi
elif ! train_has "$PROFILES" "$TRAIN" gfxkeep; then
    GK_WHY="not made for $TRAIN"
elif ! gk_size_ok "`file_size /ifs/lsd.jxe`"; then
    GK_WHY="this unit's interface (lsd.jxe, `file_size /ifs/lsd.jxe` bytes) is not a build it was checked against"
elif [ ! -r "$CARD_ROOT/carplay/$GK_JAR" ] || [ ! -r "$LSD_SH" ] || [ ! -r "$CARD_ROOT/lsd_jar.sh" ]; then
    GK_WHY="its files are not in this package"
fi
if [ -z "$GK_WHY" ]; then
    if sh "$CARD_ROOT/lsd_jar.sh" add $GK_JAR "$CARD_ROOT/carplay/$GK_JAR"; then
        if mount -uw /mnt/app 2>/dev/null; then
            : > "$GK_MARKER"
            mount -ur /mnt/app 2>/dev/null || true
        fi
        if [ "$GK_VIEW" -eq 1 ]; then
            echo "CarPlay map: cockpit map view on: while the CarPlay map is up the cockpit's nav tab is put in map view (compass or route view before)."
        fi
        if [ "$GK_RGD" = 1 ]; then
            echo "Android Auto: turn arrows on the HUD and cockpit on (GAL_NAV_RGD_STATE=1)."
        fi
    else
        echo "WARNING: could not add $GK_JAR; lsd.sh is unchanged." >&2
    fi
elif [ -f "$GK_MARKER" ] && sh "$CARD_ROOT/lsd_jar.sh" loaded $GK_JAR; then
    if sh "$CARD_ROOT/lsd_jar.sh" remove $GK_JAR; then
        if mount -uw /mnt/app 2>/dev/null; then rm -f "$GK_MARKER"; mount -ur /mnt/app 2>/dev/null || true; fi
        echo "CarPlay map: cockpit graphics guard removed, $GK_WHY."
    else
        echo "WARNING: could not remove $GK_JAR; lsd.sh is unchanged." >&2
    fi
else
    case "$TRAIN" in
        *_AU57x_*) echo "CarPlay map: cockpit graphics guard not installed, $GK_WHY." ;;
    esac
fi

# ---- Java interface: Android Auto cover art on the A3 8V cockpit (#195) ----
# AAcoverart_hook.jar (kashavsehra, java/androidadio) contains the optional
# cover-art bridge and providers. A3JavaBootstrap.jar is the single listener
# replacement shared with the separate view-sync module. AU37x lsd.sh loads
# lsd.jxe's own class first, so only that bootstrap is prepended.
# Added when the owner asks for it (CLUSTERMAP_AU37X_COVER=1; car-tested on
# one A3 so far, so off by default), where profiles.conf says "aacover" AND
# lsd.jxe is the build it was checked against. touch /tmp/aa_debug for a log
# in /tmp/aacoverart.log.
AC=`sed -n 's/^CLUSTERMAP_AU37X_COVER=\([a-z0-9]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
AC_JAR=AAcoverart_hook.jar
AC_MARKER=/mnt/app/eso/hmi/lsd/.aacluster_aacover_added
AC_WHY=
AC_ACTIVE=0
if [ "$AC" != 1 ]; then
    AC_WHY="off (CLUSTERMAP_AU37X_COVER=1 turns it on)"
elif ! train_has "$PROFILES" "$TRAIN" aacover; then
    AC_WHY="not made for $TRAIN"
elif [ "`file_size /ifs/lsd.jxe`" != 60645336 ]; then
    AC_WHY="this unit's interface (lsd.jxe, `file_size /ifs/lsd.jxe` bytes) is not the 60645336-byte build it was made for"
elif [ ! -r "$CARD_ROOT/carplay/$AC_JAR" ] || [ ! -r "$LSD_SH" ] || [ ! -r "$CARD_ROOT/lsd_jar.sh" ]; then
    AC_WHY="its files are not in this package"
fi
if [ -z "$AC_WHY" ]; then
    if sh "$CARD_ROOT/lsd_jar.sh" add $AC_JAR "$CARD_ROOT/carplay/$AC_JAR"; then
        AC_ACTIVE=1
        if mount -uw /mnt/app 2>/dev/null; then
            : > "$AC_MARKER"
            mount -ur /mnt/app 2>/dev/null || true
        fi
        echo "Android Auto cover art: on; the cockpit's media tab shows the track's cover, title and time (after a reboot)."
    else
        echo "WARNING: could not add $AC_JAR; lsd.sh is unchanged." >&2
    fi
elif [ -f "$AC_MARKER" ] && sh "$CARD_ROOT/lsd_jar.sh" loaded $AC_JAR; then
    if sh "$CARD_ROOT/lsd_jar.sh" remove $AC_JAR; then
        if mount -uw /mnt/app 2>/dev/null; then rm -f "$AC_MARKER"; mount -ur /mnt/app 2>/dev/null || true; fi
        echo "Android Auto cover art: removed, $AC_WHY."
    else
        echo "WARNING: could not remove $AC_JAR; lsd.sh is unchanged." >&2
    fi
else
    case "$TRAIN" in
        *_AU37x_*) echo "Android Auto cover art: not installed, $AC_WHY." ;;
    esac
fi

# ---- Java interface: Virtual Cockpit VIEW button sync on A3 8V (AU37x) -----
# VCViewSwitch.jar (kashavsehra, java/vcviewswitch) detects Virtual Cockpit view
# changes (Classic, Large, Sport) via BAP FctID 54 / ClusterService and writes
# the active view to /tmp/gal_view so the hook switches per-view insets
# automatically. Completely independent of CLUSTERMAP_AU37X_COVER.
VS=`sed -n 's/^CLUSTERMAP_VC_VIEW_SYNC=\([a-z0-9]*\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
VS_JAR=VCViewSwitch.jar
# lsd.jxe sizes it was checked against: P5089 (Kash's A3, car-tested) and P5098
# (Audi TT 8S, #99): every class and method it reaches is the same code on both
# (research/tools/jar_index.py, 2026-12-22); not car-tested on the TT yet.
vs_size_ok()
{
    if viewsync_checked "$PROFILES" "$TRAIN" "$1"; then return 0; fi
    train_has "$PROFILES" "$TRAIN" vcviewsync || return 1
    case "$1" in 60645336|60653771) return 0 ;; esac
    return 1
}
VS_MARKER=/mnt/app/eso/hmi/lsd/.aacluster_vcviewsync_added
VS_WHY=
VS_ACTIVE=0
# The fit to dials needs to know the view: on with it, unless set to 0.
if [ -z "$VS" ] && [ -n "$FIT_LARGE$FIT_SPORT" ]; then VS=1; fi
if [ "$VS" != 1 ]; then
    VS_WHY="off (CLUSTERMAP_VC_VIEW_SYNC=1 turns it on)"
elif ! train_has "$PROFILES" "$TRAIN" vcviewsync &&
     ! grep "^viewsync `echo "$TRAIN" | sed 's/_[0-9]*$//'` " "$PROFILES" >/dev/null 2>&1; then
    VS_WHY="not made for $TRAIN"
elif ! vs_size_ok "`file_size /ifs/lsd.jxe`"; then
    VS_WHY="this unit's interface (lsd.jxe, `file_size /ifs/lsd.jxe` bytes) is not a build it was checked against"
elif [ ! -r "$CARD_ROOT/carplay/$VS_JAR" ] || [ ! -r "$LSD_SH" ] || [ ! -r "$CARD_ROOT/lsd_jar.sh" ]; then
    VS_WHY="its files are not in this package"
fi
if [ -z "$VS_WHY" ]; then
    if sh "$CARD_ROOT/lsd_jar.sh" add $VS_JAR "$CARD_ROOT/carplay/$VS_JAR"; then
        VS_ACTIVE=1
        if mount -uw /mnt/app 2>/dev/null; then
            : > "$VS_MARKER"
            mount -ur /mnt/app 2>/dev/null || true
        fi
        echo "Virtual Cockpit view sync: on; steering-wheel VIEW button switches per-view insets automatically (after a reboot)."
        if [ -z "$FIT_LARGE$FIT_SPORT" ] &&
           ! grep -q '^GAL_SECONDARY_LARGE_INSETS=' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null &&
           ! grep -q '^GAL_SECONDARY_SPORT_INSETS=' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null; then
            echo "NOTE: CLUSTERMAP_VC_VIEW_SYNC=1 is on, but GAL_SECONDARY_LARGE_INSETS and"
            echo "      GAL_SECONDARY_SPORT_INSETS are still commented out in gal_dualscreen.conf."
            echo "      Uncomment them so the hook applies per-view insets when the view changes."
        fi
    else

        echo "WARNING: could not add $VS_JAR; lsd.sh is unchanged." >&2
    fi
elif [ -f "$VS_MARKER" ] && sh "$CARD_ROOT/lsd_jar.sh" loaded $VS_JAR; then
    if sh "$CARD_ROOT/lsd_jar.sh" remove $VS_JAR; then
        if mount -uw /mnt/app 2>/dev/null; then rm -f "$VS_MARKER"; mount -ur /mnt/app 2>/dev/null || true; fi
        echo "Virtual Cockpit view sync: removed, $VS_WHY."
    else
        echo "WARNING: could not remove $VS_JAR; lsd.sh is unchanged." >&2
    fi
else
    case "$TRAIN" in
        *_AU37x_*) echo "Virtual Cockpit view sync: not installed, $VS_WHY." ;;
    esac
fi

# Both optional modules use the same listener replacement, but their feature
# jars and settings remain independent. Keep the bootstrap while either
# module is active (or while a failed removal left its marker behind).
A3_JAR=A3JavaBootstrap.jar
A3_MARKER=/mnt/app/eso/hmi/lsd/.aacluster_a3java_added
A3_ACTIVE=0
if [ "$AC_ACTIVE" -eq 1 ] || [ "$VS_ACTIVE" -eq 1 ] ||
   [ -f "$AC_MARKER" ] || [ -f "$VS_MARKER" ]; then
    A3_ACTIVE=1
fi
if [ "$A3_ACTIVE" -eq 1 ]; then
    if sh "$CARD_ROOT/lsd_jar.sh" add $A3_JAR "$CARD_ROOT/carplay/$A3_JAR"; then
        if mount -uw /mnt/app 2>/dev/null; then
            : > "$A3_MARKER"
            mount -ur /mnt/app 2>/dev/null || true
        fi
    else
        echo "WARNING: could not add $A3_JAR; optional A3 Java features may not start." >&2
    fi
elif [ -f "$A3_MARKER" ] && sh "$CARD_ROOT/lsd_jar.sh" loaded $A3_JAR; then
    if sh "$CARD_ROOT/lsd_jar.sh" remove $A3_JAR; then
        if mount -uw /mnt/app 2>/dev/null; then
            rm -f "$A3_MARKER"
            mount -ur /mnt/app 2>/dev/null || true
        fi
    else
        echo "WARNING: could not remove $A3_JAR; lsd.sh is unchanged." >&2
    fi
fi



# ---- CarPlay: cover art on the cockpit's media page -------------------------
# CLUSTERMAP_CARPLAY_COVER=1: carplay_cover (carplay/cover) fetches each
# track's cover from the unit's iPod driver, which gets it from the iPhone;
# the car's CarPlay never asks for it (#19, #162). carplay_cluster.sh starts it
# when the file is there, and the track-info jar hands the picture to the
# cockpit. Only with a loaded jar that can (class CarPlayCover): without one
# the program would run for nothing. Off by default.
COVER_DST=$PRELOAD_WRITE_DIR/carplay_cover
COVER=`sed -n 's/^CLUSTERMAP_CARPLAY_COVER=\([01]\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
COVER_JAR=
COVER_OLD_JAR=
if [ "$COVER" = 1 ] && [ -r "$CARD_ROOT/lsd_jar.sh" ]; then
    for COVER_TRY in VCAndroidAutoMusic.jar VCAndroidAutoTurns.jar VCAndroidAuto.jar; do
        if sh "$CARD_ROOT/lsd_jar.sh" loaded $COVER_TRY; then
            # A jar's list of files is plain text.
            if grep -q CarPlayCover "/mnt/app/eso/hmi/lsd/jars/$COVER_TRY" 2>/dev/null; then
                COVER_JAR=$COVER_TRY
            else
                COVER_OLD_JAR=$COVER_TRY
            fi
        fi
    done
fi
COVER_WHY=
if [ "$COVER" != 1 ]; then
    COVER_WHY=off
elif [ "$CARPLAY_OK" -ne 1 ]; then
    COVER_WHY="the CarPlay map is not installed"
elif [ ! -r "$CARD_ROOT/carplay/carplay_cover" ]; then
    COVER_WHY="its file is not in this package"
elif [ -z "$COVER_JAR" ] && [ -n "$COVER_OLD_JAR" ]; then
    COVER_WHY="$COVER_OLD_JAR is a build without CarPlay covers"
elif [ -z "$COVER_JAR" ]; then
    COVER_WHY="it needs the track info: CLUSTERMAP_MUSIC_INFO=1 (or CLUSTERMAP_TURN_INFO=1)"
fi
if mount -uw "$APP_MOUNT" 2>/dev/null; then
    if [ -n "$COVER_WHY" ]; then
        rm -f "$COVER_DST"
    elif cp "$CARD_ROOT/carplay/carplay_cover" "$COVER_DST.new" 2>/dev/null && \
         [ "`wc -c < $CARD_ROOT/carplay/carplay_cover`" = "`wc -c < $COVER_DST.new`" ] && \
         chmod 755 "$COVER_DST.new" && mv "$COVER_DST.new" "$COVER_DST"; then
        echo "CarPlay cover art: on, shown by $COVER_JAR."
    else
        rm -f "$COVER_DST.new"
        COVER_WHY="copying its file failed"
    fi
    mount -ur "$APP_MOUNT" 2>/dev/null || true
fi
if [ -n "$COVER_WHY" ] && [ "$COVER_WHY" != off ]; then
    echo "CarPlay cover art: not installed, $COVER_WHY."
fi

# ---- CarPlay map: keep it when the iPhone starts a route --------------------
# CLUSTERMAP_CARPLAY_HIDE_NAV=1: the CarPlay hook does not pass on to the car
# that the iPhone has started a route (libcarplay_cluster.so reads the marker
# file each time). For cars whose cockpit leaves the map during a CarPlay
# route although the stream keeps running (US P3662, #10). Off by default,
# except on a train with the "hidenav" word in profiles.conf (VW VWG11, where
# NavActiveIgnore stops CarPlay connecting: car-tested on a K3342, #111);
# CLUSTERMAP_CARPLAY_HIDE_NAV=0 turns it off there too.
HIDE_NAV_MARKER=$PRELOAD_WRITE_DIR/carplay_hide_nav
HIDE_NAV=`sed -n 's/^CLUSTERMAP_CARPLAY_HIDE_NAV=\([01]\)[ 	]*$/\1/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | tail -1`
HIDE_NAV_WHY="CLUSTERMAP_CARPLAY_HIDE_NAV=1"
if [ -z "$HIDE_NAV" ] && train_has "$PROFILES" "$TRAIN" hidenav; then
    HIDE_NAV=1
    HIDE_NAV_WHY="the default on $TRAIN; CLUSTERMAP_CARPLAY_HIDE_NAV=0 turns it off"
fi
if [ -z "$HIDE_NAV" ] && [ "${AU57X_UNLISTED:-0}" -eq 1 ]; then
    HIDE_NAV=1
    HIDE_NAV_WHY="the default on A6/A7 C7.5 firmware without its own line (#168); CLUSTERMAP_CARPLAY_HIDE_NAV=0 turns it off"
fi
if mount -uw "$APP_MOUNT" 2>/dev/null; then
    if [ "$HIDE_NAV" = 1 ] && [ "$CARPLAY_OK" -eq 1 ]; then
        : > "$HIDE_NAV_MARKER"
        echo "CarPlay map: the iPhone's route is hidden from the car, so the cockpit keeps the map ($HIDE_NAV_WHY)."
    else
        rm -f "$HIDE_NAV_MARKER"
    fi
    mount -ur "$APP_MOUNT" 2>/dev/null || true
fi

# ---- What the settings page shows --------------------------------------------
# Its rows read the settings copy, so what this install worked out goes in as
# plain lines: the offsets one by one, CarPlay's size and frame, and the
# choices that were left to the car or the iPhone. Not in the owner's saved
# lines: the next install works them out again.
PAGE_LINES=
page_line() { PAGE_LINES="$PAGE_LINES $1=$2"; }
set -- `sed -n 's/^GAL_SECONDARY_INSETS=\([0-9]*\),\([0-9]*\),\([0-9]*\),\([0-9]*\)[ 	]*$/\1 \2 \3 \4/p' \
    "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null | sed -n 1p`
if [ $# -eq 4 ]; then
    # With the fit to dials the rows start from its numbers, in what this
    # frame's insets count in: 720p and 1080p in cockpit pixels, else the band.
    if [ -n "$FIT_CLASSIC" ]; then
        set -- `echo "$FIT_CLASSIC" | sed 's/,/ /g'`
        if [ "$HD720" != 1 ] && [ "$HD1080" != 1 ]; then
            FIT_VH=`expr 480 - $BAND_MARGIN_H || :`; FIT_VW=`expr 800 - $BAND_MARGIN_W || :`
            set -- `expr $BAND_MARGIN_H / 2 + $1 \* $FIT_VH / $MAP_H || :` `expr $BAND_MARGIN_H / 2 + $2 \* $FIT_VH / $MAP_H || :` \
                   `expr $BAND_MARGIN_W / 2 + $3 \* $FIT_VW / $MAP_W || :` `expr $BAND_MARGIN_W / 2 + $4 \* $FIT_VW / $MAP_W || :`
        fi
    fi
    page_line CLUSTERMAP_AA_TOP $1; page_line CLUSTERMAP_AA_BOTTOM $2
    page_line CLUSTERMAP_AA_LEFT $3; page_line CLUSTERMAP_AA_RIGHT $4
fi
# "fit": this car and cockpit window have numbers for the fit to dials.
if [ -n "$FIT_HERE" ]; then HAS="$HAS fit"; page_line CLUSTERMAP_FIT_DIALS ${FIT:-0}; fi
page_line CLUSTERMAP_CARPLAY $CARPLAY_OK
if [ "$CARPLAY_OK" -eq 1 ]; then
    page_line CLUSTERMAP_CARPLAY_VIEW ${CP_VIEW:-iphone}
    page_line CLUSTERMAP_CARPLAY_CARD_POSITION ${CP_CARD:-iphone}
    for k in SPEEDLIMIT COMPASS ETA; do
        v=`cp_setting $k`
        case "$v" in yes|no) ;; *) v=iphone ;; esac
        page_line CLUSTERMAP_CARPLAY_$k $v
    done
    page_line CLUSTERMAP_CARPLAY_HIDE_NAV ${HIDE_NAV:-0}
    page_line CLUSTERMAP_CARPLAY_SCALE $CP_SCALE
    page_line CLUSTERMAP_CARPLAY_FRAME ${CP_W}x${CP_H}:$CP_FRAME
    page_line CLUSTERMAP_CARPLAY_TOP $SAFE_Y; page_line CLUSTERMAP_CARPLAY_BOTTOM $SAFE_B
    page_line CLUSTERMAP_CARPLAY_LEFT $SAFE_X; page_line CLUSTERMAP_CARPLAY_RIGHT $SAFE_R
fi
# "routefix": the owner can add NavActiveIgnore and take it out again here. Not
# where it goes on by itself, never goes on, or was on the unit before.
if [ -r "$CARD_ROOT/lsd_jar.sh" ] && [ "$NAVIGNORE_NEVER" -eq 0 ] && [ "$AU57X_UNLISTED" -eq 0 ] &&
   ! train_has "$PROFILES" "$TRAIN" navignore &&
   ! sh "$CARD_ROOT/lsd_jar.sh" loaded CarPlayNavigationPatch.jar; then
    if ! sh "$CARD_ROOT/lsd_jar.sh" loaded NavActiveIgnore.jar; then
        page_line CLUSTERMAP_ADD_NAVIGNORE 0; HAS="$HAS routefix"
    elif [ -f "$NAVIGNORE_MARKER" ]; then
        page_line CLUSTERMAP_ADD_NAVIGNORE 1; HAS="$HAS routefix"
    fi
fi
HAS=${HAS# }
PAGE_OK=0
if mount -uw "$APP_MOUNT" 2>/dev/null; then
    if awk -v lines="$PAGE_LINES" -v has="$HAS" '
        BEGIN { n = split(lines, l, " "); k["CLUSTERMAP_HAS"] = 1; for (i = 1; i <= n; i++) k[substr(l[i], 1, index(l[i], "=") - 1)] = 1 }
        { t = $0; sub(/^[ \t]+/, "", t); e = index(t, "="); if (e > 1) { t = substr(t, 1, e - 1); sub(/[ \t]+$/, "", t); if (t in k) next } print }
        END { for (i = 1; i <= n; i++) print l[i]; print "CLUSTERMAP_HAS=" has }' "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" \
           > "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" 2>/dev/null &&
       [ -s "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" ] &&
       mv "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new" "$PRELOAD_WRITE_DIR/gal_dualscreen.conf"; then
        chmod 644 "$PRELOAD_WRITE_DIR/gal_dualscreen.conf" 2>/dev/null || true
        PAGE_OK=1
    else
        rm -f "$PRELOAD_WRITE_DIR/gal_dualscreen.conf.new"
    fi
    mount -ur "$APP_MOUNT" 2>/dev/null || true
fi
if [ "$PAGE_OK" -ne 1 ]; then
    echo "WARNING: the settings page may show some values as not set." >&2
fi

# ---- The unit's own copy of this package -------------------------------------
# scripts/apply_setting.sh runs the installer from here when a setting on the
# page needs it, with no card in. The uninstall removes the whole folder.
if [ "$ON_UNIT" != 1 ]; then
    UNIT_PKG_OK=0
    if mount -uw "$APP_MOUNT" 2>/dev/null; then
        rm -rf "$UNIT_PKG" 2>/dev/null
        if mkdir -p "$UNIT_PKG/lib" "$UNIT_PKG/carplay" "$UNIT_PKG/thirdparty" "$UNIT_PKG/scripts"; then
            UNIT_PKG_OK=1
            for F in `unit_pkg_files`; do
                if cp "$CARD_ROOT/$F" "$UNIT_PKG/$F" 2>/dev/null &&
                   [ "`file_size "$UNIT_PKG/$F"`" = "`file_size "$CARD_ROOT/$F"`" ]; then
                    chmod 755 "$UNIT_PKG/$F" 2>/dev/null || true
                else
                    UNIT_PKG_OK=0
                fi
            done
        fi
        if [ "$UNIT_PKG_OK" -ne 1 ]; then rm -rf "$UNIT_PKG" 2>/dev/null; fi
        mount -ur "$APP_MOUNT" 2>/dev/null || true
    fi
    if [ "$UNIT_PKG_OK" -eq 1 ]; then
        echo "Settings page: the unit keeps its own copy of the installer, so every setting works without the card."
    else
        echo "WARNING: could not keep a copy of the installer on the unit; some rows of the settings page will say so." >&2
    fi
fi

# The install is complete: remember which package and which card file it
# was, for the settings comparison at the next install. Not earlier, so a
# run that failed part-way is not taken for a finished install of this card.
if mount -uw "$APP_MOUNT" 2>/dev/null; then
    if [ -n "$CARD_SAVED_NEW" ] && [ -r "$CARD_LAST.new" ]; then
        mv "$CARD_LAST.new" "$CARD_LAST" 2>/dev/null || rm -f "$CARD_LAST.new" 2>/dev/null
    fi
    if [ -n "$PKG_NOW" ]; then
        echo "$PKG_NOW" > "$PKG_SAVED" 2>/dev/null || :
    fi
    mount -ur "$APP_MOUNT" 2>/dev/null || true
fi

echo
echo "Reboot the unit to apply it. Do not start a second GAL manually."
