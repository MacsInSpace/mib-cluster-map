#!/bin/bash
# Four soft keys around the rotary knob as a D-pad (SoftkeyDpad), against
# stand-ins for the stock models and terminal mode listeners
# (tests/softkeydpad_fakes): the listener stays stock and is wrapped, off
# (default) passes every key through unchanged, CLUSTERMAP_SOFTKEY_DPAD=1
# sends both directions per corner through the stock controller and leaves
# the other keys stock; a new stock listener is wrapped again and model
# 240022 is ignored when the configuration has two virtual button models.
#
#   tests/softkeydpad_logic_test.sh [ClusterMapWheelZoom.jar]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR=${1:-"$ROOT/build/ClusterMapWheelZoom.jar"}
T=$(mktemp -d)
trap 'rm -rf "$T"; rm -f /tmp/clustermap-softkeys.log' EXIT
mkdir -p "$T/fakes"
SRCS=()
while IFS= read -r -d '' f; do SRCS+=("$f"); done < <(find "$ROOT/tests/softkeydpad_fakes" -name '*.java' -print0)
javac --release 8 -nowarn -cp "$JAR" -d "$T/fakes" "${SRCS[@]}"
java -cp "$T/fakes:$JAR" -Dclustermap.softkeydpad.conf="$T/conf" softkeytest.Driver
