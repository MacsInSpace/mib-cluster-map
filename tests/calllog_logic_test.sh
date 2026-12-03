#!/bin/bash
# CallLog (log-only CarPlay call state) against a fake OSGi registry and
# DSICarplay (tests/calllog_fakes): it subscribes to attribute 8 only when
# CLUSTERMAP_CALL_LOG=1, and logs calls without the caller's name or number.
#
#   tests/calllog_logic_test.sh [ClusterMapWheelZoom.jar]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR=${1:-"$ROOT/build/ClusterMapWheelZoom.jar"}
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/fakes"
SRCS=()
while IFS= read -r -d '' f; do SRCS+=("$f"); done < <(find "$ROOT/tests/calllog_fakes" "$ROOT/java/wheelzoom/stubs/org/dsi" -name '*.java' -print0)
javac --release 8 -nowarn -cp "$JAR" -d "$T/fakes" "${SRCS[@]}"
fail=0
check() { if [ "$2" = "$3" ]; then echo "ok    $1"; else echo "FAIL  $1: expected [$2], got [$3]"; fail=1; fi; }
run() {
    printf '%s' "$1" > "$T/conf"; rm -f "$T/log"
    java -cp "$T/fakes:$JAR" -Dclustermap.calllog.conf="$T/conf" -Dclustermap.calllog.log="$T/log" \
        -Dclustermap.calllog.delay=100 -Dclustermap.calllog.refresh=200 -Dclustermap.calllog.audiocheck=50 calllogtest.Driver > "$T/out"
}
run 'CLUSTERMAP_CALL_LOG=1
CLUSTERMAP_AUDIO_FIX=1
'
check "on: subscribed to call state 8, playback 4, mode 9, audio type 12" "subscribed to: 8 4 9 12" "$(head -1 "$T/out")"
check "play while paused, then end call: PLAY (19), END_CALL (14)" "buttons: 19/0 19/1 14/0 14/1" "$(sed -n 2p "$T/out")"
check "play while playing: not sent, logged" "1 1" "$(grep -c 'play (test): not sent, already playing' "$T/log") $(grep -c 'play (test): sent' "$T/log")"
check "a call logged" "1" "$(grep -c 'status 3 direction 1 name given number ...890 id A1' "$T/log")"
check "no name or full number in the log" "0" "$(grep -c -e 'Jane' -e '1234567' "$T/log")"
check "an empty list logged once (repeats not logged)" "1" "$(grep -c 'no calls' "$T/log")"
check "fix on, music routed away: route 4->1 set once" "routes set: 4->1" "$(sed -n 3p "$T/out")"
check "subscribed again every round, the old one cleared" "again: yes, cleared first" "$(sed -n 4p "$T/out")"
check "audio type logged once, though interleaved with mode" "1" "$(grep -c 'main audio type 3' "$T/log")"
check "mode logged once, though interleaved with audio type" "1" "$(grep -c 'mode: resources \[\] apps \[\]' "$T/log")"
check "media back after a call: speakers checked, route on input 1" "1" "$(grep -c 'audio check: active 162, entertainment 162, CarPlay media 162 status 4 active true, speaker route 1$' "$T/log")"
check "the fix logged once, no second look after it" "1 1" "$(grep -c 'audio fix:' "$T/log") $(grep -c 'audio check:' "$T/log")"
check "the subscription logged once" "1" "$(grep -c 'subscribed to CarPlay' "$T/log")"
run 'CLUSTERMAP_CALL_LOG=1
'
check "fix off: checked twice, no route set" "routes set: none 2" "$(sed -n 3p "$T/out") $(grep -c 'audio check:.*speaker route 1$' "$T/log")"
run 'X=1
'
check "no line: nothing subscribed" "subscribed to: -1" "$(cat "$T/out")"

# The menu: every ClusterMapCalls entry names a calls_*.sh that exists, and
# every setting those scripts switch is one scripts/menu_switch.sh accepts.
ESD="$ROOT/greenmenu/cluster-map.esd"
GEM="$ROOT/greenmenu/GEM"
entries=$(awk '/^screen /{s=$2} s=="ClusterMapCalls" && /GEM\//{sub(/.*GEM\//,""); sub(/".*/,""); print}' "$ESD")
check "menu: ClusterMapCalls has 7 entries" "7" "$(echo "$entries" | grep -c .)"
for f in $entries; do
    [ -f "$GEM/$f" ] || { echo "FAIL  menu names $f, which does not exist"; fail=1; }
done
for f in "$GEM"/calls_*.sh; do
    sed -n 's|.*menu_switch.sh" \([A-Z_]*\) \([a-z0-9]*\) [a-z]* .*|\1 \2|p' "$f" | while read -r k v; do
        grep -q "$k=$v[|)]" "$ROOT/scripts/menu_switch.sh" ||
            { echo "FAIL  $(basename "$f") switches $k=$v, which menu_switch.sh refuses"; exit 1; }
    done || fail=1
done
check "menu: switches used" "CLUSTERMAP_AUDIO_FIX=0 CLUSTERMAP_AUDIO_FIX=1 CLUSTERMAP_CALL_LOG=0 CLUSTERMAP_CALL_LOG=1 CLUSTERMAP_MEDIA_TEXT_CALL=0 CLUSTERMAP_MEDIA_TEXT_CALL=1" \
    "$(sed -n 's|.*menu_switch.sh" \([A-Z_]*\) \([a-z0-9]*\) [a-z]* .*|\1=\2|p' "$GEM"/calls_*.sh | LC_ALL=C sort -u | tr '\n' ' ' | sed 's/ $//')"
[ "$fail" = 0 ] || { echo "--- log"; cat "$T/log" 2>/dev/null; }
[ "$fail" = 0 ] && echo CALLLOG_LOGIC_OK || { echo CALLLOG_LOGIC_FAILED; exit 1; }
