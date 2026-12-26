#!/bin/bash
# Build ClusterMapAaTouch.jar: the Android Auto touchpad cursor (AaTouch, its
# view, filter, knob speed and touchscreen configuration) and the log-only
# input record (AaInputLog); no stock class replaced, started by
# ClusterMapStart.jar.
#
#   java/aatouch/build.sh [output dir]      default: build/ at the repo root
#
# The unit's J9 is a Java 1.2-level VM: class version 46, no StackMapTable,
# as the package's other jars (java/gfxkeep/build.sh, same three ways):
#   IBM_JDK_DIR=<unpacked IBM SDK>   IBM javac -source 1.2 -target 1.2 (Docker)
#   a JDK 8 javac                    -source 1.2 -target 1.2 straight away
#   any newer javac                  --release 8, then version 46 and every
#                                    StackMapTable removed (tools/StripFrames.java)
# Either way the result is checked: version 46, no StackMapTable, and none of
# StringBuilder, invokedynamic, class literals or boxing.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT=${1:-"$ROOT/build"}
mkdir -p "$OUT"
OUT="$(cd "$OUT" && pwd)"
command -v javap >/dev/null && command -v jar >/dev/null || {
    echo "ERROR: javap and jar are needed for the touchpad cursor jar (any JDK 8 or newer)"; exit 1; }

T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/classes"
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
OURS=('local/clustermap/AaTouch.class' 'local/clustermap/AaTouchFilter.class'
      'local/clustermap/AaTouchView.class' 'local/clustermap/AaTouchConfig.class'
      'local/clustermap/AaTouchKnob.class' 'local/clustermap/AaTouchKnobFilter.class'
      'local/clustermap/AaHmi.class' 'local/clustermap/AaHmiJob.class'
      'local/clustermap/AaInputLog.class' 'local/clustermap/AaInputFilter.class'
      'local/clustermap/AaDayNight.class' 'local/clustermap/AaUnit.class'
      'local/clustermap/AaTouchViewEal.class')

if [ -n "${IBM_JDK_DIR:-}" ]; then
    [ -x "$IBM_JDK_DIR/bin/javac" ] || { echo "ERROR: no javac in IBM_JDK_DIR=$IBM_JDK_DIR"; exit 1; }
    command -v docker >/dev/null || { echo "ERROR: IBM_JDK_DIR needs Docker (the IBM JDK is 32-bit x86)"; exit 1; }
    echo "Compiling with IBM javac -source 1.2 -target 1.2 (i386 container)"
    docker run --rm --network none -u "$(id -u):$(id -g)" \
        -v "$IBM_JDK_DIR:/ibmjdk:ro" -v "$HERE:/src:ro" -v "$T/classes:/out" \
        "${IBM_IMAGE:-i386/debian:bookworm-slim}" bash -c \
        'set -e; find /src/src /src/stubs -name "*.java" | sort > /tmp/srcs
         /ibmjdk/bin/javac -source 1.2 -target 1.2 -nowarn -d /out @/tmp/srcs'
    HOW="IBM javac 1.2 target"
else
    command -v javac >/dev/null || { echo "ERROR: javac is needed (any JDK 8 or newer)"; exit 1; }
    SRCS=()
    while IFS= read -r f; do SRCS+=("$f"); done < <(find "$HERE/src" "$HERE/stubs" -name '*.java' | sort)
    if javac -version 2>&1 | grep -q ' 1\.8\.'; then
        echo "Compiling with the host JDK 8 javac -source 1.2 -target 1.2"
        javac -source 1.2 -target 1.2 -nowarn -encoding UTF-8 -d "$T/classes" "${SRCS[@]}" 2>&1 \
            | grep -v -e 'bootstrap class path' -e 'obsolete' -e 'suppress warnings' -e '^[0-9]* warnings*$' || true
        HOW="host JDK 8 javac, 1.2 target"
    else
        echo "Compiling with the host javac --release 8, then frames stripped to version 46"
        javac --release 8 -nowarn -encoding UTF-8 -d "$T/classes" "${SRCS[@]}"
        for c in "${OURS[@]}"; do
            java -cp "$ASM_JAR:$ROOT/tools" StripFrames "$T/classes/$c"
        done
        HOW="host javac, frames stripped"
    fi
fi

for c in "${OURS[@]}"; do
    f="$T/classes/$c"
    [ -f "$f" ] || { echo "ERROR: $c was not built"; exit 1; }
    v=$(javap -v "$f" | sed -n 's/^ *major version: //p')
    [ "$v" = 46 ] || { echo "ERROR: $c is class version $v, not 46"; exit 1; }
    bad=$(javap -c -p -v "$f" | grep -E 'StackMapTable|StringBuilder|invokedynamic|InvokeDynamic|MethodHandle|ldc[_w]* +#[0-9]+ +// class|java/lang/Integer\.valueOf|java/lang/Boolean\.valueOf|BootstrapMethods' || true)
    [ -z "$bad" ] || { echo "ERROR: $c has something the unit's J9 cannot take:"; echo "$bad" | sort -u; exit 1; }
done

rm -f "$OUT/ClusterMapAaTouch.jar"
(cd "$T/classes" && jar cf "$OUT/ClusterMapAaTouch.jar" "${OURS[@]}")
echo "Built $OUT/ClusterMapAaTouch.jar ($HOW): version 46, no StackMapTable"
unzip -l "$OUT/ClusterMapAaTouch.jar" | grep '\.class$'
