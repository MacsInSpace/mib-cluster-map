#!/bin/bash
# TelKey (console TEL key -> smartphone screen) against a fake HMI
# (tests/telkey_fakes): a key queue at the end of the event filter chain and
# a model 1126 whose change puts the screen on 240000. Two runs:
#   smartphone: TEL on a nav screen with CarPlay is held back (press and
#     release) and 1126 is flipped; TEL on the smartphone screen, TEL with no
#     phone, other keys and odd jobs go to stock; a flip the phone does not
#     answer is logged after 2 s; switched to log, TEL goes to stock.
#     The TEL LED is lit once the smartphone screen is up after a redirect,
#     not after a flip the phone does not answer, and not for another route.
#   smartphone with CLUSTERMAP_TEL_KEY_LED=any: lit for another route too;
#     with CLUSTERMAP_TEL_KEY_LED=0: never.
#   no line or 0: nothing installed (off by default); smartphone: light any.
#   live: the green menu's switches on a running unit, no restart: ON
#     installs the filter, light OFF / ON follow, OFF puts TEL back to stock.
# Then the menu itself: every ClusterMapTelKey entry names a telkey_*.sh
# that exists, and every setting those scripts switch is one
# scripts/menu_switch.sh accepts.
#
#   tests/telkey_logic_test.sh [ClusterMapWheelZoom.jar]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR=${1:-"$ROOT/build/ClusterMapWheelZoom.jar"}
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/fakes"
SRCS=()
while IFS= read -r -d '' f; do SRCS+=("$f"); done < <(find "$ROOT/tests/telkey_fakes" "$ROOT/java/wheelzoom/stubs/org/dsi" -name '*.java' -print0)
javac --release 8 -nowarn -cp "$JAR" -d "$T/fakes" "${SRCS[@]}"
fail=0
check() { # what, expected, got
    if [ "$2" = "$3" ]; then echo "ok    $1"; else echo "FAIL  $1: expected [$2], got [$3]"; fail=1; fi
}
# Each run plays its scenario in real time: all start together, each in its
# own folder (conf, log, clog, out), and are checked one after another once
# all have ended. use NAME picks the folder to check.
pids=()
start() { # name, conf text, [switch|live]
    mkdir -p "$T/$1"
    printf '%s' "$2" > "$T/$1/conf"
    java -cp "$T/fakes:$JAR" -Dclustermap.telkey.conf="$T/$1/conf" -Dclustermap.telkey.log="$T/$1/log" \
        -Dclustermap.calllog.log="$T/$1/clog" -Dclustermap.telkey.delay=200 telkeytest.Driver "$T/$1/conf" ${3:-} \
        > "$T/$1/out" &
    pids+=($!)
}
use() { D="$T/$1"; }
line() { sed -n "s/^$1: //p" "$D/out"; }

start main 'X=1
CLUSTERMAP_TEL_KEY=smartphone
CLUSTERMAP_TEL_KEY_LED=1
CLUSTERMAP_TEL_KEY_PLAY=1
' switch
start ledany 'CLUSTERMAP_TEL_KEY=smartphone
CLUSTERMAP_TEL_KEY_LED=any
'
start led0 'CLUSTERMAP_TEL_KEY=smartphone
CLUSTERMAP_TEL_KEY_LED=0
'
start noline 'X=1
'
start smartphone 'CLUSTERMAP_TEL_KEY=smartphone
'
start zero 'X=1
CLUSTERMAP_TEL_KEY=0
'
# 0 at start, then the menu's switches while running.
start live '# settings
CLUSTERMAP_TEL_KEY=0
' live
for p in "${pids[@]}"; do
    wait "$p" || { echo "FAIL  a run of telkeytest.Driver ended with an error"; exit 1; }
done

use main
check "TEL with CarPlay on a nav screen: held back" "(nothing)" "$(line tel-nav)"
check "flip and light on the HMI thread only" "none|true" "$(line 'off HMI thread')|$(line posted)"
check "  and 1126 flipped, smartphone screen up" "240000, 1126 = 0" "$(line 'screen after tel-nav')"
check "TEL on the smartphone screen: stock" "press 4; release 4;" "$(line tel-smartphone)"
check "TEL with no phone: stock" "press 4; release 4;" "$(line tel-nophone)"
check "other key: stock" "press 5; release 5;" "$(line nav-key)"
check "TEL the phone does not answer: held back" "(nothing)" "$(line tel-noanswer)"
check "odd jobs passed on" "not a key; null; null;" "$(line 'odd jobs')"
check "switched to log: TEL stock" "press 4; release 4;" "$(line tel-logmode)"
check "LED: TEL lit after the redirect" "4" "$(line 'led after tel-nav')"
check "LED: not lit when the phone does not answer" "(none)" "$(line 'led after tel-noanswer')"
check "LED 1: other route left stock" "(none)" "$(line 'led other route')"
grep -q 'TEL: smartphone screen up after' "$D/log" && echo "ok    log: screen up" || { echo "FAIL  no 'screen up' line"; fail=1; }
grep -q 'TEL: no smartphone screen .* after the flip' "$D/log" && echo "ok    log: 2 s safety line" || { echo "FAIL  no 2 s safety line"; fail=1; }
check "TEL play: asked once, after the answered redirect only" "1 1" "$(grep -c 'TEL play: CarPlay' "$D/log") $(grep -c 'CarPlay key: no DSICarplay service yet' "$D/clog" 2>/dev/null)"
grep -q 'held back (smartphone)' "$D/log" && echo "ok    log: held-back keys noted" || { echo "FAIL  no held-back note"; fail=1; }
[ "$fail" = 0 ] || { echo "--- log"; cat "$D/log"; echo "--- out"; cat "$D/out"; }

use ledany
check "LED any: TEL lit after the redirect" "4" "$(line 'led after tel-nav')"
check "LED any: TEL lit for another route" "4" "$(line 'led other route')"

use led0
check "LED 0: TEL still redirected" "(nothing)" "$(line tel-nav)"
check "LED 0: never lit" "(none)(none)" "$(line 'led after tel-nav')$(line 'led other route')"

use noline
check "no line: off by default, TEL stock" "press 4; release 4;" "$(line tel-nav)"
check "no line: 1126 untouched" "40149, 1126 = 1" "$(line 'screen after tel-nav')"
[ ! -s "$D/log" ] && echo "ok    no line: nothing logged" || { echo "FAIL  no line, but logged:"; cat "$D/log"; fail=1; }

use smartphone
check "smartphone, no light line: lit for another route (any)" "4" "$(line 'led other route')"

use zero
check "0: TEL stock" "press 4; release 4;" "$(line tel-nav)"
check "0: 1126 untouched" "40149, 1126 = 1" "$(line 'screen after tel-nav')"
[ ! -s "$D/log" ] && echo "ok    0: nothing logged" || { echo "FAIL  0, but logged:"; cat "$D/log"; fail=1; }

use live
check "live: OFF at start, TEL stock" "press 4; release 4;" "$(line live-off)"
check "live: menu ON, TEL held back without a restart" "(nothing)" "$(line live-on)"
check "live: TEL lit after it (default light)" "4" "$(line 'live-on led')"
check "live: light OFF, TEL still redirected" "(nothing)" "$(line live-ledoff)"
check "live: light OFF, not lit" "(none)" "$(line 'live-ledoff led')"
check "live: light ON (any), lit for another route" "4" "$(line 'live-ledany led')"
check "live: menu OFF, TEL stock again" "press 4; release 4;" "$(line live-off-again)"
check "live: menu OFF, light stock too" "(none)" "$(line 'live-off-again led')"

# The menu: entries, scripts and the switch list.
ESD="$ROOT/greenmenu/cluster-map.esd"
GEM="$ROOT/greenmenu/GEM"
entries=$(awk '/^screen /{s=$2} s=="ClusterMapTelKey" && /GEM\//{sub(/.*GEM\//,""); sub(/".*/,""); print}' "$ESD")
check "menu: ClusterMapTelKey has 9 entries" "9" "$(echo "$entries" | grep -c .)"
for f in $entries; do
    [ -f "$GEM/$f" ] || { echo "FAIL  menu names $f, which does not exist"; fail=1; }
done
for f in "$GEM"/telkey_*.sh; do
    sed -n 's|.*menu_switch.sh" \([A-Z_]*\) \([a-z0-9]*\) now .*|\1=\2|p' "$f" | while read -r kv; do
        grep -q "[ |]$kv[|)]" "$ROOT/scripts/menu_switch.sh" ||
            { echo "FAIL  $(basename "$f") switches $kv, which menu_switch.sh refuses"; exit 1; }
    done || fail=1
done
check "menu: switches used" "CLUSTERMAP_TEL_KEY=0 CLUSTERMAP_TEL_KEY=smartphone CLUSTERMAP_TEL_KEY_LED=0 CLUSTERMAP_TEL_KEY_LED=any CLUSTERMAP_TEL_KEY_PLAY=0 CLUSTERMAP_TEL_KEY_PLAY=1" \
    "$(sed -n 's|.*menu_switch.sh" \([A-Z_]*\) \([a-z0-9]*\) now .*|\1=\2|p' "$GEM"/telkey_*.sh | LC_ALL=C sort -u | tr '\n' ' ' | sed 's/ $//')"
[ "$fail" = 0 ] || { echo "--- log"; cat "$D/log"; echo "--- out"; cat "$D/out"; }

[ "$fail" = 0 ] && echo TELKEY_LOGIC_OK || { echo TELKEY_LOGIC_FAILED; exit 1; }
