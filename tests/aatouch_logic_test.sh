#!/bin/bash
# Android Auto touchpad cursor helpers (AaTouch): off by default,
# CLUSTERMAP_AA_TOUCH_CURSOR=1 switches it on, day/night state, and a tap
# sends touchscreen down+up at x,y from the stock DSI proxy.
#
#   tests/aatouch_logic_test.sh [ClusterMapWheelZoom.jar]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR=${1:-"$ROOT/build/ClusterMapWheelZoom.jar"}
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/fakes"
SRCS=()
while IFS= read -r f; do SRCS+=("$f"); done < <(find "$ROOT/java/wheelzoom/stubs" -name '*.java' | sort)
javac --release 8 -nowarn -cp "$JAR" -d "$T/fakes" "${SRCS[@]}"
javac --release 8 -nowarn -cp "$T/fakes:$JAR" -d "$T/fakes" "$ROOT/tests/aatouch_fakes/aatouchtest/Driver.java"
java -cp "$T/fakes:$JAR" -Dclustermap.aatouch.conf="$T/conf" aatouchtest.Driver
