#!/usr/bin/env bash
# Build the one listener replacement shared by the independent A3 Java modules.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT=${1:-"$ROOT/build"}
WORK=$(mktemp -d "${TMPDIR:-/tmp}/a3bootstrap.XXXXXX")
trap 'rm -rf "$WORK"' EXIT

STUBS="$ROOT/java/androidadio/stubs"
SOURCE="$HERE/src/de/audi/app/terminalmode/smartphone/androidauto2/AndroidAuto2ListenerDistributor.java"
CLASS=de/audi/app/terminalmode/smartphone/androidauto2/AndroidAuto2ListenerDistributor.class
mkdir -p "$OUT" "$WORK/stubs" "$WORK/classes"

javac --release 8 -nowarn -encoding UTF-8 -d "$WORK/stubs" \
    $(find "$STUBS" -name '*.java' | sort)
javac --release 8 -nowarn -encoding UTF-8 -cp "$WORK/stubs" -d "$WORK/classes" "$SOURCE"
javac --class-path "/usr/local/sdkman/candidates/gradle/9.8.2/lib/asm-9.10.1.jar" \
    -d "$WORK" "$ROOT/tools/StripFrames.java"
java -cp "/usr/local/sdkman/candidates/gradle/9.8.2/lib/asm-9.10.1.jar:$WORK" \
    StripFrames "$WORK/classes/$CLASS"
v=$(javap -v "$WORK/classes/$CLASS" | sed -n 's/^ *major version: //p')
[ "$v" = 46 ] || { echo "ERROR: shared listener class is version $v, not 46"; exit 1; }
bad=$(javap -c -p -v "$WORK/classes/$CLASS" |
    grep -E 'StackMapTable|StringBuilder|invokedynamic|InvokeDynamic|MethodHandle|java/lang/Integer\.valueOf|java/lang/Boolean\.valueOf|BootstrapMethods' || true)
[ -z "$bad" ] || { echo "ERROR: shared listener class has unsupported bytecode:"; echo "$bad" | sort -u; exit 1; }

rm -f "$OUT/A3JavaBootstrap.jar"
asset="$ROOT/java/a3bootstrap/patched/de/audi/tghu/navi/app/cluster/CombiBAPListener.class"
[ -r "$asset" ] || { echo "ERROR: patched P5089 CombiBAPListener asset is missing" >&2; exit 1; }
v=$(javap -v "$asset" | sed -n 's/^ *major version: //p')
[ "$v" = 46 ] || { echo "ERROR: patched CombiBAPListener is class version $v, not 46" >&2; exit 1; }
bad=$(javap -c -p -v "$asset" | grep -E 'StackMapTable|StringBuilder|invokedynamic|InvokeDynamic|MethodHandle|BootstrapMethods' || true)
[ -z "$bad" ] || { echo "ERROR: patched CombiBAPListener has unsupported bytecode:" >&2; echo "$bad" >&2; exit 1; }
(cd "$WORK/classes" && jar cf "$OUT/A3JavaBootstrap.jar" "$CLASS")
jar uf "$OUT/A3JavaBootstrap.jar" -C "$ROOT/java/a3bootstrap/patched" de/audi/tghu/navi/app/cluster/CombiBAPListener.class
echo "Built $OUT/A3JavaBootstrap.jar: single shared listener, class version 46"
