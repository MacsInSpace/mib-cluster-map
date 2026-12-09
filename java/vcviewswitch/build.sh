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
ASM_JAR=${ASM_JAR:-}
if [ -z "$ASM_JAR" ]; then
  for _asm_candidate in /usr/share/java/asm.jar /usr/share/java/asm-all.jar /opt/gradle/lib/asm*.jar /usr/share/gradle/lib/asm*.jar; do
    for f in $_asm_candidate; do [ -f "$f" ] && ASM_JAR=$f && break 2; done
  done
fi
if [ -z "$ASM_JAR" ]; then
  for f in /usr/local/*/candidates/*/*/lib/asm-[0-9]*.jar /usr/share/java/asm-[0-9]*.jar /opt/*/lib/asm-[0-9]*.jar "$HOME"/.gradle/caches/modules-2/files-2.1/org.ow2.asm/asm/*/*/asm-[0-9]*.jar "$HOME"/.m2/repository/org/ow2/asm/*/asm-[0-9]*.jar; do
    [ -f "$f" ] && ASM_JAR=$f && break
  done
fi
[ -n "$ASM_JAR" ] && [ -f "$ASM_JAR" ] || { echo "ERROR: ASM jar not found; set ASM_JAR"; exit 1; }

javac --release 8 -nowarn -encoding UTF-8 -d "$CLASSES" \
    "$HERE/src/com/mhi2/vcview/VCViewWatcher.java"
javac --class-path "$ASM_JAR" \
    -d "$WORK" "$ROOT/tools/StripFrames.java"
find "$CLASSES" -name '*.class' -print | sort | while IFS= read -r f; do
    java -cp "$ASM_JAR:$WORK" StripFrames "$f"
    v=$(javap -v "$f" | sed -n 's/^ *major version: //p')
    [ "$v" = 46 ] || { echo "ERROR: $f is class version $v, not 46"; exit 1; }
    bad=$(javap -c -p -v "$f" |
        grep -E 'StackMapTable|StringBuilder|invokedynamic|InvokeDynamic|MethodHandle|java/lang/(Boolean|Byte|Character|Double|Float|Integer|Long|Short)\.valueOf|BootstrapMethods' || true)
    [ -z "$bad" ] || { echo "ERROR: $f has unsupported bytecode:"; echo "$bad" | sort -u; exit 1; }
done

rm -f "$OUT/VCViewSwitch.jar"
jar cf "$OUT/VCViewSwitch.jar" -C "$CLASSES" .
echo "Built $OUT/VCViewSwitch.jar: view module only, class version 46"
