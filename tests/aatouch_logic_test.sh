#!/bin/bash
# Android Auto touchpad cursor, its event filter and the DSIAndroidAuto2Proxy
# written from scratch, against a fake HMI (tests/aatouch_fakes): the real
# event queue filter chain and an "HMI" thread, plus the DSI stand-ins.
#  - AaTouch: off by default, CLUSTERMAP_AA_TOUCH_CURSOR=1 switches it on,
#    day/night state, a tap sends touchscreen down+up at x,y.
#  - the proxy: notification attributes, config left alone when off, an
#    800x480 touchscreen advertised when on, night mode, touch pass-through.
#  - TouchCursor.start installs TouchCursorFilter; map panning is set on the
#    HMI thread before the first touch; a swipe moves the cursor and does not
#    click; a tap clicks on release once at the moved cursor; touchpad keys
#    and a joystick after a press are swallowed; other keys/touch events pass;
#    the encoder key re-applies the mode on the next press; CarPlay gets the
#    stock touchpad.
#
#   tests/aatouch_logic_test.sh [ClusterMapWheelZoom.jar]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR=${1:-"$ROOT/build/ClusterMapWheelZoom.jar"}
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/fakes"
SRCS=()
while IFS= read -r -d '' f; do SRCS+=("$f"); done < <(find "$ROOT/tests/aatouch_fakes" "$ROOT/java/wheelzoom/stubs/org/dsi" "$ROOT/java/wheelzoom/stubs/fi" -name '*.java' -print0)
SRCS+=("$ROOT/java/wheelzoom/stubs/de/audi/atip/log/LogChannel.java")
javac --release 8 -nowarn -cp "$JAR" -d "$T/fakes" "${SRCS[@]}"
java -cp "$T/fakes:$JAR" -Dclustermap.aatouch.conf="$T/conf" aatouchtest.Driver
