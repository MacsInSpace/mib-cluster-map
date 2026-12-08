#!/bin/bash
# Check build/ClusterMapGfxKeep.jar against a converted stock lsd.jar of
# MHI2_ER_AU57x_K3663 (MU1425; lsd.jxe 44688282 bytes) before installing it:
#
#   tests/gfxkeep_check.sh /path/to/K3663_lsd_base.jar
#
# Verifies both bytecode replacement rules (UpdateGfxState) and every class,
# method, constructor, and field accessed via reflection in GfxKeep.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
[ $# -eq 1 ] && [ -r "$1" ] || { echo "usage: $0 <stock lsd.jar>"; exit 2; }
[ -r "$ROOT/build/ClusterMapGfxKeep.jar" ] || "$ROOT/java/gfxkeep/build.sh" "$ROOT/build"
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
javac --add-exports java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED \
    -d "$T" "$ROOT/tools/WheelZoomCheck.java" "$ROOT/tools/GfxKeepCheck.java"
java -Xverify:all --add-exports java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED \
    -cp "$T" GfxKeepCheck "$ROOT/build/ClusterMapGfxKeep.jar" "$1"

