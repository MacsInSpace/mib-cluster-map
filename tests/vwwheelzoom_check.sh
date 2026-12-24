#!/bin/bash
# Check build/ClusterMapVWWheelZoom.jar against a converted stock lsd.jar of
# MHI2_ER_SKG13_P4526 (lsd.jxe 55840933 bytes) before installing it:
#
#   tests/vwwheelzoom_check.sh /path/to/P4526-lsd.jar
#
# 1. tools/WheelZoomCheck.java: the replacement fits the stock class (flags,
#    superclass, every stock constructor and method), every reference in the
#    bytecode resolves, and both classes pass the verifier.
# 2. Every stock member it reaches by name through reflection is there with
#    that signature.
# Make the lsd.jar from the unit's lsd.jxe (the porting folder has it) with
# jxe2jar. It is a Volkswagen/Harman file: keep it out of the repository.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
[ $# -eq 1 ] && [ -r "$1" ] || { echo "usage: $0 <stock lsd.jar>"; exit 2; }
JAR="$ROOT/build/ClusterMapVWWheelZoom.jar"
[ -r "$JAR" ] || "$ROOT/java/vwwheelzoom/build.sh"
java -Xverify:all --add-exports java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED \
    "$ROOT/tools/WheelZoomCheck.java" "$JAR" "$1" \
    de/vw/mib/asl/internal/navigation/map/kombi/MapViewerKombiStateVisible local/clustermap/WheelZoom

K=de.vw.mib.asl.internal.navigation.map.kombi
fail=0
need() {   # class, then a line javap -p prints for the member
    if javap -p -cp "$1" "$2" 2>/dev/null | grep -qF -- "$3"; then
        echo "ok    $2: $3"
    else
        echo "FAIL  $2 has no $3"; fail=1
    fi
}
need "$1" $K.MapViewerKombiTargetHSM "notifierDSI;"
need "$1" $K.MapViewerKombiTargetHSM "datapool;"
need "$1" $K.MapViewerKombiTargetHSM "notifierModel;"
need "$1" $K.MapViewerKombiTargetHSM "void transStateMapScaleContinuousIn()"
need "$1" $K.MapViewerKombiTargetHSM "void transStateMapScaleContinuousOut()"
need "$1" $K.MapViewerKombiDataPool "boolean isAutozoomActive()"
need "$1" $K.MapViewerKombiDataPool "void setAutozoomActive(boolean)"
need "$1" $K.MapViewerKombiDataPool "int getZoomLevel()"
need "$1" $K.MapViewerKombiDataPool "void setZoomLevel(int)"
need "$1" $K.MapViewerKombiDataPool "void setRecommendedZoom(float)"
need "$1" $K.MapViewerKombiDataPool "int getAutoZoomRecommendedZoomLast()"
need "$1" $K.MapViewerKombiNotifierDSI "void setZoomLevel(float)"
need "$1" $K.MapViewerKombiNotifierDSI "void viewSetVisible()"
need "$1" $K.MapViewerKombiNotifierModel "void notifyKombiMapVisible()"
need "$1" $K.MapViewerKombiStateMain "static void updateMapScaleInBAP(int, boolean)"
need "$1" de.vw.mib.asl.internal.navigation.map.MapViewerUtils "static float checkZoomLevelIsInRange(float)"
need "$1" de.vw.mib.asl.internal.navigation.map.MapViewerUtils "static int calculateZoomListIndexForKombiNew(int)"
need "$1" de.vw.mib.asl.internal.navigation.map.MapViewerUtils "static float calculateZoomLevelByZoomIndex(int)"
need "$1" de.vw.mib.asl.framework.internal.framework.ServiceManager "public static de.vw.mib.configuration.ConfigurationManagerDiag configManagerDiag;"
# getHsm() is in a superclass of the target, isFeatureFlagSet(int) in a
# generated superinterface of the configuration manager.
need "$1" de.vw.mib.genericevents.hsm.TargetHsmImpl "public final de.vw.mib.genericevents.hsm.Hsm getHsm()"
need "$1" de.vw.mib.configuration.internal.generated.ConfigurationManagerGenerated "boolean isFeatureFlagSet(int)"
[ $fail = 0 ] && echo VWWHEELZOOM_REFLECTION_OK || { echo VWWHEELZOOM_REFLECTION_FAILED; exit 1; }
