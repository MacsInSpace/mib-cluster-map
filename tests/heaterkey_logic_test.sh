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
check "switched to log: nothing sent, key stock" "toggles 4|press 1; release 1;" "$(line 'state logmode')|$(line logmode)"
check "switched off: nothing sent, key stock" "toggles 4|press 1; release 1;" "$(line 'state off')|$(line off)"
check "state line says reachable, models" "8" "$(grep -c 'processor reachable; models 60041=0, 60047=-2, ' "$T/log")"
check "state line says not reachable" "1" "$(grep -c 'processor NOT reachable (no button model 60050; no button model 60229; )' "$T/log")"
check "log mode logs the hold, sends nothing" "1" "$(grep -c 'log only: nothing sent' "$T/log")"
check "unreachable logged" "1" "$(grep -c 'aux heater processor not reached' "$T/log")"
check "no failure lines" "0" "$(grep -c 'failed\|Exception' "$T/log" || true)"
check "stock changes made on the HMI thread only" "off HMI thread: none" "$(grep '^off HMI thread' "$T/out")"
check "  and the toggles were posted" "posted: true" "$(grep '^posted' "$T/out")"

exit $fail
