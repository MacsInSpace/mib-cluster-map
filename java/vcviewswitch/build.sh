#!/bin/sh
# Build the independent Virtual Cockpit view-detection module.
set -eu

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
OUT=${1:-"$ROOT/build"}
WORK=$(mktemp -d "${TMPDIR:-/tmp}/vcviewswitch.XXXXXX")
trap 'rm -rf "$WORK"' 0 1 2 15
CLASSES="$WORK/classes"
CLASS=com/mhi2/vcview/VCViewWatcher.class
mkdir -p "$OUT" "$CLASSES"

javac --release 8 -nowarn -encoding UTF-8 -d "$CLASSES" \
    "$HERE/src/com/mhi2/vcview/VCViewWatcher.java"
javac --class-path "/usr/local/sdkman/candidates/gradle/9.8.2/lib/asm-9.10.1.jar" \
    -d "$WORK" "$ROOT/tools/StripFrames.java"
java -cp "/usr/local/sdkman/candidates/gradle/9.8.2/lib/asm-9.10.1.jar:$WORK" \
    StripFrames "$CLASSES/$CLASS"
v=$(javap -v "$CLASSES/$CLASS" | sed -n 's/^ *major version: //p')
[ "$v" = 46 ] || { echo "ERROR: VCViewWatcher.class is version $v, not 46"; exit 1; }
bad=$(javap -c -p -v "$CLASSES/$CLASS" |
    grep -E 'StackMapTable|StringBuilder|invokedynamic|InvokeDynamic|MethodHandle|java/lang/Integer\.valueOf|java/lang/Boolean\.valueOf|BootstrapMethods' || true)
[ -z "$bad" ] || { echo "ERROR: VCViewWatcher.class has unsupported bytecode:"; echo "$bad" | sort -u; exit 1; }

rm -f "$OUT/VCViewSwitch.jar"
jar cf "$OUT/VCViewSwitch.jar" -C "$CLASSES" .
echo "Built $OUT/VCViewSwitch.jar: view module only, class version 46"
