#!/bin/bash
# HeaterKey (hold the console RADIO key to switch the auxiliary heater) against
# a fake HMI (tests/heaterkey_fakes). toggle mode: a short press always
# reaches stock; a hold of at least the set time is held back from stock and
# calls the stock processor's toggleOnOffByJokerKey() once per press, on the
# HMI thread, reached through button model 60229's listener. log mode, off and
# no line call nothing.
#
#   tests/heaterkey_logic_test.sh [ClusterMapWheelZoom.jar]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR=${1:-"$ROOT/build/ClusterMapWheelZoom.jar"}
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/fakes"
SRCS=()
while IFS= read -r -d '' f; do SRCS+=("$f"); done < <(find "$ROOT/tests/heaterkey_fakes" -name '*.java' -print0)
javac --release 8 -nowarn -cp "$JAR" -d "$T/fakes" "${SRCS[@]}"
fail=0
check() { # what, expected, got
    if [ "$2" = "$3" ]; then echo "ok    $1"; else echo "FAIL  $1: expected [$2], got [$3]"; fail=1; fi
}
printf 'CLUSTERMAP_HEATER_KEY=toggle\nCLUSTERMAP_HEATER_KEY_HOLD_MS=800\n' > "$T/conf"
rm -f "$T/log"
java -cp "$T/fakes:$JAR" -Dclustermap.heaterkey.conf="$T/conf" -Dclustermap.heaterkey.log="$T/log" \
    -Dclustermap.heaterkey.delay=200 heatertest.Driver "$T/conf" > "$T/out"
line() { sed -n "s/^$1: //p" "$T/out"; }

check "short press: reaches stock" "press 1; release 1;" "$(line short)"
check "  and toggles nothing" "toggles 0" "$(line 'state short')"
check "under the hold time: nothing" "toggles 0" "$(line 'state under')"
check "long press: held back from stock" "(nothing)" "$(line long)"
check "  and toggles once" "toggles 1" "$(line 'state long')"
check "longer hold: once, held back" "toggles 2|(nothing)" "$(line 'state long-again')|$(line long-again)"
check "other key held: nothing" "toggles 2" "$(line 'state other-key')"
check "repeated press: counted from the first" "toggles 3|(nothing)" "$(line 'state repeated-press')|$(line repeated-press)"
check "lone release: nothing, passed on" "toggles 3|release 1;" "$(line 'state lone-release')|$(line lone-release)"
check "odd jobs passed on" "not a key; null; null;" "$(line 'odd jobs')"
check "processor not reachable: nothing" "toggles 3" "$(line 'state unreachable')"
check "own button 60050 reached when the joker's is not: toggles" "toggles 4" "$(line 'state direct')"
check "switched to log: nothing sent, key stock" "toggles 7|press 1; release 1;" "$(line 'state logmode')|$(line logmode)"
check "switched off: nothing sent, key stock" "toggles 7|press 1; release 1;" "$(line 'state off')|$(line off)"
pops() { grep -cF -e "popup: $1" "$T/out" || true; }
check "banner: on, with the run time" "2" "$(pops 'show 0/67 Heater on | for 20 min')"
check "banner: off, line 2 empty" "2" "$(pops 'show 0/67 Heater off | ')"
check "banner: nothing changed (twice: no processor, no flip)" "2" "$(pops 'show 0/67 Heater did not switch | ')"
check "no banner with a heater fault, or with the pop-up off: 6 shown in all" "6" "$(pops 'show')"
check "banner removed after 3 s (banners a few seconds apart share one removal)" "4" "$(pops 'remove 0/67')"
check "  and the label texts put back" "labels after: stock 1 | stock 2" "$(grep '^labels after' "$T/out")"
check "fault: stock message only, logged" "1" "$(grep -c 'heater fault hint 60041 = 3: stock message only' "$T/log")"
check "no change in 5 s logged" "2" "$(grep -c 'heater state did not change in 5 s' "$T/log")"
check "timer end (no hold in 10 s) logged" "1" "$(grep -c 'heater [a-z]* with no hold in the last 10 s (60052 ' "$T/log")"
check "no such line for the holds' own changes" "1" "$(grep -c 'with no hold in the last 10 s' "$T/log")"
check "pop-up off logged" "1" "$(grep -c 'RADIO key pop-up: off' "$T/log")"
check "state line says reachable, models" "11" "$(grep -c 'processor reachable; models 60041=0, 60047=-2, ' "$T/log")"
check "state line says not reachable" "2" "$(grep -c 'processor NOT reachable (no button model 60050; no button model 60229; )' "$T/log")"
check "log mode logs the hold, sends nothing" "1" "$(grep -c 'log only: nothing sent' "$T/log")"
check "unreachable logged" "1" "$(grep -c 'aux heater processor not reached' "$T/log")"
check "no failure lines" "0" "$(grep -c 'failed\|Exception' "$T/log" || true)"
check "stock changes made on the HMI thread only" "off HMI thread: none" "$(grep '^off HMI thread' "$T/out")"
check "  and the toggles were posted" "posted: true" "$(grep '^posted' "$T/out")"

# The menu: every ClusterMapHeaterKey entry names a heaterkey_*.sh that
# exists, and every setting those scripts switch is one menu_switch.sh accepts.
ESD="$ROOT/greenmenu/cluster-map.esd"
GEM="$ROOT/greenmenu/GEM"
entries=$(awk '/^screen /{s=$2} s=="ClusterMapHeaterKey" && /GEM\//{sub(/.*GEM\//,""); sub(/".*/,""); print}' "$ESD")
check "menu: ClusterMapHeaterKey has 5 entries" "5" "$(echo "$entries" | grep -c .)"
for f in $entries; do
    [ -f "$GEM/$f" ] || { echo "FAIL  menu names $f, which does not exist"; fail=1; }
done
for f in "$GEM"/heaterkey_*.sh; do
    sed -n 's|.*menu_switch.sh" \([A-Z_]*\) \([a-z0-9]*\) now .*|\1=\2|p' "$f" | while read -r kv; do
        grep -q "[ |]$kv[|)]" "$ROOT/scripts/menu_switch.sh" ||
            { echo "FAIL  $(basename "$f") switches $kv, which menu_switch.sh refuses"; exit 1; }
    done || fail=1
done
check "menu: switches used" "CLUSTERMAP_HEATER_KEY=0 CLUSTERMAP_HEATER_KEY=toggle CLUSTERMAP_HEATER_KEY_POPUP=0 CLUSTERMAP_HEATER_KEY_POPUP=1" \
    "$(sed -n 's|.*menu_switch.sh" \([A-Z_]*\) \([a-z0-9]*\) now .*|\1=\2|p' "$GEM"/heaterkey_*.sh | LC_ALL=C sort -u | tr '\n' ' ' | sed 's/ $//')"

exit $fail
