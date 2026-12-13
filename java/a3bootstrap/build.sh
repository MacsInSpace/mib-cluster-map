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

javac --release 8 -nowarn -encoding UTF-8 -d "$WORK/stubs" \
    $(find "$STUBS" -name '*.java' | sort)
javac --release 8 -nowarn -encoding UTF-8 -cp "$WORK/stubs" -d "$WORK/classes" "$SOURCE"
javac --class-path "$ASM_JAR" \
    -d "$WORK" "$ROOT/tools/StripFrames.java"
java -cp "$ASM_JAR:$WORK" \
    StripFrames "$WORK/classes/$CLASS"
v=$(javap -v "$WORK/classes/$CLASS" | sed -n 's/^ *major version: //p')
[ "$v" = 46 ] || { echo "ERROR: shared listener class is version $v, not 46"; exit 1; }
bad=$(javap -c -p -v "$WORK/classes/$CLASS" |
    grep -E 'StackMapTable|StringBuilder|invokedynamic|InvokeDynamic|MethodHandle|java/lang/Integer\.valueOf|java/lang/Boolean\.valueOf|BootstrapMethods' || true)
[ -z "$bad" ] || { echo "ERROR: shared listener class has unsupported bytecode:"; echo "$bad" | sort -u; exit 1; }

rm -f "$OUT/A3JavaBootstrap.jar"
(cd "$WORK/classes" && jar cf "$OUT/A3JavaBootstrap.jar" "$CLASS")
echo "Built $OUT/A3JavaBootstrap.jar: single shared listener, class version 46"
