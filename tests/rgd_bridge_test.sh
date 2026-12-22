#!/bin/bash
# Host verification of the AU57x HUD/cluster route guidance reader
# (ClusterMapGfxKeep.jar) against stand-ins of the stock classes:
#  1. SideStreets and ManeuverMapper: intersection and roundabout side-street
#     rays, motorway EXIT_LEFT/EXIT_RIGHT icons, the keep left/right fork
#     icon, and the distance bar, which counts the metres down from 200 (300
#     on motorway turn-offs) like the car's own navigation.
#  2. GfxKeep: the stock path (ClusterService.updateRgActive, updateRGIString,
#     refreshDistanceToNextManeuver, travelParameters), torn reads (end=<seq>
#     must be the last line), rgActive re-assertion, reroute hold, the 800 ms
#     zero-state grace, no direct DDP2 writes unless CLUSTERMAP_RGD_PATH=direct,
#     and the reader staying off without GAL_NAV_RGD_STATE=1.
#  3. Cockpit menu: confirmed AA/CarPlay source, OEM handback, provider
#     mismatch, and player loss against a local mock player and a queued HMI.
# Uses the unit's /tmp file names on the host, saved and put back.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR=${1:-"$ROOT/build/ClusterMapGfxKeep.jar"}
if [ "$#" -eq 0 ]; then
    "$ROOT/java/gfxkeep/build.sh" "$ROOT/build" >/dev/null
fi

T=$(mktemp -d)
SAVED_FILES="/tmp/clustermap-rgd.state /tmp/clustermap-rgd.disabled /tmp/clustermap-gfxstate.log /tmp/clustermap-gfxkeep-off /tmp/mibr-carplay111.state /tmp/carplay_cluster.pid /tmp/gal_dualscreen.conf"
for sf in $SAVED_FILES; do
    [ -e "$sf" ] && mv "$sf" "$T/$(basename "$sf").saved"
done
cleanup() {
    rm -f $SAVED_FILES
    for sf in $SAVED_FILES; do
        [ -e "$T/$(basename "$sf").saved" ] && mv "$T/$(basename "$sf").saved" "$sf"
    done
    rm -rf "$T"
}
trap cleanup EXIT

# 1. SideStreets and ManeuverMapper
cat > "$T/TestMapper.java" <<'EOF'
import java.util.Arrays;
import local.clustermap.ManeuverMapper;
import local.clustermap.SideStreets;

public class TestMapper {
    public static void main(String[] args) throws Throwable {
        int[] left = ManeuverMapper.map(ManeuverMapper.MT_LEFT_TURN, -90, 0, 1, true);
        if (left[0] != ManeuverMapper.TURN || left[1] != ManeuverMapper.DIR_LEFT) {
            throw new IllegalStateException("LEFT_TURN failed: " + left[0] + "," + left[1]);
        }

        /* Exact K3663 native RGI capture parity: right turn (+90) with side street left (-90) -> [13, 192, -1, 64] */
        int[] right = ManeuverMapper.map(ManeuverMapper.MT_RIGHT_TURN, 90, 0, 1, true);
        short[] rgiRightCross = ManeuverMapper.buildDdp2RgiStream(
                right[0], right[1], ManeuverMapper.MT_RIGHT_TURN, 0, 1, new int[] {-90}, 90, true, true);
        if (!Arrays.equals(rgiRightCross, new short[] {13, 192, -1, 64})) {
            throw new IllegalStateException("Right cross RGI mismatch: " + Arrays.toString(rgiRightCross));
        }

        /* SideStreets disabled -> [13, 192] */
        short[] rgiNoSide = ManeuverMapper.buildDdp2RgiStream(
                right[0], right[1], ManeuverMapper.MT_RIGHT_TURN, 0, 1, new int[] {-90}, 90, true, false);
        if (!Arrays.equals(rgiNoSide, new short[] {13, 192})) {
            throw new IllegalStateException("Disabled side streets mismatch: " + Arrays.toString(rgiNoSide));
        }

        /* Motorway off-ramp icons (EXIT_LEFT=16 / EXIT_RIGHT=15) + fixed side street [0] */
        int[] rampL = ManeuverMapper.map(ManeuverMapper.MT_OFF_RAMP, -30, 0, 1, true);
        if (rampL[0] != ManeuverMapper.EXIT_LEFT || rampL[1] != ManeuverMapper.DIR_SLIGHT_LEFT) {
            throw new IllegalStateException("MT_OFF_RAMP LHT failed: " + Arrays.toString(rampL));
        }
        short[] rgiRampL = ManeuverMapper.buildDdp2RgiStream(
                rampL[0], rampL[1], ManeuverMapper.MT_OFF_RAMP, 0, 1, null, -30, true, true);
        if (!Arrays.equals(rgiRampL, new short[] {16, 32, -1, 0})) {
            throw new IllegalStateException("MT_OFF_RAMP RGI failed: " + Arrays.toString(rgiRampL));
        }
        int[] hwyR = ManeuverMapper.map(ManeuverMapper.MT_HIGHWAY_OFF_RAMP_RIGHT, 1000, 0, 0, false);
        if (hwyR[0] != ManeuverMapper.EXIT_RIGHT || hwyR[1] != ManeuverMapper.DIR_SLIGHT_RIGHT) {
            throw new IllegalStateException("MT_HIGHWAY_OFF_RAMP_RIGHT failed: " + Arrays.toString(hwyR));
        }

        /* Keep left / right: the car's own navigation draws the fork icon,
         * [19,64] / [19,192], with no side-street rays (A6 C7.5 drive log). */
        int[] keepR = ManeuverMapper.map(ManeuverMapper.MT_KEEP_RIGHT, 1000, 0, 0, false);
        int[] keepL = ManeuverMapper.map(ManeuverMapper.MT_KEEP_LEFT, 1000, 0, 0, false);
        if (keepR[0] != ManeuverMapper.FORK_2 || keepR[1] != ManeuverMapper.DIR_RIGHT
                || keepL[0] != ManeuverMapper.FORK_2 || keepL[1] != ManeuverMapper.DIR_LEFT) {
            throw new IllegalStateException("MT_KEEP_LEFT/RIGHT fork failed: "
                    + Arrays.toString(keepL) + " " + Arrays.toString(keepR));
        }
        short[] rgiKeepR = ManeuverMapper.buildDdp2RgiStream(
                keepR[0], keepR[1], ManeuverMapper.MT_KEEP_RIGHT, 0, 0, null, 1000, false, true);
        if (!Arrays.equals(rgiKeepR, new short[] {19, 192})) {
            throw new IllegalStateException("MT_KEEP_RIGHT RGI failed: " + Arrays.toString(rgiKeepR));
        }
        /* No rays even when the phone sends the junction (CarPlay can). */
        short[] rgiKeepRays = ManeuverMapper.buildDdp2RgiStream(
                keepR[0], keepR[1], ManeuverMapper.MT_KEEP_RIGHT, 0, 0, new int[] {-90}, 30, true, true);
        if (!Arrays.equals(rgiKeepRays, new short[] {19, 192})) {
            throw new IllegalStateException("MT_KEEP_RIGHT with junction RGI failed: " + Arrays.toString(rgiKeepRays));
        }

        /* Roundabout LHT with side streets at -90 and +90, exiting straight (0 deg) */
        int[] rbtLht = ManeuverMapper.map(ManeuverMapper.MT_ROUNDABOUT_EXIT_1 + 1, 0, -1, 1, true);
        if (rbtLht[0] != ManeuverMapper.ROUNDABOUT_TRS_LEFT || rbtLht[1] != ManeuverMapper.DIR_STRAIGHT) {
            throw new IllegalStateException("ROUNDABOUT LHT failed: " + rbtLht[0] + "," + rbtLht[1]);
        }
        short[] rgiRbt = ManeuverMapper.buildDdp2RgiStream(
                rbtLht[0], rbtLht[1], ManeuverMapper.MT_ROUNDABOUT_EXIT_1 + 1, -1, 1,
                new int[] {-90, 90}, 0, true, true);
        if (!Arrays.equals(rgiRbt, new short[] {22, 0, -1, 64, 192})) {
            throw new IllegalStateException("Roundabout side streets mismatch: " + Arrays.toString(rgiRbt));
        }

        /* Enter roundabout fixed side street: LHT=192, RHT=64 */
        int[] enterLht = SideStreets.calcSideStreetDirections(ManeuverMapper.MT_ENTER_ROUNDABOUT, 0, 1, null, 1000);
        int[] enterRht = SideStreets.calcSideStreetDirections(ManeuverMapper.MT_ENTER_ROUNDABOUT, 0, 0, null, 1000);
        if (!Arrays.equals(enterLht, new int[] {192}) || !Arrays.equals(enterRht, new int[] {64})) {
            throw new IllegalStateException("ENTER_ROUNDABOUT fixed side streets failed");
        }

        /* Distance bar: the HUD draws bargraph / 200 as the distance still to
         * go. The car's own navigation shows it from 200 m, full, and empties it
         * toward the turn (A6 C7.5, #215): remaining metres, hidden above 200.
         * On motorway turn-offs it starts at 300 m, so off-ramps and keep
         * left/right scale 300 m to the full bar: metres * 2 / 3. */
        int[][] bars = {
            {ManeuverMapper.MT_LEFT_TURN, 150, 150},
            {ManeuverMapper.MT_LEFT_TURN, 200, 200},
            {ManeuverMapper.MT_LEFT_TURN, 201, -1},
            {ManeuverMapper.MT_LEFT_TURN, 250, -1},
            {ManeuverMapper.MT_LEFT_TURN, 450, -1},
            {ManeuverMapper.MT_LEFT_TURN, 1, 1},
            {ManeuverMapper.MT_LEFT_TURN, 0, 0},
            {ManeuverMapper.MT_SLIGHT_RIGHT_TURN, 250, -1},
            {ManeuverMapper.MT_OFF_RAMP, 120, 80},
            {ManeuverMapper.MT_HIGHWAY_OFF_RAMP_RIGHT, 800, -1},
            {ManeuverMapper.MT_HIGHWAY_OFF_RAMP_RIGHT, 301, -1},
            {ManeuverMapper.MT_HIGHWAY_OFF_RAMP_RIGHT, 300, 200},
            {ManeuverMapper.MT_HIGHWAY_OFF_RAMP_RIGHT, 150, 100},
            {ManeuverMapper.MT_HIGHWAY_OFF_RAMP_RIGHT, 0, 0},
            {ManeuverMapper.MT_HIGHWAY_OFF_RAMP_LEFT, 250, 166},
            {ManeuverMapper.MT_KEEP_RIGHT, 300, 200},
            {ManeuverMapper.MT_KEEP_LEFT, 240, 160},
            {ManeuverMapper.MT_KEEP_LEFT, 301, -1},
            {ManeuverMapper.MT_FOLLOW_ROAD, 100, -1},
            {ManeuverMapper.MT_NOT_SET, 100, -1},
            /* Google Maps sends "start route" at 0 m when a route starts and
             * after each reroute, sometimes for minutes: not a turn, no bar. */
            {ManeuverMapper.MT_START_ROUTE, 0, -1},
            {ManeuverMapper.MT_START_ROUTE, 150, -1},
            {ManeuverMapper.MT_START_ROUTE_WITH_U_TURN, 150, 150},
        };
        for (int i = 0; i < bars.length; i++) {
            int got = ManeuverMapper.computeBargraph(bars[i][0], bars[i][1], true);
            if (got != bars[i][2]) {
                throw new IllegalStateException("Bargraph mt=" + bars[i][0] + " dist=" + bars[i][1]
                        + " expected " + bars[i][2] + ", got " + got);
            }
        }
        if (ManeuverMapper.computeBargraph(ManeuverMapper.MT_LEFT_TURN, 100, false) != -1
                || ManeuverMapper.computeBargraph(ManeuverMapper.MT_LEFT_TURN, -5, true) != -1) {
            throw new IllegalStateException("Bargraph shown without a distance");
        }
        System.out.println("RGD_JAVA_MAPPER_OK");

    }
}
EOF
javac -cp "$JAR" -d "$T" "$T/TestMapper.java"
java -cp "$JAR:$T" TestMapper

# 2. Deterministic GfxKeep StockBridge, re-assert, reroute hold, end=1, and auto-fallback test
mkdir -p "$T/stockfakes" "$T/rgdrun"
cat > "$T/stockfakes/State.java" <<'EOF'
package de.audi.tghu.navi.app;
import de.audi.atip.hmi.event.EventDispatcher;
import org.dsi.ifc.komoview.RouteInfoElement;

public final class State {
    public static boolean checkDispatch;
    public static int offHmiWrites;
    public static void hudWrite() {
        if (checkDispatch && !EventDispatcher.INSTANCE.isDispatchThread()) offHmiWrites++;
    }

    public static int view = 2;
    public static boolean simulateConfirmFrame5 = true;
    public static int frame5Req = 0;
    public static int activeNaviFrame = 6;
    public static int rgActiveCalls = 0;
    public static boolean lastRgActiveArg = false;
    public static short[] lastStockRgi;
    public static String lastCurrentStreet = "";
    public static String lastTurnStreet = "";
    public static int refreshDistCalls = 0;
    public static int displayedManeuverDistance = -1;
    public static int refreshTravelCalls = 0;
    public static int lastDestDist = -1;
    public static long lastRttMs = -1L;
    public static boolean lastRttValid = false;
    public static int travelFlushCalls = 0;
    public static int directManeuverCalls = 0;
    public static String lastDirectCell1 = "";
    public static int directFrame5Req = -1;
    public static RouteInfoElement[] lastKomo;
}
EOF

cat > "$T/stockfakes/Navigation.java" <<'EOF'
package de.audi.tghu.navi.app;
import de.audi.atip.base.IFrameworkAccess;
import de.audi.tghu.navi.app.cluster.ClusterService;
import de.audi.tghu.navi.app.cluster.GfxStreamController;
import org.dsi.ifc.komoview.RouteInfoElement;

public final class Navigation {
    private static final Navigation INSTANCE = new Navigation();
    private static final IFrameworkAccess FW = new IFrameworkAccess();
    private final ClusterService cs = new ClusterService();
    private final GfxStreamController gsc = new GfxStreamController();
    public static Navigation getInstance() { return INSTANCE; }
    public static IFrameworkAccess getFramework() { return FW; }
    public ClusterService getClusterService() { return cs; }
    public GfxStreamController getGfxStreamController() { return gsc; }
    private final MapInterface mapInterface = new MapInterface();
    public MapInterface getMapInterface() { return mapInterface; }
    public static final class MapInterface {
        private final Map map = new Map();
        public Map getMap() { return map; }
    }
    public static final class Map {
        private final RouteInfo route = new RouteInfo();
        public RouteInfo getRouteInfo() { return route; }
    }
    public static final class RouteInfo {
        private static final Object KOMO_MONITOR = new Object();
        private RouteInfoElement mCurrentRouteInfoElement;
        private RouteInfoElement mClosestTurnListElement;
        public void setNativeRoute(String current, String turn) {
            synchronized (KOMO_MONITOR) {
                mCurrentRouteInfoElement = new RouteInfoElement();
                mCurrentRouteInfoElement.turnToStreet = current;
                mClosestTurnListElement = new RouteInfoElement();
                mClosestTurnListElement.turnToStreet = turn;
            }
        }
        private RouteInfoElement cloneRouteInfoElement(RouteInfoElement e) {
            if (!Thread.holdsLock(KOMO_MONITOR)) throw new IllegalStateException("OEM KOMO monitor not held");
            if (e == null) return null;
            RouteInfoElement copy = new RouteInfoElement();
            copy.turnToStreet = e.turnToStreet;
            return copy;
        }
    }
}
EOF

cat > "$T/stockfakes/IFrameworkAccess.java" <<'EOF'
package de.audi.atip.base;
import de.audi.atip.hmi.HMIService;
import de.audi.atip.sysapp.ISysApp;
public class IFrameworkAccess {
    private final ISysApp sys = new ISysApp();
    private final HMIService hmi = new HMIService();
    public ISysApp getSysApp() { return sys; }
    public HMIService getHMIService() { return hmi; }
}
EOF

cat > "$T/stockfakes/HMIService.java" <<'EOF'
package de.audi.atip.hmi;
import de.audi.atip.hmi.event.EventDispatcher;
public class HMIService {
    public EventDispatcher getEventDispatcher() { return EventDispatcher.INSTANCE; }
}
EOF

cat > "$T/stockfakes/ATIPEvent.java" <<'EOF'
package de.audi.atip.hmi.event;
public abstract class ATIPEvent {
    public abstract void dispatch();
}
EOF

cat > "$T/stockfakes/RunnableEvent.java" <<'EOF'
package de.audi.atip.hmi.event;
public class RunnableEvent extends ATIPEvent {
    private final Runnable job;
    public RunnableEvent(Runnable job) { this.job = job; }
    public void dispatch() { job.run(); }
}
EOF

cat > "$T/stockfakes/EventDispatcher.java" <<'EOF'
package de.audi.atip.hmi.event;
import java.util.ArrayDeque;
public final class EventDispatcher {
    public static final EventDispatcher INSTANCE = new EventDispatcher();
    public boolean reject;
    private final ArrayDeque<ATIPEvent> queue = new ArrayDeque<>();
    private Thread dispatchThread;

    public void postEvent(ATIPEvent event) {
        if (reject) throw new IllegalStateException("Dispatcher unavailable");
        queue.add(event);
    }
    public boolean isDispatchThread() { return Thread.currentThread() == dispatchThread; }
    public int queued() { return queue.size(); }
    public void drain() throws InterruptedException {
        dispatchThread = new Thread(() -> {
            while (!queue.isEmpty()) queue.remove().dispatch();
        }, "Fake stock HMI dispatcher");
        dispatchThread.start();
        dispatchThread.join();
    }
}
EOF

cat > "$T/stockfakes/ISysApp.java" <<'EOF'
package de.audi.atip.sysapp;
import de.audi.atip.hmi.modelaccess.ChoiceModelApp;
public class ISysApp {
    private final ChoiceModelApp m = new ChoiceModelApp();
    public ChoiceModelApp getChoiceModelApp(int id) { return m; }
}
EOF

cat > "$T/stockfakes/ChoiceModelApp.java" <<'EOF'
package de.audi.atip.hmi.modelaccess;
import de.audi.tghu.navi.app.State;
public class ChoiceModelApp {
    public int getValue() { return State.view; }
    public void setValue(int v) { State.hudWrite(); State.view = v; }
}
EOF

cat > "$T/stockfakes/ModelGroup.java" <<'EOF'
package de.audi.atip.hmi.model;
import de.audi.tghu.navi.app.State;
public class ModelGroup {
    public void flush() { State.hudWrite(); State.travelFlushCalls++; }
}
EOF

cat > "$T/stockfakes/Distance.java" <<'EOF'
package de.audi.atip.metrics;
import de.audi.tghu.navi.app.State;
public class Distance {
    private float km;
    public void setValue(float v) { State.hudWrite(); km = v; }
    public String formatByMode(int mode) {
        int m = Math.round(km * 1000.0f);
        return m >= 1000 ? ((m / 100) / 10.0f) + " km" : (m + " m");
    }
}
EOF

cat > "$T/stockfakes/DistanceToNextManeuver.java" <<'EOF'
package org.dsi.ifc.navigation;
public class DistanceToNextManeuver {
    public boolean showDistance;
    public int distance;
    public boolean showBargraph;
    public int bargraph;
    public DistanceToNextManeuver(boolean sd, int d, boolean sb, int b) {
        showDistance = sd; distance = d; showBargraph = sb; bargraph = b;
    }
}
EOF

cat > "$T/stockfakes/DSIResponseContainer.java" <<'EOF'
package de.audi.tghu.navi.app.command;
import de.audi.tghu.navi.app.State;
import org.dsi.ifc.navigation.DistanceToNextManeuver;
public class DSIResponseContainer {
    private static final DSIResponseContainer INST = new DSIResponseContainer();
    public DistanceToNextManeuver lastDtnm;
    public boolean nativeRouteActive;
    public short[] nativeRgi;
    public static DSIResponseContainer getInstance() { return INST; }
    public synchronized void setDistanceToNextManeuver(DistanceToNextManeuver d) { State.hudWrite(); lastDtnm = d; }
    public synchronized DistanceToNextManeuver getDistanceToNextManeuver() { return lastDtnm; }
    public boolean isRgActive() { return nativeRouteActive; }
    public short[] getRGIString() { return nativeRgi; }
}
EOF

cat > "$T/stockfakes/ManeuverElement.java" <<'EOF'
package org.dsi.ifc.komoview;
public class ManeuverElement {
    public int element;
    public short direction;
    public int attribute;
}
EOF

cat > "$T/stockfakes/RouteInfoElement.java" <<'EOF'
package org.dsi.ifc.komoview;
public class RouteInfoElement {
    public String distanceToElement;
    public String estimatedTimeToElement;
    public String distanceToManeuver;
    public String estimatedTimeToManeuver;
    public int routeInfoElementType;
    public ManeuverElement[] maneuverDescriptor;
    public String turnToStreet;
    public String exitNumber;
}
EOF

cat > "$T/stockfakes/DSIKOMOView.java" <<'EOF'
package org.dsi.ifc.komoview;
public interface DSIKOMOView {
    void setRouteInfo(RouteInfoElement[] arr);
}
EOF

cat > "$T/stockfakes/CombiFrameStatusHandler.java" <<'EOF'
package de.audi.tghu.combi.ddp2;
import de.audi.tghu.navi.app.State;
public class CombiFrameStatusHandler {
    public int getFrameStatusRequest(int id) { return id == 5 ? State.frame5Req : 18; }
    public int getActiveNaviFrameID() { return State.activeNaviFrame; }
    public void setActiveNaviFrame(int id) { State.hudWrite(); State.activeNaviFrame = id; }
    public void resetFrameStatus(int id) { State.hudWrite(); if (id == 5) State.frame5Req = -1; }
    public void updateFrame(int app, int id, int req) {
        State.hudWrite();
        if (id == 5) {
            State.frame5Req = req;
            State.directFrame5Req = req;
        }
    }
}
EOF

cat > "$T/stockfakes/CombiCommandQueue.java" <<'EOF'
package de.audi.tghu.combi.ddp2;
import de.audi.tghu.navi.app.State;
public class CombiCommandQueue {
    private final DsiCtrl ctrl = new DsiCtrl();
    public DsiCtrl getDSIController() { return ctrl; }
    public static class DsiCtrl {
        public void applicationNaviUpdate(int a, int b) { State.hudWrite(); }
        public void setManeuver(int frame, short[] rgi, boolean flag) { State.hudWrite(); State.directManeuverCalls++; }
        public void updateText(int frame, short cell, String txt, short a, boolean b) {
            State.hudWrite();
            if (frame == 5 && cell == 1) State.lastDirectCell1 = txt;
        }
        public void setDistanceBar(int frame, short bar, boolean hide, boolean b) { State.hudWrite(); }
    }
}
EOF

cat > "$T/stockfakes/CombiAppConnector.java" <<'EOF'
package de.audi.tghu.combi.ddp2.fw;
import de.audi.tghu.combi.ddp2.CombiCommandQueue;
import de.audi.tghu.combi.ddp2.CombiFrameStatusHandler;
public class CombiAppConnector {
    private final CombiCommandQueue commandQueue = new CombiCommandQueue();
    private final CombiFrameStatusHandler frameStatusHandler = new CombiFrameStatusHandler();
}
EOF

cat > "$T/stockfakes/GfxStreamController.java" <<'EOF'
package de.audi.tghu.navi.app.cluster;
import de.audi.tghu.navi.app.State;
public class GfxStreamController {
    public void switchViewMode(int v) { State.hudWrite(); State.view = v; }
    public String printGfxStreamStatus() { return "currentViewMode = MAP"; }
}
EOF

cat > "$T/stockfakes/ClusterService.java" <<'EOF'
package de.audi.tghu.navi.app.cluster;
import de.audi.atip.hmi.model.ModelGroup;
import de.audi.atip.metrics.Distance;
import de.audi.tghu.combi.ddp2.fw.CombiAppConnector;
import de.audi.tghu.navi.app.State;
import de.audi.tghu.navi.app.command.DSIResponseContainer;
import org.dsi.ifc.komoview.DSIKOMOView;
import org.dsi.ifc.komoview.RouteInfoElement;
import org.dsi.ifc.navigation.DistanceToNextManeuver;

public final class ClusterService {
    private boolean rgActive = false;
    private boolean rgiDataValid = false;
    private String lastCurrentStreet = "";
    private String lastTurnToStreet = "";
    private final ModelGroup travelParametersGroup = new ModelGroup();
    private final Distance distanceToManeuver = new Distance();
    private final Distance distanceToDestination = new Distance();
    private final CombiAppConnector combiService = new CombiAppConnector();
    private final DSIKOMOManager komoManager = new DSIKOMOManager();

    public static class DSIKOMOManager {
        private final DSIKOMOView view = arr -> { State.hudWrite(); State.lastKomo = arr; };
        public DSIKOMOView getDSIKOMOView() { return view; }
    }

    public void mostAvailable(boolean f) { State.hudWrite(); }
    public void updateRgActive(boolean flag) {
        State.hudWrite();
        this.rgActive = flag;
        State.rgActiveCalls++;
        State.lastRgActiveArg = flag;
        if (flag && State.simulateConfirmFrame5) {
            State.frame5Req = 1;
        } else if (!flag) {
            State.frame5Req = 0;
        }
    }
    public void updateCurrentStreet(String s) { State.hudWrite(); lastCurrentStreet = s; State.lastCurrentStreet = s; }
    public void updateTurnToStreet(String s, boolean flag) { State.hudWrite(); lastTurnToStreet = s; State.lastTurnStreet = s; }
    public void updateRGIString(short[] rgi) {
        State.hudWrite();
        this.rgiDataValid = rgi != null && rgi.length > 0;
        State.lastStockRgi = rgi;
    }
    public void refreshDistanceToNextManeuver() {
        State.hudWrite();
        State.refreshDistCalls++;
        DistanceToNextManeuver d = DSIResponseContainer.getInstance().getDistanceToNextManeuver();
        State.displayedManeuverDistance = d == null ? -1 : d.distance;
    }
    public void refreshTravelParameters() { State.hudWrite(); State.refreshTravelCalls++; }
    public void setRouteInfo(RouteInfoElement[] arr) { komoManager.getDSIKOMOView().setRouteInfo(arr); }
    private void updateDistanceToDestination(int m) { State.hudWrite(); State.lastDestDist = m; }
    private void updateRemainingTravelTime(boolean valid, long ms) {
        State.hudWrite();
        State.lastRttValid = valid;
        State.lastRttMs = ms;
    }
    private void setDefaultValues() {}
}
EOF

javac -nowarn -d "$T/stockfakes" $(find "$T/stockfakes" -name '*.java')

cat > "$T/rgdrun/RunRgdTest.java" <<'EOF'
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

public class RunRgdTest {
    static void require(boolean good, String message) {
        if (!good) throw new IllegalStateException(message);
    }

    static void writeFile(String path, String content) throws Exception {
        FileOutputStream o = new FileOutputStream(path);
        o.write(content.getBytes("UTF-8"));
        o.close();
    }

    static String readLog() throws Exception {
        File f = new File("/tmp/clustermap-gfxstate.log");
        if (!f.exists()) return "";
        byte[] b = new byte[(int) f.length()];
        FileInputStream in = new FileInputStream(f);
        int n = in.read(b);
        in.close();
        return n > 0 ? new String(b, 0, n, "UTF-8") : "";
    }

    public static void main(String[] args) throws Exception {
        URLClassLoader stock = new URLClassLoader(
                new URL[] {new File(args[0]).toURI().toURL()},
                RunRgdTest.class.getClassLoader().getParent());
        URLClassLoader jar = new URLClassLoader(
                new URL[] {new File(args[1]).toURI().toURL()}, stock) {
            protected Class loadClass(String n, boolean r) throws ClassNotFoundException {
                Class c = findLoadedClass(n);
                if (c == null && (n.startsWith("local.") || n.endsWith(".UpdateGfxState"))) {
                    c = findClass(n);
                }
                return c != null ? c : super.loadClass(n, r);
            }
        };

        Class stateCls = stock.loadClass("de.audi.tghu.navi.app.State");
        Class navCls = stock.loadClass("de.audi.tghu.navi.app.Navigation");
        Object cs = navCls.getMethod("getClusterService", new Class[0])
                .invoke(navCls.getMethod("getInstance", new Class[0]).invoke(null, new Object[0]), new Object[0]);
        Field csRgField = cs.getClass().getDeclaredField("rgActive");
        csRgField.setAccessible(true);

        Class gkCls = jar.loadClass("local.clustermap.GfxKeep");
        Constructor gkCtor = gkCls.getDeclaredConstructor(new Class[0]);
        gkCtor.setAccessible(true);
        Object gk = gkCtor.newInstance(new Object[0]);
        Method stepRgd = gkCls.getDeclaredMethod("stepRgd", new Class[] {Long.TYPE, Boolean.TYPE});
        stepRgd.setAccessible(true);

        new FileOutputStream("/tmp/carplay_cluster.pid").close();
        writeFile("/tmp/mibr-carplay111.state", "streaming\n");

        /* 0. Off by default: without GAL_NAV_RGD_STATE=1 in gal_dualscreen.conf
         *    a complete active state file is left alone. */
        String offState =
                "seq=11\nactive=1\nroute_state=1\nmaneuver_type=2\ndist_m=150\ndist_present=1\nend=11\n";
        writeFile("/tmp/clustermap-rgd.state", offState);
        stepRgd.invoke(gk, new Object[] {new Long(1000L), Boolean.FALSE});
        if (stateCls.getField("rgActiveCalls").getInt(null) != 0) {
            throw new IllegalStateException("Reader acted without GAL_NAV_RGD_STATE=1");
        }
        writeFile("/tmp/gal_dualscreen.conf", "#GAL_NAV_RGD_STATE=1\nGAL_NAV_RGD_STATE=0\n");
        stepRgd.invoke(gk, new Object[] {new Long(12000L - 1000L), Boolean.FALSE});
        if (stateCls.getField("rgActiveCalls").getInt(null) != 0) {
            throw new IllegalStateException("Reader acted with GAL_NAV_RGD_STATE=0");
        }
        /* The shipped config is about 40 KB of comments, and an installed one
         * has its settings near the end: the whole file must be read. */
        StringBuffer bigConf = new StringBuffer(48000);
        while (bigConf.length() < 40000) {
            bigConf.append("# a comment line of the kind gal_dualscreen.conf is mostly made of\n");
        }
        bigConf.append("GAL_NAV_RGD_STATE=1\n");
        writeFile("/tmp/gal_dualscreen.conf", bigConf.toString());
        Method refreshCfg = gkCls.getDeclaredMethod("refreshRgdConfig", new Class[] {Long.TYPE, Boolean.TYPE});
        refreshCfg.setAccessible(true);
        refreshCfg.invoke(gk, new Object[] {new Long(12000L), Boolean.TRUE});
        Field cfgOn = gkCls.getDeclaredField("cfgRgdEnabled");
        cfgOn.setAccessible(true);
        if (!cfgOn.getBoolean(gk)) {
            throw new IllegalStateException("GAL_NAV_RGD_STATE=1 after 40 KB of comments was not read");
        }
        Field cfgRead = gkCls.getDeclaredField("lastConfigReadMs");
        cfgRead.setAccessible(true);
        cfgRead.setLong(gk, 0L);

        /* 1. Torn-file & incomplete-write cases:
         *    - empty file
         *    - valid file cut at EVERY byte 0 .. len-1 (including missing final '\n')
         *    - old start + new end (seq=12, end=13) */
        String complete12 =
                "seq=12\nactive=1\nroute_state=1\nprev_route_state=0\nsource_support=1\n" +
                "maneuver_type=2\nturn_angle=90\nangle_present=1\njunction_type=0\njunction_angles=-90\n" +
                "driving_side=1\ndist_m=250\ndist_present=1\nstep_dist_m=300\nstep_dist_present=1\n" +
                "dest_dist_m=3200\ndest_dist_present=1\nrem_sec=420\nrem_present=1\n" +
                "current_road=Pitt Street\nturn_road=George Street\nexit_info=\ndest_name=Home\nsource_name=Apple Maps\nend=12\n";
        for (int cut = 0; cut < complete12.length(); cut++) {
            writeFile("/tmp/clustermap-rgd.state", complete12.substring(0, cut));
            stepRgd.invoke(gk, new Object[] {new Long(10000L + cut), Boolean.FALSE});
            if (stateCls.getField("rgActiveCalls").getInt(null) != 0) {
                throw new IllegalStateException("Truncated state file accepted at cut=" + cut + " of " + complete12.length());
            }
        }
        writeFile("/tmp/clustermap-rgd.state", complete12.replace("end=12\n", "end=13\n"));
        stepRgd.invoke(gk, new Object[] {new Long(10450L), Boolean.FALSE});
        if (stateCls.getField("rgActiveCalls").getInt(null) != 0) {
            throw new IllegalStateException("Torn state file (seq=12, end=13) was not ignored");
        }
        writeFile("/tmp/clustermap-rgd.state", complete12 + "dist_m=40\ndist_present=1\nend=11\n");
        stepRgd.invoke(gk, new Object[] {new Long(10460L), Boolean.FALSE});
        if (stateCls.getField("rgActiveCalls").getInt(null) != 0) {
            throw new IllegalStateException("State file with end=<seq> not on the last line was accepted");
        }

        /* 2. Complete active state -> StockBridge path */
        String activeRightTurn = complete12;
        writeFile("/tmp/clustermap-rgd.state", activeRightTurn);
        stepRgd.invoke(gk, new Object[] {new Long(10500L), Boolean.FALSE});

        if (stateCls.getField("rgActiveCalls").getInt(null) != 1 || !stateCls.getField("lastRgActiveArg").getBoolean(null)) {
            throw new IllegalStateException("Stock path did not call ClusterService.updateRgActive(true)");
        }
        short[] gotRgi = (short[]) stateCls.getField("lastStockRgi").get(null);
        if (!Arrays.equals(gotRgi, new short[] {13, 192, -1, 64})) {
            throw new IllegalStateException("Stock RGI mismatch: " + Arrays.toString(gotRgi));
        }
        if (!"George Street".equals(stateCls.getField("lastTurnStreet").get(null))
                || !"Pitt Street".equals(stateCls.getField("lastCurrentStreet").get(null))) {
            throw new IllegalStateException("Stock street names not updated");
        }
        if (stateCls.getField("refreshDistCalls").getInt(null) != 1
                || stateCls.getField("lastDestDist").getInt(null) != 3200
                || stateCls.getField("lastRttMs").getLong(null) != 420000L
                || stateCls.getField("travelFlushCalls").getInt(null) != 1) {
            throw new IllegalStateException("Stock distance/travel parameters not updated");
        }
        if (stateCls.getField("directManeuverCalls").getInt(null) != 0) {
            throw new IllegalStateException("Direct DDP2 path was called while stock path succeeded");
        }
        Class drcCls = stock.loadClass("de.audi.tghu.navi.app.command.DSIResponseContainer");
        Object drc = drcCls.getMethod("getInstance", new Class[0]).invoke(null, new Object[0]);
        Object dtnm = drcCls.getField("lastDtnm").get(drc);
        if (dtnm.getClass().getField("showBargraph").getBoolean(dtnm)
                || dtnm.getClass().getField("distance").getInt(dtnm) != 250) {
            throw new IllegalStateException("Bar shown at 250 m");
        }
        writeFile("/tmp/clustermap-rgd.state",
                complete12.replace("seq=12", "seq=120").replace("end=12", "end=120").replace("dist_m=250", "dist_m=150"));
        stepRgd.invoke(gk, new Object[] {new Long(10600L), Boolean.FALSE});
        dtnm = drcCls.getField("lastDtnm").get(drc);
        if (!dtnm.getClass().getField("showBargraph").getBoolean(dtnm)
                || dtnm.getClass().getField("bargraph").getInt(dtnm) != 150) {
            throw new IllegalStateException("Bar at 150 m expected 150, got "
                    + dtnm.getClass().getField("bargraph").getInt(dtnm));
        }

        /* 3. Native nav clears ClusterService.rgActive -> GfxKeep re-asserts it */
        csRgField.setBoolean(cs, false);
        stepRgd.invoke(gk, new Object[] {new Long(11000L), Boolean.FALSE});
        if (!csRgField.getBoolean(cs) || stateCls.getField("rgActiveCalls").getInt(null) != 2) {
            throw new IllegalStateException("GfxKeep failed to re-assert ClusterService.rgActive");
        }

        /* 4. Reroute hold: route_state 5 -> 0 must hold well past 800 ms without stopping */
        writeFile("/tmp/clustermap-rgd.state",
                "seq=13\nactive=1\nroute_state=5\nprev_route_state=1\nsource_support=1\nmaneuver_type=-1\nend=13\n");
        stepRgd.invoke(gk, new Object[] {new Long(12000L), Boolean.FALSE});
        writeFile("/tmp/clustermap-rgd.state",
                "seq=14\nactive=0\nroute_state=0\nprev_route_state=5\nsource_support=1\nend=14\n");
        stepRgd.invoke(gk, new Object[] {new Long(12500L), Boolean.FALSE});
        stepRgd.invoke(gk, new Object[] {new Long(17500L), Boolean.FALSE}); /* +5000 ms later */
        if (!csRgField.getBoolean(cs) || !stateCls.getField("lastRgActiveArg").getBoolean(null)) {
            throw new IllegalStateException("Reroute hold failed: HUD cleared during route_state=0 after 5");
        }
        /* Resume active route */
        writeFile("/tmp/clustermap-rgd.state", activeRightTurn.replace("seq=12", "seq=15").replace("end=12", "end=15"));
        stepRgd.invoke(gk, new Object[] {new Long(18000L), Boolean.FALSE});

        /* 5. Normal route_state=0 (prev=1): held at +400 ms, cleared after >=800 ms */
        writeFile("/tmp/clustermap-rgd.state",
                "seq=16\nactive=0\nroute_state=0\nprev_route_state=1\nsource_support=1\nend=16\n");
        stepRgd.invoke(gk, new Object[] {new Long(19000L), Boolean.FALSE});
        stepRgd.invoke(gk, new Object[] {new Long(19400L), Boolean.FALSE});
        if (!csRgField.getBoolean(cs)) {
            throw new IllegalStateException("800ms zero grace cleared too early at 400ms");
        }
        stepRgd.invoke(gk, new Object[] {new Long(19900L), Boolean.FALSE});
        if (csRgField.getBoolean(cs) || stateCls.getField("lastRgActiveArg").getBoolean(null)) {
            throw new IllegalStateException("Normal route_state=0 did not clear after 800ms grace");
        }

        /* 6. Frame 5 not taken (req5=0) for >=3000 ms: by default the reader
         *    stays on the stock path and only logs it; it writes the HUD frame
         *    itself only with CLUSTERMAP_RGD_PATH=direct. */
        stateCls.getField("simulateConfirmFrame5").setBoolean(null, false);
        stateCls.getField("frame5Req").setInt(null, 0);
        writeFile("/tmp/clustermap-rgd.state", activeRightTurn.replace("seq=12", "seq=17").replace("end=12", "end=17"));
        stepRgd.invoke(gk, new Object[] {new Long(30000L), Boolean.FALSE});
        stepRgd.invoke(gk, new Object[] {new Long(33200L), Boolean.FALSE});
        stepRgd.invoke(gk, new Object[] {new Long(36000L), Boolean.FALSE});
        if (stateCls.getField("directManeuverCalls").getInt(null) != 0) {
            throw new IllegalStateException("Wrote the HUD frame directly without CLUSTERMAP_RGD_PATH=direct");
        }
        if (readLog().indexOf("RGD stock path: Frame 5 not active after") < 0) {
            throw new IllegalStateException("Frame 5 not taken, but not logged:\n" + readLog());
        }

        /* End Step 6 session, then the same drive with CLUSTERMAP_RGD_PATH=direct */
        new File("/tmp/clustermap-rgd.state").delete();
        stepRgd.invoke(gk, new Object[] {new Long(37000L), Boolean.FALSE});
        writeFile("/tmp/gal_dualscreen.conf", "GAL_NAV_RGD_STATE=1\nCLUSTERMAP_RGD_PATH=direct\n");
        refreshCfg.invoke(gk, new Object[] {new Long(38000L), Boolean.TRUE});
        writeFile("/tmp/clustermap-rgd.state", activeRightTurn.replace("seq=12", "seq=19").replace("end=12", "end=19"));
        stepRgd.invoke(gk, new Object[] {new Long(38000L), Boolean.FALSE});
        stepRgd.invoke(gk, new Object[] {new Long(38500L), Boolean.FALSE});
        if (stateCls.getField("directManeuverCalls").getInt(null) == 0
                || stateCls.getField("directFrame5Req").getInt(null) != 1) {
            throw new IllegalStateException("CLUSTERMAP_RGD_PATH=direct did not write the HUD frame");
        }
        new File("/tmp/clustermap-rgd.state").delete();
        stepRgd.invoke(gk, new Object[] {new Long(39000L), Boolean.FALSE});
        writeFile("/tmp/gal_dualscreen.conf", "GAL_NAV_RGD_STATE=1\n");
        refreshCfg.invoke(gk, new Object[] {new Long(39500L), Boolean.TRUE});
        cfgRead.setLong(gk, 0L);

        /* 7. Mid-route USB cable yank + Android Auto 1-hour highway silence (no CarPlay files):
         *    While writer pid=4242 is alive in /proc, HUD stays active even 1 hour past lastModified;
         *    when pid=4242 exits on unplug, HUD clears on the next 500 ms poll. */
        new File("/tmp/carplay_cluster.pid").delete();
        new File("/tmp/mibr-carplay111.state").delete();
        stateCls.getField("simulateConfirmFrame5").setBoolean(null, true);
        Field procRootField = gkCls.getDeclaredField("procRoot");
        procRootField.setAccessible(true);
        File fakeProc = new File(args[0], "fakeproc");
        File pidEntry = new File(fakeProc, "4242");
        pidEntry.mkdirs();
        procRootField.set(null, fakeProc.getAbsolutePath());

        writeFile("/tmp/clustermap-rgd.state",
                "writer=android_auto\npid=4242\n" + activeRightTurn.replace("seq=12", "seq=18").replace("end=12", "end=18"));
        long startWall = new File("/tmp/clustermap-rgd.state").lastModified();
        stepRgd.invoke(gk, new Object[] {new Long(startWall + 500L), Boolean.FALSE});
        if (!csRgField.getBoolean(cs)) {
            throw new IllegalStateException("Route with live pid=4242 did not start");
        }
        /* +1 hour (3,600,000 ms >> RGD_STALE_MS=180,000 ms) on highway with zero rewrites */
        stepRgd.invoke(gk, new Object[] {new Long(startWall + 3600000L), Boolean.FALSE});
        if (!csRgField.getBoolean(cs)) {
            throw new IllegalStateException("HUD timed out on long highway while writer pid=4242 was still alive");
        }
        /* Simulate gal/mm-ipod PID 4242 killed on cable pull (state file untouched with active=1) */
        pidEntry.delete();
        stepRgd.invoke(gk, new Object[] {new Long(startWall + 3600500L), Boolean.FALSE}); /* +500 ms */
        if (csRgField.getBoolean(cs)) {
            throw new IllegalStateException("HUD stayed active after writer PID 4242 exited");
        }
        /* Orphaned active=1 file from dead PID must NOT re-activate HUD on subsequent polls */
        stepRgd.invoke(gk, new Object[] {new Long(startWall + 3601000L), Boolean.FALSE});
        if (csRgField.getBoolean(cs)) {
            throw new IllegalStateException("Dead PID's orphaned active=1 file re-activated HUD");
        }
        procRootField.set(null, "/proc");

        /* 8. Mid-route dio_manager supervisor exit (/tmp/carplay_cluster.pid removed) clears immediately */
        new FileOutputStream("/tmp/carplay_cluster.pid").close();
        writeFile("/tmp/mibr-carplay111.state", "streaming\n");
        writeFile("/tmp/clustermap-rgd.state", activeRightTurn.replace("seq=12", "seq=19").replace("end=12", "end=19"));
        stepRgd.invoke(gk, new Object[] {new Long(startWall + 3700000L), Boolean.FALSE});
        if (!csRgField.getBoolean(cs)) {
            throw new IllegalStateException("Route seq=19 did not start");
        }
        new File("/tmp/carplay_cluster.pid").delete();
        stepRgd.invoke(gk, new Object[] {new Long(startWall + 3700500L), Boolean.FALSE}); /* +500 ms */
        if (csRgField.getBoolean(cs)) {
            throw new IllegalStateException("HUD stayed active after carplay_cluster.pid disappeared");
        }

        /* 8b. The Android Auto writer sends no pid= (gal outlives a session, so a
         *     live gal pid would keep the last arrow after the phone is gone).
         *     With no CarPlay session, an unchanged file is kept for
         *     RGD_STALE_MS (3 min) and then cleared; the phone also goes quiet
         *     while the car stands still, and the next write brings it back. */
        new File("/tmp/mibr-carplay111.state").delete();
        writeFile("/tmp/clustermap-rgd.state",
                "writer=android_auto\n" + activeRightTurn.replace("seq=12", "seq=21").replace("end=12", "end=21"));
        long aaWall = new File("/tmp/clustermap-rgd.state").lastModified();
        stepRgd.invoke(gk, new Object[] {new Long(aaWall + 500L), Boolean.FALSE});
        stepRgd.invoke(gk, new Object[] {new Long(aaWall + 170000L), Boolean.FALSE});
        if (!csRgField.getBoolean(cs)) {
            throw new IllegalStateException("Android Auto route without pid= cleared before 3 min");
        }
        stepRgd.invoke(gk, new Object[] {new Long(aaWall + 181000L), Boolean.FALSE});
        if (csRgField.getBoolean(cs)) {
            throw new IllegalStateException("Android Auto route without pid= kept after 3 min unchanged");
        }
        writeFile("/tmp/clustermap-rgd.state",
                "writer=android_auto\n" + activeRightTurn.replace("seq=12", "seq=22").replace("end=12", "end=22"));
        long aaWall2 = new File("/tmp/clustermap-rgd.state").lastModified();
        stepRgd.invoke(gk, new Object[] {new Long(aaWall2 + 500L), Boolean.FALSE});
        if (!csRgField.getBoolean(cs)) {
            throw new IllegalStateException("Android Auto route did not come back on the next write");
        }
        writeFile("/tmp/mibr-carplay111.state", "streaming\n");

        /* 9. GAL_NAV_RGD_STATE taken out of the config: the next read clears the
         *    HUD, and an active file no longer starts it. */
        new FileOutputStream("/tmp/carplay_cluster.pid").close();
        writeFile("/tmp/clustermap-rgd.state", activeRightTurn.replace("seq=12", "seq=20").replace("end=12", "end=20"));
        stepRgd.invoke(gk, new Object[] {new Long(startWall + 3800000L), Boolean.FALSE});
        if (!csRgField.getBoolean(cs)) {
            throw new IllegalStateException("Route seq=20 did not start");
        }
        new File("/tmp/gal_dualscreen.conf").delete();
        stepRgd.invoke(gk, new Object[] {new Long(startWall + 3820000L), Boolean.FALSE});
        stepRgd.invoke(gk, new Object[] {new Long(startWall + 3820500L), Boolean.FALSE});
        if (csRgField.getBoolean(cs)) {
            throw new IllegalStateException("HUD stayed active after GAL_NAV_RGD_STATE was removed");
        }

        String logText = readLog();
        if (logText.indexOf("RGD stock re-assert") < 0
                || logText.indexOf("RGD reroute hold") < 0
                || logText.indexOf("writer pid 4242 exited") < 0
                || logText.indexOf("supervisor exited") < 0) {
            throw new IllegalStateException("Expected diagnostic log entries missing:\n" + logText);
        }

        /* 10. Run the same bridge with the private menu registered at boot. */
        File lsd = new File(args[0], "menu-lsd");
        new File(lsd, "jars").mkdirs();
        new File(lsd, ".aacluster_clustermenu_added").createNewFile();
        new File(lsd, "jars/ClusterMapMenuDraft.jar").createNewFile();
        writeFile(new File(lsd, "lsd.sh").getPath(),
                "#!/bin/sh\nBOOTCLASSPATH=\"$BOOTCLASSPATH:/eso/hmi/lsd/jars/ClusterMapMenuDraft.jar\"\n");
        Field menuRoot = gkCls.getDeclaredField("menuLsdDir");
        menuRoot.setAccessible(true);
        menuRoot.set(null, lsd.getAbsolutePath());
        Object linked = gkCtor.newInstance(new Object[0]);
        writeFile("/tmp/gal_dualscreen.conf", "GAL_NAV_RGD_STATE=1\n");

        Class dispatcherCls = stock.loadClass("de.audi.atip.hmi.event.EventDispatcher");
        Object dispatcher = dispatcherCls.getField("INSTANCE").get(null);
        Method queued = dispatcherCls.getMethod("queued");
        Method drain = dispatcherCls.getMethod("drain");
        Field reject = dispatcherCls.getField("reject");
        Field stockRgi = stateCls.getField("lastStockRgi");
        Field refreshDist = stateCls.getField("refreshDistCalls");
        Field directCalls = stateCls.getField("directManeuverCalls");
        Field displayedDistance = stateCls.getField("displayedManeuverDistance");
        Field nativeDtnm = drcCls.getField("lastDtnm");
        Object mapInterface = navCls.getMethod("getMapInterface").invoke(navCls.getMethod("getInstance").invoke(null));
        Object map = mapInterface.getClass().getMethod("getMap").invoke(mapInterface);
        Object route = map.getClass().getMethod("getRouteInfo").invoke(map);
        Method nativeKomo = route.getClass().getMethod("setNativeRoute", String.class, String.class);

        short[] nativeRgi = new short[] {13, 64};
        Object nativeDistance = dtnm.getClass()
                .getConstructor(Boolean.TYPE, Integer.TYPE, Boolean.TYPE, Integer.TYPE)
                .newInstance(true, 760, false, 0);
        drcCls.getField("nativeRouteActive").setBoolean(drc, true);
        drcCls.getField("nativeRgi").set(drc, nativeRgi);
        nativeDtnm.set(drc, nativeDistance);
        cs.getClass().getMethod("updateRGIString", short[].class).invoke(cs, nativeRgi);
        stateCls.getField("checkDispatch").setBoolean(null, true);
        writeFile("/tmp/clustermap-rgd.state", "writer=android_auto\n" + activeRightTurn);
        long hudNow = System.currentTimeMillis();
        AtomicInteger source = new AtomicInteger('a');
        try (DatagramSocket player = new DatagramSocket(19824, InetAddress.getByName("127.0.0.1"))) {
            Thread mock = new Thread(() -> {
                try {
                    for (;;) {
                        DatagramPacket command = new DatagramPacket(new byte[2], 2);
                        player.receive(command);
                        require(command.getLength() == 1 && command.getData()[0] == 'H',
                                "HUD bridge sent a display command");
                        int value = source.get();
                        if (value != 0) player.send(new DatagramPacket(
                                new byte[] {(byte) value}, 1, command.getSocketAddress()));
                    }
                } catch (IOException e) {
                    if (!player.isClosed()) throw new IllegalStateException(e);
                }
            });
            mock.setDaemon(true);
            mock.start();

            reject.setBoolean(dispatcher, true);
            stepRgd.invoke(linked, hudNow, false);
            require((Integer) queued.invoke(dispatcher) == 0 && stockRgi.get(null) == nativeRgi,
                    "A failed post ran phone guidance inline");
            reject.setBoolean(dispatcher, false);
            stepRgd.invoke(linked, hudNow + 100L, false);
            require((Integer) queued.invoke(dispatcher) == 1 && stockRgi.get(null) == nativeRgi,
                    "Confirmation should queue the update without touching OEM guidance");
            source.set('-');
            stepRgd.invoke(linked, hudNow + 500L, false);
            drain.invoke(dispatcher);
            require(stockRgi.get(null) == nativeRgi && stateCls.getField("refreshTravelCalls").getInt(null) == 0,
                    "A phone start superseded before dispatch changed the untouched native route");

            source.set('a');
            stepRgd.invoke(linked, hudNow + 1000L, false);
            writeFile("/tmp/clustermap-rgd.state", "writer=android_auto\n" + activeRightTurn
                    .replace("seq=12", "seq=13").replace("end=12", "end=13").replace("dist_m=250", "dist_m=150"));
            int beforeAA = refreshDist.getInt(null);
            stepRgd.invoke(linked, hudNow + 1500L, false);
            require((Integer) queued.invoke(dispatcher) == 1 && refreshDist.getInt(null) == beforeAA,
                    "Multiple polls should coalesce without writing before HMI dispatch");
            drain.invoke(dispatcher);
            require(Arrays.equals(gotRgi, (short[]) stockRgi.get(null)) &&
                    displayedDistance.getInt(null) == 150 && refreshDist.getInt(null) == beforeAA + 1,
                    "Confirmed AA did not apply only the newest queued route data");
            require(nativeDtnm.get(drc) == nativeDistance, "AA overwrote the OEM distance cache");

            writeFile("/tmp/clustermap-rgd.state", "writer=android_auto\n" + activeRightTurn
                    .replace("dist_m=250", "dist_m=90").replace("current_road=Pitt Street", "current_road=Late phone street"));
            stepRgd.invoke(linked, hudNow + 2000L, false);
            source.set('-');
            stepRgd.invoke(linked, hudNow + 2500L, false);
            require(displayedDistance.getInt(null) == 150 && (Integer) queued.invoke(dispatcher) == 1,
                    "Handback ran inline or posted a second event");

            // OEM produced a fresh maneuver after the worker observed Audi.
            short[] newNativeRgi = new short[] {19, 64};
            Object newNativeDistance = dtnm.getClass()
                    .getConstructor(Boolean.TYPE, Integer.TYPE, Boolean.TYPE, Integer.TYPE)
                    .newInstance(true, 810, false, 0);
            drcCls.getField("nativeRgi").set(drc, newNativeRgi);
            nativeDtnm.set(drc, newNativeDistance);
            // A native update may even reuse the phone's spelling. Preserve the fresh value.
            Field cachedCurrentStreet = cs.getClass().getDeclaredField("lastCurrentStreet");
            cachedCurrentStreet.setAccessible(true);
            String nativeStreet = new String("Pitt Street");
            cachedCurrentStreet.set(cs, nativeStreet);
            stateCls.getField("lastCurrentStreet").set(null, nativeStreet);
            nativeKomo.invoke(route, "Native destination fixture", "Native turn fixture");
            drain.invoke(dispatcher);
            stepRgd.invoke(linked, hudNow + 3000L, false);
            Object[] lastKomo = (Object[]) stateCls.getField("lastKomo").get(null);
            require(stockRgi.get(null) == newNativeRgi && displayedDistance.getInt(null) == 810 &&
                    nativeDtnm.get(drc) == newNativeDistance && refreshDist.getInt(null) == beforeAA + 2 &&
                    stateCls.getField("refreshTravelCalls").getInt(null) == 1 &&
                    nativeStreet == stateCls.getField("lastCurrentStreet").get(null) &&
                    "".equals(stateCls.getField("lastTurnStreet").get(null)) &&
                    stateCls.getField("lastRgActiveArg").getBoolean(null) && (Integer) queued.invoke(dispatcher) == 0,
                    "Handback lost fresh native guidance or replayed the queued phone data");
            require(lastKomo.length == 2 &&
                    "Native destination fixture".equals(lastKomo[0].getClass().getField("turnToStreet").get(lastKomo[0])) &&
                    "Native turn fixture".equals(lastKomo[1].getClass().getField("turnToStreet").get(lastKomo[1])),
                    "Handback did not replay the stock KOMO route");

            source.set('c');
            stepRgd.invoke(linked, hudNow + 3500L, false);
            require((Integer) queued.invoke(dispatcher) == 0 && stockRgi.get(null) == newNativeRgi,
                    "CarPlay accepted Android Auto guidance");

            pidEntry.mkdirs();
            procRootField.set(null, fakeProc.getAbsolutePath());
            writeFile("/tmp/clustermap-rgd.state", "pid=4242\n" + activeRightTurn);
            writeFile("/tmp/gal_dualscreen.conf", "GAL_NAV_RGD_STATE=1\nCLUSTERMAP_RGD_PATH=direct\n");
            int beforeDirect = directCalls.getInt(null);
            stepRgd.invoke(linked, hudNow + 4000L, false);
            require((Integer) queued.invoke(dispatcher) == 1 && directCalls.getInt(null) == beforeDirect,
                    "Direct CarPlay guidance mutated DDP2 from the polling thread");
            drain.invoke(dispatcher);
            require(directCalls.getInt(null) == beforeDirect + 1, "Live iAP2 guidance was not dispatched");

            writeFile("/tmp/clustermap-rgd.state", "pid=4242\n" + activeRightTurn.replace("dist_m=250", "dist_m=145"));
            stepRgd.invoke(linked, hudNow + 4500L, false);
            source.set(0);
            stepRgd.invoke(linked, hudNow + 5000L, false);
            drain.invoke(dispatcher);
            require(directCalls.getInt(null) == beforeDirect + 1 && csRgField.getBoolean(cs),
                    "A short loss of readback applied a pending update or cleared the current picture");

            drcCls.getField("nativeRouteActive").setBoolean(drc, false);
            reject.setBoolean(dispatcher, true);
            stepRgd.invoke(linked, hudNow + 7500L, false);
            require(csRgField.getBoolean(cs) && (Integer) queued.invoke(dispatcher) == 0,
                    "A failed handback post cleared OEM guidance inline");
            reject.setBoolean(dispatcher, false);
            stepRgd.invoke(linked, hudNow + 8000L, false);
            require(csRgField.getBoolean(cs) && (Integer) queued.invoke(dispatcher) == 1,
                    "Handback was not retried on the stock dispatcher");
            drain.invoke(dispatcher);
            require(!csRgField.getBoolean(cs) && stateCls.getField("directFrame5Req").getInt(null) == 0,
                    "HUD kept direct phone guidance after the player stopped replying");
            require(stateCls.getField("offHmiWrites").getInt(null) == 0, "A linked OEM write bypassed the HMI");
            String hudLog = readLog();
            require(!hudLog.contains("Pitt Street") && !hudLog.contains("George Street") &&
                    !hudLog.contains("Late phone street") && !hudLog.contains("Apple Maps") &&
                    !hudLog.contains("Native destination fixture") && !hudLog.contains("Native turn fixture"),
                    "RGD diagnostics recorded route text");
        }

        System.out.println("GFXKEEP_RGD_STOCK_AND_DIRECT_OK");
        System.out.println("GFXKEEP_HUD_SOURCE_OK");
    }
}
EOF
javac -nowarn -d "$T/rgdrun" "$T/rgdrun/RunRgdTest.java"
java -cp "$T/rgdrun" RunRgdTest "$T/stockfakes" "$JAR"
