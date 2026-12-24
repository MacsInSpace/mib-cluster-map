#!/bin/sh
# CarPlay's picture size and safe area as the installer sets them: the
# cpframe130 default (SEAT P4709, 1010x376) and everything that keeps it off.
set -eu
ROOT=$(cd "$(dirname "$0")/.." && pwd); T=$(mktemp -d); trap 'rm -rf "$T"' EXIT; FAILS=0
{ echo '. "$ROOT/scripts/lib_unit.sh"; . "$ROOT/scripts/lib_carplay_view.sh"; PROFILES=$ROOT/config/profiles.conf; CARPLAY_OK=1'
  sed -n '/^CP_DEFAULT=0/,/^# CLUSTERMAP_CARPLAY_RECENTER=1/p' "$ROOT/scripts/enable_hook.sh"; } > "$T/block.sh"
mkdir -p "$T/app/root"; export ROOT
# check <train> <window w> <window h> <margin h> <setting or ""> <frame x y w h>
check() {
    { echo GAL_SECONDARY_INSETS=105,127,127,127; echo "#CLUSTERMAP_CARPLAY_INSETS=1,1,1,1"; echo "$5"; } > "$T/gal_dualscreen.conf"
    got=$(TRAIN=$1 MAP_W=$2 MAP_H=$3 BAND_MARGIN_H=$4 BAND_MARGIN_W=0 PRELOAD_WRITE_DIR=$T APP_MOUNT=$T/app \
        sh -euc '. "$1"; echo "${CP_W}x$CP_H" `sed "s/.*=//" "$CARPLAY_SAFEAREA"`' sh "$T/block.sh" | tail -1)
    [ "$got" = "$6" ] || { echo "FAIL: $1 $2x$3 '$5': $got, not $6"; FAILS=1; }
}
S=MHI2_ER_SEG11_P4709
check $S 1010 376 182 "" "1312x488 475 52 360 322"
check ${S}_1 1010 376 182 "" "1312x488 475 52 360 322"
OFF="1010x376 160 17 690 314"
check $S 1010 376 182 CLUSTERMAP_CARPLAY_FRAME_SCALE=100 "$OFF"
check $S 1010 376 182 CLUSTERMAP_CARPLAY_SCALE=130 "$OFF"
check $S 1010 376 182 CLUSTERMAP_CARPLAY_INSETS=105,127,127,127 "$OFF"
check $S 1010 376 182 CLUSTERMAP_CARPLAY_INSETS_PX=10,10,10,10 "1010x376 10 10 990 356"
check MHI2_ER_SEG11_P4708 1010 376 182 "" "$OFF"
check MHI2_ER_SKG13_P4523 1010 376 182 "" "$OFF"
check $S 800 480 0 "" "800x480 127 105 546 248"
[ $FAILS -eq 0 ] && echo CARPLAY_DEFAULT_SIZE_TEST_OK
exit $FAILS
