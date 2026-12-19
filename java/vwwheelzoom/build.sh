#!/bin/bash
# Build ClusterMapVWWheelZoom.jar: steering-wheel zoom for the CarPlay map on
# the Virtual Cockpit of VW-group units with the VW navigation (first the
# Skoda MHI2_ER_SKG13_P4526). It holds this project's replacement of the
# cockpit-map state that gets the roller (src/.../MapViewerKombiStateVisible)
# and java/wheelzoom's WheelZoom, which sends a step to the CarPlay hook.
#
#   java/vwwheelzoom/build.sh [output dir]      default: build/ at the repo root
#
# Same rules as java/wheelzoom/build.sh: the unit's J9 runs Java 1.2-level
# class files, so the host javac's output is taken to version 46 with every
# StackMapTable removed (tools/StripFrames.java) and checked for StringBuilder,
# invokedynamic, class literals and boxing. stubs/ is compiled against, never
# packed.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT=${1:-"$ROOT/build"}
mkdir -p "$OUT"
OUT="$(cd "$OUT" && pwd)"
command -v javac >/dev/null && command -v javap >/dev/null && command -v jar >/dev/null || {
    echo "ERROR: javac, javap and jar are needed for the VW wheel-zoom jar (any JDK 8 or newer)"; exit 1; }

T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/classes" "$T/tools"
OURS=('de/vw/mib/asl/internal/navigation/map/kombi/MapViewerKombiStateVisible.class'
      'local/clustermap/WheelZoom.class')

ASM_JAR=${ASM_JAR:-}
if [ -z "$ASM_JAR" ]; then
  for f in /usr/share/java/asm.jar /usr/share/java/asm-all.jar /opt/gradle/lib/asm*.jar /usr/share/gradle/lib/asm*.jar \
           /usr/local/*/candidates/*/*/lib/asm-[0-9]*.jar /usr/share/java/asm-[0-9]*.jar /opt/*/lib/asm-[0-9]*.jar \
           "$HOME"/.gradle/caches/modules-2/files-2.1/org.ow2.asm/asm/*/*/asm-[0-9]*.jar "$HOME"/.m2/repository/org/ow2/asm/*/asm-[0-9]*.jar; do
    [ -f "$f" ] && ASM_JAR=$f && break
  done
fi
[ -n "$ASM_JAR" ] && [ -f "$ASM_JAR" ] || { echo "ERROR: ASM jar not found; set ASM_JAR"; exit 1; }

SRCS=()
while IFS= read -r f; do SRCS+=("$f"); done < <(find "$HERE/src" "$HERE/stubs" -name '*.java' | sort)
SRCS+=("$ROOT/java/wheelzoom/src/local/clustermap/WheelZoom.java")
javac --release 8 -nowarn -encoding UTF-8 -d "$T/classes" "${SRCS[@]}"
javac --class-path "$ASM_JAR" -d "$T/tools" "$ROOT/tools/StripFrames.java"

for c in "${OURS[@]}"; do
    f="$T/classes/$c"
    [ -f "$f" ] || { echo "ERROR: $c was not built"; exit 1; }
    java -cp "$ASM_JAR:$T/tools" StripFrames "$f"
    v=$(javap -v "$f" | sed -n 's/^ *major version: //p')
    [ "$v" = 46 ] || { echo "ERROR: $c is class version $v, not 46"; exit 1; }
    bad=$(javap -c -p -v "$f" | grep -E 'StackMapTable|StringBuilder|invokedynamic|InvokeDynamic|MethodHandle|ldc[_w]* +#[0-9]+ +// class|java/lang/(Boolean|Byte|Character|Double|Float|Integer|Long|Short)\.valueOf|BootstrapMethods' || true)
    [ -z "$bad" ] || { echo "ERROR: $c has something the unit's J9 cannot take:"; echo "$bad" | sort -u; exit 1; }
done

rm -f "$OUT/ClusterMapVWWheelZoom.jar"
(cd "$T/classes" && jar cf "$OUT/ClusterMapVWWheelZoom.jar" "${OURS[@]}")
echo "Built $OUT/ClusterMapVWWheelZoom.jar: version 46, no StackMapTable"
unzip -l "$OUT/ClusterMapVWWheelZoom.jar" | grep '\.class$'
