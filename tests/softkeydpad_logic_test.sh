#!/bin/bash
# Four soft keys around the rotary knob as a D-pad (TMVirtualButtonListener),
# against stand-ins for the terminal mode classes: stock mapping when the
# setting is off (default) and two directional presses per corner when
# CLUSTERMAP_SOFTKEY_DPAD=1.
#
#   tests/softkeydpad_logic_test.sh [ClusterMapWheelZoom.jar]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR=${1:-"$ROOT/build/ClusterMapWheelZoom.jar"}
T=$(mktemp -d)
trap 'rm -rf "$T"; rm -f /tmp/clustermap-softkeys.log' EXIT
mkdir -p "$T/fakes"
SRCS=()
while IFS= read -r f; do SRCS+=("$f"); done < <(find "$ROOT/java/wheelzoom/stubs" -name '*.java' | sort)
javac --release 8 -nowarn -cp "$JAR" -d "$T/fakes" "${SRCS[@]}"
javac --release 8 -nowarn -cp "$T/fakes:$JAR" -d "$T/fakes" "$ROOT/tests/softkeydpad_fakes/softkeytest/Driver.java"
java -cp "$T/fakes:$JAR" -Dclustermap.softkeydpad.conf="$T/conf" softkeytest.Driver
