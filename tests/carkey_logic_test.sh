#!/bin/bash
# CarKey (hold the console CAR key to raise / lower the car) against a fake
# HMI (tests/carkey_fakes). lift mode: CAR always reaches stock; only a hold
# of at least the set time presses button model 60122, once per press, and
# only while 60036 is 0. log mode, off and no line press nothing.
#
#   tests/carkey_logic_test.sh [ClusterMapWheelZoom.jar]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR=${1:-"$ROOT/build/ClusterMapWheelZoom.jar"}
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/fakes"
SRCS=()
while IFS= read -r -d '' f; do SRCS+=("$f"); done < <(find "$ROOT/tests/carkey_fakes" -name '*.java' -print0)
javac --release 8 -nowarn -cp "$JAR" -d "$T/fakes" "${SRCS[@]}"
fail=0
check() { # what, expected, got
    if [ "$2" = "$3" ]; then echo "ok    $1"; else echo "FAIL  $1: expected [$2], got [$3]"; fail=1; fi
}
# Each run plays its scenario in real time (about 45 s): the four start
# together, each in its own folder (conf, log, out), and are checked one
# after another once all have ended. use NAME picks the folder to check.
pids=()
start() { # name, conf text
    mkdir -p "$T/$1"
    printf '%s' "$2" > "$T/$1/conf"
    printf '%s' "$2" > "$T/$1/start"   # the driver changes conf as it goes
    java -cp "$T/fakes:$JAR" -Dclustermap.carkey.conf="$T/$1/conf" -Dclustermap.carkey.log="$T/$1/log" \
        -Dclustermap.carkey.delay=200 carkeytest.Driver "$T/$1/conf" > "$T/$1/out" &
    pids+=($!)
}
use() { D="$T/$1"; }
line() { sed -n "s/^$1: //p" "$D/out"; }
state() { line "state $1"; }

start lift 'CLUSTERMAP_CAR_KEY=lift
CLUSTERMAP_CAR_KEY_HOLD_MS=800
'
start noline 'X=1
'
start zero 'CLUSTERMAP_CAR_KEY=0
'
start yes 'CLUSTERMAP_CAR_KEY=yes
'
for p in "${pids[@]}"; do
    wait "$p" || { echo "FAIL  a run of carkeytest.Driver ended with an error"; exit 1; }
done

use lift
check "short press: reaches stock" "press 7; release 7;" "$(line short)"
check "  and nothing else" "presses 0, raised 0" "$(state short)"
check "under the hold time: nothing" "presses 0, raised 0" "$(state under)"
check "long press: held back from stock" "(nothing)" "$(line long)"
check "  and raises" "presses 1, raised 1" "$(state long)"
check "  with the raising banner" "show 0/67 Raising car | Hold CAR to lower;" "$(line 'popups long')"
check "banner removed after 3 s" "remove 0/67;" "$(line 'popups popup-down')"
panel_all() { echo $(line "panel $1") $(line "panel $2") | sed 's/(nothing)//g' | xargs; }
check "CAR light blinks while the car moves, then back off" "yes|1/6:0;" \
    "$(panel_all long popup-down | grep -q '1/6:1; 1/6:0; 1/6:1;' && echo yes || echo no)|$(panel_all long popup-down | awk '{print $NF}')"
check "  again for the lowering" "yes" "$(panel_all long-again popup-down-2 | grep -q '1/6:1; 1/6:0; 1/6:1;' && echo yes || echo no)"
check "  label texts put back" "stock 1 | stock 2" "$(line 'labels after')"
check "longer hold: once, lowers" "presses 2, raised 0" "$(state long-again)"
check "  with the lowering banner, held back" "show 0/67 Lowering car | Hold CAR to raise;|remove 0/67;|(nothing)" "$(line 'popups long-again')|$(line 'popups popup-down-2')|$(line long-again)"
check "other key held: nothing" "presses 2, raised 0" "$(state other-key)"
check "repeated press: counted from the first" "presses 3, raised 1|(nothing)" "$(state repeated-press)|$(line repeated-press)"
check "lone release: nothing, passed on" "presses 3, raised 1|release 7;" "$(state lone-release)|$(line lone-release)"
check "not available: nothing sent" "presses 3, raised 1" "$(state unavailable)"
check "  with the not-available banner" "show 0/67 Car lift not available | ;|remove 0/67;" "$(line 'popups unavailable')|$(line 'popups popup-down-3')"
check "banner and flashing off: lowers, neither" "presses 4, raised 0|(nothing)|(nothing)" "$(state popup-off)|$(line 'popups popup-off')|$(line 'panel popup-off')"
check "lift mode tap: reaches stock at release" "press 7; release 7;|presses 4" "$(line short-again)|$(state short-again | cut -d, -f1)"
check "odd jobs passed on" "not a key; null; null;" "$(line 'odd jobs')"
check "switched to log: nothing sent, key stock" "press 7; release 7;" "$(line logmode)"
check "  and nothing sent" "presses 4, raised 0|(nothing)" "$(state logmode)|$(line 'popups logmode')"
check "switched off: nothing sent, key stock" "presses 4, raised 0|press 7; release 7;" "$(state off)|$(line off)"
check "blinking started for the 4 lifts with it on, not for 'not available' or off" "4" "$(grep -c 'CAR light: blinking' "$D/log")"
check "no movement shown: blinks 5 s, then CAR lit again" "1/6:1;" "$(panel_all still still-end | awk '{print $NF}')"
grep -q 'flashing ends (no movement shown in 5 s)' "$D/log" && echo "ok    log: no movement" || { echo "FAIL  no 'no movement' line"; fail=1; }
grep -q 'flashing ends (car stopped)' "$D/log" && echo "ok    log: car stopped" || { echo "FAIL  no 'car stopped' line"; fail=1; }
check "stock changes on the HMI thread only" "none|true" "$(line 'off HMI thread')|$(line posted)"
grep -q 'lift mode not available (60036 = 1)' "$D/log" && echo "ok    log: not available" || { echo "FAIL  no 'not available' line"; fail=1; }
grep -q 'log only: nothing sent' "$D/log" && echo "ok    log: log only" || { echo "FAIL  no 'log only' line"; fail=1; }
grep -q '3 s later: .*60121' "$D/log" && echo "ok    log: state after" || { echo "FAIL  no 'later' line"; fail=1; }
[ "$fail" = 0 ] || { echo "--- log"; cat "$D/log"; echo "--- out"; cat "$D/out"; }

for r in noline zero yes; do
    use "$r"
    # The driver switches to log and off later; before that nothing may happen.
    check "[$(cat "$D/start")] long press: nothing" "presses 0, raised 0" "$(state long)"
done

# The menu: entries, scripts and the switch list.
ESD="$ROOT/greenmenu/cluster-map.esd"
GEM="$ROOT/greenmenu/GEM"
entries=$(awk '/^screen /{s=$2} s=="ClusterMapCarKey" && /GEM\//{sub(/.*GEM\//,""); sub(/".*/,""); print}' "$ESD")
check "menu: ClusterMapCarKey has 7 entries" "7" "$(echo "$entries" | grep -c .)"
for f in $entries; do
    [ -f "$GEM/$f" ] || { echo "FAIL  menu names $f, which does not exist"; fail=1; }
done
for f in "$GEM"/carkey_*.sh; do
    sed -n 's|.*menu_switch.sh" \([A-Z_]*\) \([a-z0-9]*\) now .*|\1=\2|p' "$f" | while read -r kv; do
        grep -q "[ |]$kv[|)]" "$ROOT/scripts/menu_switch.sh" ||
            { echo "FAIL  $(basename "$f") switches $kv, which menu_switch.sh refuses"; exit 1; }
    done || fail=1
done
check "menu: switches used" "CLUSTERMAP_CAR_KEY=0 CLUSTERMAP_CAR_KEY=lift CLUSTERMAP_CAR_KEY_FLASH=0 CLUSTERMAP_CAR_KEY_FLASH=1 CLUSTERMAP_CAR_KEY_POPUP=0 CLUSTERMAP_CAR_KEY_POPUP=1" \
    "$(sed -n 's|.*menu_switch.sh" \([A-Z_]*\) \([a-z0-9]*\) now .*|\1=\2|p' "$GEM"/carkey_*.sh | LC_ALL=C sort -u | tr '\n' ' ' | sed 's/ $//')"

[ "$fail" = 0 ] && echo CARKEY_LOGIC_OK || { echo CARKEY_LOGIC_FAILED; exit 1; }
