#!/bin/sh
# Install only the private K3663 menu overlay. lsd_jar.sh owns startup edits.
set -eu
PKG=`cd "\`dirname "$0"\`/.." && pwd`
NAME=ClusterMapMenuDraft.jar
SRC=$PKG/carplay/$NAME
LSD_JAR=$PKG/lsd_jar.sh
APP=${LSD_JAR_TEST_APP:-/mnt/app}
LSD_DIR=$APP/eso/hmi/lsd
LSD=$LSD_DIR/lsd.sh
DEST=$LSD_DIR/jars/$NAME
MARKER=$LSD_DIR/.aacluster_clustermenu_added
STARTUP_BACKUP=$LSD.before_ClusterMapMenuDraft
STARTUP_STAGE=$LSD.jar_new.${NAME%.jar}
JXE=/ifs/lsd.jxe
if [ -n "${LSD_JAR_TEST_APP:-}" ]; then JXE=$APP/ifs/lsd.jxe; fi

refuse()
{
    echo "Cockpit menu: $1." >&2
    exit 1
}

app_rw() { [ -n "${LSD_JAR_TEST_APP:-}" ] || mount -uw "$APP"; }
app_ro() { [ -n "${LSD_JAR_TEST_APP:-}" ] || mount -ur "$APP"; }

startup_refs()
{
    awk -v jar="/$NAME" '!/^[ \t]*#/ && index($0, jar) { refs++ }
        END { print refs + 0 }' "$LSD"
}

check_ownership()
{
    [ ! -L "$MARKER" ] || refuse "the ownership marker is a symbolic link"
    [ ! -e "$MARKER" ] || [ -f "$MARKER" ] || refuse "unrecognized ownership marker"
    for path in "$DEST" "$DEST.new" "$DEST.before_update" "$STARTUP_BACKUP" "$STARTUP_STAGE"; do
        [ ! -L "$path" ] || refuse "a menu overlay path is a symbolic link"
        [ ! -e "$path" ] || [ -f "$path" ] || refuse "a menu overlay path is not a regular file"
        if [ ! -f "$MARKER" ] && [ -f "$path" ]; then
            refuse "a menu overlay file already exists without the installer marker"
        fi
    done
    REFS=`startup_refs` || refuse "cannot read HMI startup"
    if [ "$REFS" != 0 ]; then
        [ -f "$MARKER" ] || refuse "a menu startup entry already exists without the installer marker"
        # add treats existing prepend entries as loaded. Only accept the
        # canonical AU57x line before stock, without a second reference.
        awk -v jar="/$NAME" -v stock='BOOTCLASSPATH="$BOOTCLASSPATH:$LSD_DIR/lsd.jxe"' \
            -v own="BOOTCLASSPATH=\"\$BOOTCLASSPATH:/eso/hmi/lsd/jars/$NAME\"" '
            $0 == stock { stock_line = NR }
            !/^[ \t]*#/ && index($0, jar) { refs++; if ($0 == own) own_line = NR }
            END { exit !(refs == 1 && own_line && own_line < stock_line) }' "$LSD" ||
            refuse "unrecognized menu startup entry"
    fi
}

check()
{
    case "${1:-}" in
        MHI2_ER_AU57x_K3663|MHI2_ER_AU57x_K3663_1) ;;
        *) refuse "the draft is only for K3663/MU1425 (found ${1:-unknown})" ;;
    esac
    [ -s "$SRC" ] && [ -s "$SRC.cksum" ] || refuse "the SD card's menu overlay is incomplete"
    [ -r "$LSD_JAR" ] && [ -r "$LSD" ] &&
        awk -v j='BOOTCLASSPATH="$BOOTCLASSPATH:$LSD_DIR/lsd.jxe"' \
            '$0 == j { seen++ } END { exit seen != 1 }' "$LSD" &&
        grep -q 'Xbootclasspath:\$BOOTCLASSPATH' "$LSD" &&
        ! grep -q 'find \$BASE_DIR/lsd/jars' "$LSD" ||
        refuse "unrecognized AU57x HMI startup"
    if awk '!/^[ \t]*#/ && /AU57xHmiExtensions-v1[.]jar/ { found = 1 }
            END { exit !found }' "$LSD"; then
        refuse "AU57xHmiExtensions-v1.jar already replaces the cockpit menu factory"
    fi
    check_ownership

    # The SD card may not allow execution. QNX /tmp holds files, not folders.
    CHECKER=/tmp/clustermap_menu_check.$$
    if [ -L "$CHECKER" ] || ! (umask 077; set -C; : > "$CHECKER"); then
        refuse "could not reserve a RAM file for the checksum checker"
    fi
    trap 'rm -f "$CHECKER"' 0
    trap 'exit 1' 1 2 15
    cat "$PKG/profile_check" > "$CHECKER" && chmod 700 "$CHECKER" ||
        refuse "could not stage the checksum checker"
    # POSIX cksum and size from the SHA-256 verified MU1425 Stage-2 lsd.jxe.
    JXE_SUM=`"$CHECKER" --cksum "$JXE"` || refuse "could not check stock lsd.jxe"
    [ "$JXE_SUM" = "503205576 44688282" ] || refuse "stock lsd.jxe fingerprint does not match MU1425"
    CHECKSUM=`cat "$SRC.cksum"`
    SRC_SUM=`"$CHECKER" --cksum "$SRC"` || refuse "could not check the SD card's menu overlay"
    [ "$SRC_SUM" = "$CHECKSUM" ] || refuse "the SD card's menu overlay checksum failed"
}

claim()
{
    [ ! -f "$MARKER" ] || return 0
    app_rw || refuse "could not remount the app partition"
    if (set -C; : > "$MARKER") && sync; then
        app_ro || refuse "could not remount the app partition read-only"
    else
        app_ro || :
        refuse "could not record overlay ownership"
    fi
}

remove()
{
    [ ! -L "$MARKER" ] || refuse "the ownership marker is a symbolic link"
    [ -e "$MARKER" ] || return 0
    [ -f "$MARKER" ] || refuse "unrecognized ownership marker"
    [ -r "$LSD_JAR" ] && [ -r "$LSD" ] || refuse "cannot check HMI startup"
    check_ownership
    if [ "$REFS" != 0 ]; then
        sh "$LSD_JAR" remove "$NAME" || refuse "could not remove the startup overlay"
        REFS=`startup_refs` || refuse "cannot verify HMI startup"
        [ "$REFS" = 0 ] || refuse "HMI startup still references the overlay; kept all overlay files"
    fi
    app_rw || refuse "could not remount the app partition"
    if rm -f "$DEST" "$DEST.new" "$DEST.before_update" "$STARTUP_BACKUP" "$STARTUP_STAGE" &&
        sync && rm -f "$MARKER" && sync; then
        app_ro || refuse "could not remount the app partition read-only"
    else
        app_ro || :
        refuse "could not remove the overlay files"
    fi
    echo "Cockpit menu: overlay removed."
}

case "${1:-}" in
    check)
        check "${2:-}"
        ;;
    install)
        check "${2:-}"
        claim
        LSD_JAR_CKSUM_BIN="$CHECKER" LSD_JAR_EXPECT_CKSUM="$CHECKSUM" sh "$LSD_JAR" add "$NAME" "$SRC" ||
            refuse "could not add the startup overlay"
        echo "Cockpit menu: AA/CP row installed (Android Auto and CarPlay; visible after reboot)."
        ;;
    remove)
        remove
        ;;
    *) refuse "usage: cluster_menu.sh check|install|remove [train]" ;;
esac
