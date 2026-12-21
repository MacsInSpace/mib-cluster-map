#!/bin/bash
# Replay the SD/GEM install entry point with the real menu payload and a
# temporary HMI tree. The map installer itself is a stub.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
CARD=${1:?usage: cluster_menu_sd_test.sh <sdcard dir> <stock lsd.jxe> <stock lsd.sh>}
JXE=${2:?stock lsd.jxe is required}
STARTUP=${3:?stock lsd.sh is required}
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT

export PKG="$T/ClusterMap" LSD_JAR_TEST_APP="$T/app"
LSD_DIR=$LSD_JAR_TEST_APP/eso/hmi/lsd
LSD=$LSD_DIR/lsd.sh
NAME=ClusterMapMenuDraft.jar
SRC=$PKG/carplay/$NAME
DEST=$LSD_DIR/jars/$NAME
MARKER=$LSD_DIR/.aacluster_clustermenu_added
STARTUP_BACKUP=$LSD.before_ClusterMapMenuDraft
mkdir -p "$PKG"/{GEM,carplay,scripts} "$LSD_DIR/jars" "$LSD_JAR_TEST_APP/ifs"
mkdir "$T/bin"
cat > "$T/bin/mkdir" <<'EOF'
#!/bin/sh
for arg do
    case "$arg" in /tmp/clustermap_menu_check.*) echo "mkdir: Function not implemented" >&2; exit 1 ;; esac
done
exec /bin/mkdir "$@"
EOF
chmod +x "$T/bin/mkdir"
cp "$CARD/ClusterMap/GEM/install.sh" "$PKG/GEM/"
cp "$CARD/ClusterMap/lsd_jar.sh" "$PKG/"
cp "$CARD/ClusterMap/scripts/cluster_menu.sh" "$PKG/scripts/"
cp "$CARD/ClusterMap/carplay/$NAME" "$CARD/ClusterMap/carplay/$NAME.cksum" "$PKG/carplay/"
cc -Wall -Wextra -I"$ROOT/src" "$ROOT/tools/profile_check.c" "$ROOT/src/profile_table.c" -o "$PKG/profile_check"
cp "$STARTUP" "$LSD"
ln -s "$(realpath "$JXE")" "$LSD_JAR_TEST_APP/ifs/lsd.jxe"
cat > "$PKG/GEM/common.sh" <<'EOF'
FAMILY=MHI2
TRAIN=${TEST_TRAIN:-MHI2_ER_AU57x_K3663_1}
VOLUME=test
SUPPORT_NOTE=fixture
PROBE_OUT=
UNIT_ABSENT=
UNIT_MISSING=
unit_tools() { :; }
train_supported() { return 0; }
menu_follow_card() { :; }
EOF
cat > "$PKG/enable_hook.sh" <<'EOF'
if [ "${TEST_MENU_EDIT_FAIL:-0}" = 1 ]; then
    mkdir "$LSD_JAR_TEST_APP/eso/hmi/lsd/lsd.sh.jar_new" || exit 1
fi
echo "MAP_INSTALL_FIXTURE_RAN"
EOF

install() { PATH="$T/bin:$PATH" sh "$PKG/GEM/install.sh" > "$T/result" 2>&1; }
remove() { sh "$PKG/scripts/cluster_menu.sh" remove > "$T/remove" 2>&1; }
removed() {
    cmp "$STARTUP" "$LSD"
    for path in "$MARKER" "$DEST" "$DEST.new" "$DEST.before_update" "$STARTUP_BACKUP"; do
        [ ! -e "$path" ]
    done
}
refused() {
    install
    grep -Fq "$1" "$T/result"
    ! grep -q 'MAP_INSTALL_FIXTURE_RAN' "$T/result"
}

TEST_TRAIN=MHI2_ER_AU57x_K3341_1 refused 'only for K3663/MU1425'
mv "$LSD_JAR_TEST_APP/ifs/lsd.jxe" "$T/oem.jxe"
printf 'wrong firmware' > "$LSD_JAR_TEST_APP/ifs/lsd.jxe"
refused 'stock lsd.jxe fingerprint does not match'
mv "$T/oem.jxe" "$LSD_JAR_TEST_APP/ifs/lsd.jxe"
printf '\nBOOTCLASSPATH="$BOOTCLASSPATH -Xbootclasspath/p:/eso/au57x/hmi/versions/test/AU57xHmiExtensions-v1.jar"\n' >> "$LSD"
refused 'already replaces the cockpit menu factory'
cp "$STARTUP" "$LSD"
printf 'corrupt' >> "$SRC"
refused 'menu overlay checksum failed'
cp "$CARD/ClusterMap/carplay/$NAME" "$SRC"
cmp "$STARTUP" "$LSD"
[ ! -e "$DEST" ]
[ ! -e "$MARKER" ]

# An unmarked overlay at the same path belongs to someone else.
cp "$SRC" "$DEST"
refused 'already exists without the installer marker'
remove
cmp "$SRC" "$DEST"
rm "$DEST"

# Interrupted after claiming ownership and staging the copy, before lsd.sh changed.
: > "$MARKER"
printf 'partial' > "$DEST.new"
remove
removed

failed_after_hook() {
    TEST_MENU_EDIT_FAIL=1 install
    grep -q '^MAP_INSTALL_FIXTURE_RAN$' "$T/result"
    grep -Fq 'CLUSTERMAP_INSTALL_FAILED (cockpit menu install); the map hook was installed.' "$T/result"
    if grep -q '^CLUSTERMAP_INSTALL_OK$' "$T/result"; then
        echo 'FAIL: partial install was reported as successful'
        exit 1
    fi
    cmp "$STARTUP" "$LSD"
    cmp "$SRC" "$DEST"
    [ -f "$MARKER" ]
    rmdir "$LSD.jar_new"
}

# After the map hook succeeded, the JAR was copied but the startup edit failed.
# Uninstall must remove the owned JAR even without a startup entry.
failed_after_hook
remove
removed

# The same partial state must also be recoverable by a normal reinstall.
failed_after_hook
install
grep -q 'MAP_INSTALL_FIXTURE_RAN' "$T/result"
grep -q 'AA/CP row installed (Android Auto and CarPlay' "$T/result"
grep -q 'CLUSTERMAP_INSTALL_OK' "$T/result"
cmp "$SRC" "$DEST"
[ -f "$MARKER" ]
awk -v jar="$NAME" '
    index($0, "/eso/hmi/lsd/jars/" jar "\"") { count++; overlay = NR }
    $0 == "BOOTCLASSPATH=\"$BOOTCLASSPATH:$LSD_DIR/lsd.jxe\"" { stock = NR }
    END { exit !(count == 1 && overlay < stock) }
' "$LSD"
cp "$LSD" "$T/installed.sh"

# Same-size installed file corruption must not pass the helper's legacy size check.
printf 'X' | dd of="$DEST" bs=1 count=1 conv=notrunc status=none
install
grep -q 'CLUSTERMAP_INSTALL_OK' "$T/result"
cmp "$SRC" "$DEST"
cmp "$T/installed.sh" "$LSD"
[ -f "$DEST.before_update" ]

# A startup reference outside the known form must not result in deleting a
# JAR which the startup script can still load.
cp "$STARTUP" "$LSD"
printf '\nEXTRA=/eso/hmi/lsd/jars/%s\n' "$NAME" >> "$LSD"
if remove; then echo 'FAIL: removed JAR with a remaining startup reference'; exit 1; fi
grep -q 'HMI startup still references' "$T/remove"
cmp "$SRC" "$DEST"
[ -f "$MARKER" ]
cp "$T/installed.sh" "$LSD"

mv "$SRC" "$SRC.cksum" "$T/"
install
grep -q 'CLUSTERMAP_INSTALL_OK' "$T/result"
removed
remove
removed
echo "PASS: QNX-style RAM preflight, boot order, ownership and recovery after partial install"
