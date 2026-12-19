#!/bin/bash
# End-to-end host verification of:
#  1. carplay/iap2_rgd C library (rgd_wire, rgd_monitor, rgd_packet, rgd_state)
#     on synthetic iAP2 0x1D01 IdentificationInformation, 0x5201 RouteGuidanceUpdate
#     (including reroute 5 -> 0 -> 0 -> 1 prev_route_state preservation), and
#     0x5202 RouteGuidanceManeuverUpdate (including repeated and packed f10
#     JunctionElementAngle signed 16-bit angles).
#  2. SideStreets & ManeuverMapper: intersection & roundabout side-street rays,
#     motorway EXIT_LEFT/EXIT_RIGHT icons, keep left/right fork icon, bargraph,
#     HudTelemetry virtual dyno.
#  3. GfxKeep: the stock path (ClusterService.updateRgActive, updateRGIString,
#     refreshDistanceToNextManeuver, travelParameters), torn reads (end=<seq>
#     must be the last line), rgActive re-assertion, reroute hold, the 800 ms
#     zero-state grace, Frame 5 auto-fallback to direct DDP2, and the reader
#     staying off without GAL_NAV_RGD_STATE=1.
# Uses the unit's /tmp file names on the host, saved and put back.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
for JCAND in "${JDK8_HOME:-}" "$ROOT"/../rs7-sdcard/tools/jxe2jar/jvms/*/zulu-8.jdk/Contents/Home; do
    if [ -n "$JCAND" ] && [ -x "$JCAND/bin/javac" ]; then
        export PATH="$JCAND/bin:$PATH"
        break
    fi
done

"$ROOT/java/gfxkeep/build.sh" "$ROOT/build" >/dev/null
"$ROOT/carplay/iap2_rgd/build.sh" "$ROOT/build" >/dev/null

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

# 1. Compile and run C test for rgd_wire, rgd_packet, rgd_monitor, rgd_state
cat > "$T/test_rgd_c.c" <<'EOF'
#include <assert.h>
#include <stdio.h>
#include <string.h>
#include "rgd_wire.h"
#include "rgd_packet.h"
#include "rgd_monitor.h"
#include "rgd_state.h"

int main(void) {
    /* 1. Test rgd_identify on a minimal valid 0x1D01 frame with fields 6 and 7 */
    static const uint8_t ident_in[] = {
        0x40, 0x40, 0x00, 0x12, 0x1d, 0x01,
        0x00, 0x06, 0x00, 0x06, 0x4e, 0x09,
        0x00, 0x06, 0x00, 0x07, 0x4e, 0x0a
    };
    uint8_t ident_out[512];
    size_t out_len = rgd_identify(ident_in, sizeof(ident_in), 16, ident_out, sizeof(ident_out));
    assert(out_len > sizeof(ident_in));
    assert(ident_out[0] == 0x40 && ident_out[1] == 0x40);
    assert((((unsigned)ident_out[2] << 8) | ident_out[3]) == out_len);

    /* 2. Test rgd_state_apply with 0x5202 (left turn, -90 deg, LHT=1, step=450m,
     *    plus TWO repeated f10 JunctionElementAngle TLVs: 0 deg and +90 deg) */
    static const uint8_t msg_5202[] = {
        0x40, 0x40, 0x00, 0x4c, 0x52, 0x02,
        0x00, 0x06, 0x00, 0x00, 0x00, 0x10,             /* f0 component=16 */
        0x00, 0x06, 0x00, 0x01, 0x00, 0x01,             /* f1 index=1 */
        0x00, 0x05, 0x00, 0x03, 0x01,                   /* f3 type=1 (LEFT_TURN) */
        0x00, 0x11, 0x00, 0x04, 'G','e','o','r','g','e',' ','S','t','r','e','e','t',
        0x00, 0x08, 0x00, 0x05, 0x00, 0x00, 0x01, 0xc2, /* f5 step_dist=450 */
        0x00, 0x05, 0x00, 0x08, 0x01,                   /* f8 driving_side=1 (LHT) */
        0x00, 0x05, 0x00, 0x09, 0x00,                   /* f9 junction_type=0 */
        0x00, 0x06, 0x00, 0x0a, 0x00, 0x00,             /* f10 angle[0]=0 */
        0x00, 0x06, 0x00, 0x0a, 0x00, 0x5a,             /* f10 angle[1]=+90 */
        0x00, 0x06, 0x00, 0x0b, 0xff, 0xa6              /* f11 exit_angle=-90 */
    };
    /* Packed u16[] f10 TLV (-45, +45) for slot 2 */
    static const uint8_t msg_5202_packed[] = {
        0x40, 0x40, 0x00, 0x25, 0x52, 0x02,
        0x00, 0x06, 0x00, 0x00, 0x00, 0x10,
        0x00, 0x06, 0x00, 0x01, 0x00, 0x02,
        0x00, 0x05, 0x00, 0x03, 0x02,
        0x00, 0x08, 0x00, 0x0a, 0xff, 0xd3, 0x00, 0x2d, /* f10 packed [-45, +45] */
        0x00, 0x06, 0x00, 0x0b, 0x00, 0x5a
    };
    static const uint8_t msg_5201[] = {
        0x40, 0x40, 0x00, 0x56, 0x52, 0x01,
        0x00, 0x06, 0x00, 0x00, 0x00, 0x10,             /* f0 component=16 */
        0x00, 0x05, 0x00, 0x01, 0x01,                   /* f1 route_state=1 (ROUTE_SET) */
        0x00, 0x0f, 0x00, 0x03, 'P','i','t','t',' ','S','t','r','e','e','t',
        0x00, 0x0c, 0x00, 0x06, 0,0,0,0, 0,0,0x01,0xa4, /* f6 rem_sec=420 */
        0x00, 0x08, 0x00, 0x07, 0x00, 0x00, 0x0c, 0x80, /* f7 dest_dist=3200 */
        0x00, 0x08, 0x00, 0x0a, 0x00, 0x00, 0x00, 0x96, /* f10 dist=150 */
        0x00, 0x06, 0x00, 0x0d, 0x00, 0x01,             /* f13 order=[1] */
        0x00, 0x0f, 0x00, 0x13, 'G','o','o','g','l','e',' ','M','a','p','s',
        0x00, 0x05, 0x00, 0x14, 0x01                    /* f20 source_support=1 */
    };
    static const uint8_t msg_5201_reroute[] = {
        0x40, 0x40, 0x00, 0x11, 0x52, 0x01,
        0x00, 0x06, 0x00, 0x00, 0x00, 0x10,
        0x00, 0x05, 0x00, 0x01, 0x05
    };
    static const uint8_t msg_5201_zero[] = {
        0x40, 0x40, 0x00, 0x11, 0x52, 0x01,
        0x00, 0x06, 0x00, 0x00, 0x00, 0x10,
        0x00, 0x05, 0x00, 0x01, 0x00
    };

    struct rgd_state st;
    struct rgd_current cur;
    rgd_state_reset(&st, 16, 1, 1);
    assert(rgd_state_apply(&st, 1, 1, msg_5201, sizeof(msg_5201)) == 1);
    assert(rgd_state_apply(&st, 1, 1, msg_5202, sizeof(msg_5202)) == 1);
    assert(rgd_state_apply(&st, 1, 1, msg_5202_packed, sizeof(msg_5202_packed)) == 1);
    assert(rgd_state_current(&st, &cur) == 1);
    assert(cur.has_maneuver == 1);
    assert(cur.maneuver.type == 1);
    assert(cur.maneuver.exit_angle == -90);
    assert((cur.maneuver.present & RGD_M_JUNC_ANGLES) != 0);
    assert(cur.maneuver.junction_angle_count == 2);
    assert(cur.maneuver.junction_angles[0] == 0);
    assert(cur.maneuver.junction_angles[1] == 90);
    assert(st.slots[1].junction_angle_count == 2);
    assert(st.slots[1].junction_angles[0] == -45);
    assert(st.slots[1].junction_angles[1] == 45);
    assert(cur.maneuver.driving_side == 1);
    assert(cur.maneuver.step_distance_m == 450);
    assert(cur.distance_m == 150);
    assert(strcmp(cur.maneuver.road, "George Street") == 0);
    assert(strcmp(st.current_road, "Pitt Street") == 0);
    assert(strcmp(st.source_name, "Google Maps") == 0);

    /* 3. Verify prev_route_state across 1 -> 5 -> 0 -> 0 -> 1 */
    assert(rgd_state_apply(&st, 1, 1, msg_5201_reroute, sizeof(msg_5201_reroute)) == 1);
    assert(st.route_state == 5 && st.prev_route_state == 1);
    assert(rgd_state_apply(&st, 1, 1, msg_5201_zero, sizeof(msg_5201_zero)) == 1);
    assert(st.route_state == 0 && st.prev_route_state == 5 && st.source_support == 1);
    /* Second consecutive route_state=0 must preserve prev_route_state == 5 */
    assert(rgd_state_apply(&st, 1, 1, msg_5201_zero, sizeof(msg_5201_zero)) == 1);
    assert(st.route_state == 0 && st.prev_route_state == 5);
    /* Resume route_state=1 */
    assert(rgd_state_apply(&st, 1, 1, msg_5201, sizeof(msg_5201)) == 1);
    assert(st.route_state == 1 && st.prev_route_state == 0);
    /* Full session reset clears prev_route_state */
    rgd_state_reset(&st, 16, 2, 1);
    assert(st.route_state == 0 && st.prev_route_state == 0 && st.source_support == -1);

    printf("RGD_C_TESTS_OK\n");
    return 0;
}
EOF
clang -O2 -Wall -Wextra -Werror -I"$ROOT/carplay/iap2_rgd" \
    "$T/test_rgd_c.c" \
    "$ROOT/carplay/iap2_rgd/rgd_wire.c" \
    "$ROOT/carplay/iap2_rgd/rgd_packet.c" \
    "$ROOT/carplay/iap2_rgd/rgd_monitor.c" \
    "$ROOT/carplay/iap2_rgd/rgd_state.c" \
    -o "$T/test_rgd_c"
"$T/test_rgd_c"

# 2. Test SideStreets, ManeuverMapper, and HudTelemetry in Java
cat > "$T/TestMapper.java" <<'EOF'
import java.lang.reflect.Method;
import java.util.Arrays;
import local.clustermap.HudTelemetry;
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

        /* Test HudTelemetry InvocationHandler on synthetic DSI structs */
        HudTelemetry ht = new HudTelemetry();
        Method mOil = FakeListener.class.getMethod("updateBCOilTemperatureValue", new Class[] {FakeTemp.class, Integer.TYPE});
        Method mMid = FakeListener.class.getMethod("updateDynamicVehicleInfoMidFrequent", new Class[] {FakeMid.class, Integer.TYPE});
        Method mHigh = FakeListener.class.getMethod("updateDynamicVehicleInfoHighFrequent", new Class[] {FakeHigh.class, Integer.TYPE});

        ht.invoke(ht, mOil, new Object[] {new FakeTemp(1, 64.0f, 0), new Integer(1)});
        ht.invoke(ht, mMid, new Object[] {new FakeMid(3, 5, 52, 14.2f), new Integer(1)});
        ht.invoke(ht, mHigh, new Object[] {new FakeHigh(2200, (byte) 10, 1.1f, 0.0f, 0, 0.05f, 0.0f, (byte) 20, 0.0f), new Integer(1)});
        ht.invoke(ht, mOil, new Object[] {new FakeTemp(1, 82.0f, 0), new Integer(1)});
        ht.invoke(ht, mHigh, new Object[] {new FakeHigh(6000, (byte) 75, 2.20f, 0.0f, 0, 0.52f, 0.0f, (byte) 100, 110.0f), new Integer(1)});
        int stockHp = ht.getFusedPowerHp();
        int stockNm = ht.getFusedTorqueNm();
        if (stockHp < 540 || stockHp > 580 || stockNm < 630 || stockNm > 685) {
            throw new IllegalStateException("Stock WOT calc out of range: " + stockHp + " HP, " + stockNm + " Nm");
        }
        for (int i = 0; i < 6; i++) {
            ht.invoke(ht, mHigh, new Object[] {new FakeHigh(6000, (byte) 100, 2.65f, 412.0f, 700, 0.62f, 0.0f, (byte) 100, 130.0f), new Integer(1)});
        }
        int tunedHp = ht.getFusedPowerHp();
        int tunedNm = ht.getFusedTorqueNm();
        if (tunedHp < 640 || tunedHp > 760 || tunedNm < 750) {
            throw new IllegalStateException("Tuned WOT calc clipped or out of range: " + tunedHp + " HP, " + tunedNm + " Nm");
        }
        System.out.println("HUD_TELEMETRY_TEST_OK (stock=" + stockHp + "HP/" + stockNm + "Nm, stage2=" + tunedHp + "HP/" + tunedNm + "Nm)");
    }

    public interface FakeListener {
        void updateBCOilTemperatureValue(FakeTemp t, int valid);
        void updateDynamicVehicleInfoMidFrequent(FakeMid m, int valid);
        void updateDynamicVehicleInfoHighFrequent(FakeHigh h, int valid);
    }

    public static class FakeTemp {
        public int state;
        public float temperatureValue;
        public int temperatureUnit;
        public FakeTemp(int s, float v, int u) { state = s; temperatureValue = v; temperatureUnit = u; }
    }

    public static class FakeSpeed {
        public int speedValueState = 1;
        public float speedValue;
        public int speedUnit = 0;
        public FakeSpeed(float v) { speedValue = v; }
    }

    public static class FakeMid {
        public int currentGear;
        public int automaticGearShiftTransMode;
        public int gearboxOilTemperature;
        public float batteryVoltage;
        public FakeMid(int g, int tm, int box, float bv) {
            currentGear = g; automaticGearShiftTransMode = tm; gearboxOilTemperature = box; batteryVoltage = bv;
        }
    }

    public static class FakeHigh {
        public int engineSpeed;
        public byte relChargingAirPressure;
        public float absChargingAirPressure;
        public float currentOutputPower;
        public int currentTorque;
        public float longitudinalAcceleration;
        public float lateralAcceleration;
        public byte acceleratorPosition;
        public FakeSpeed realVehicleSpeed;
        public FakeSpeed vehicleSpeed;
        public FakeHigh(int rpm, byte relB, float absB, float kw, int nm, float lg, float latg, byte thr, float spd) {
            engineSpeed = rpm; relChargingAirPressure = relB; absChargingAirPressure = absB;
            currentOutputPower = kw; currentTorque = nm; longitudinalAcceleration = lg;
            lateralAcceleration = latg; acceleratorPosition = thr;
            realVehicleSpeed = new FakeSpeed(spd); vehicleSpeed = new FakeSpeed(spd);
        }
    }
}
EOF
javac -cp "$ROOT/build/ClusterMapGfxKeep.jar" -d "$T" "$T/TestMapper.java"
java -cp "$ROOT/build/ClusterMapGfxKeep.jar:$T" TestMapper

# 3. Deterministic GfxKeep StockBridge, re-assert, reroute hold, end=1, and auto-fallback test
mkdir -p "$T/stockfakes" "$T/rgdrun"
cat > "$T/stockfakes/State.java" <<'EOF'
package de.audi.tghu.navi.app;

public final class State {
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
    public static int lastDestDist = -1;
    public static long lastRttMs = -1L;
    public static boolean lastRttValid = false;
    public static int travelFlushCalls = 0;
    public static int directManeuverCalls = 0;
    public static String lastDirectCell1 = "";
    public static int directFrame5Req = -1;
}
EOF

cat > "$T/stockfakes/Navigation.java" <<'EOF'
package de.audi.tghu.navi.app;
import de.audi.atip.base.IFrameworkAccess;
import de.audi.tghu.navi.app.cluster.ClusterService;
import de.audi.tghu.navi.app.cluster.GfxStreamController;

public final class Navigation {
    private static final Navigation INSTANCE = new Navigation();
    private static final IFrameworkAccess FW = new IFrameworkAccess();
    private final ClusterService cs = new ClusterService();
    private final GfxStreamController gsc = new GfxStreamController();
    public static Navigation getInstance() { return INSTANCE; }
    public static IFrameworkAccess getFramework() { return FW; }
    public ClusterService getClusterService() { return cs; }
    public GfxStreamController getGfxStreamController() { return gsc; }
}
EOF

cat > "$T/stockfakes/IFrameworkAccess.java" <<'EOF'
package de.audi.atip.base;
import de.audi.atip.sysapp.ISysApp;
public class IFrameworkAccess {
    private final ISysApp sys = new ISysApp();
    public ISysApp getSysApp() { return sys; }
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
    public void setValue(int v) { State.view = v; }
}
EOF

cat > "$T/stockfakes/ModelGroup.java" <<'EOF'
package de.audi.atip.hmi.model;
import de.audi.tghu.navi.app.State;
public class ModelGroup {
    public void flush() { State.travelFlushCalls++; }
}
EOF

cat > "$T/stockfakes/Distance.java" <<'EOF'
package de.audi.atip.metrics;
public class Distance {
    private float km;
    public void setValue(float v) { km = v; }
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
import org.dsi.ifc.navigation.DistanceToNextManeuver;
public class DSIResponseContainer {
    private static final DSIResponseContainer INST = new DSIResponseContainer();
    public DistanceToNextManeuver lastDtnm;
    public static DSIResponseContainer getInstance() { return INST; }
    public void setDistanceToNextManeuver(DistanceToNextManeuver d) { lastDtnm = d; }
    public DistanceToNextManeuver getDistanceToNextManeuver() { return lastDtnm; }
    public short[] getRGIString() { return null; }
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

cat > "$T/stockfakes/CombiFrameStatusHandler.java" <<'EOF'
package de.audi.tghu.combi.ddp2;
import de.audi.tghu.navi.app.State;
public class CombiFrameStatusHandler {
    public int getFrameStatusRequest(int id) { return id == 5 ? State.frame5Req : 18; }
    public int getActiveNaviFrameID() { return State.activeNaviFrame; }
    public void setActiveNaviFrame(int id) { State.activeNaviFrame = id; }
    public void resetFrameStatus(int id) { if (id == 5) State.frame5Req = -1; }
    public void updateFrame(int app, int id, int req) {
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
        public void applicationNaviUpdate(int a, int b) {}
        public void setManeuver(int frame, short[] rgi, boolean flag) { State.directManeuverCalls++; }
        public void updateText(int frame, short cell, String txt, short a, boolean b) {
            if (frame == 5 && cell == 1) State.lastDirectCell1 = txt;
        }
        public void setDistanceBar(int frame, short bar, boolean hide, boolean b) {}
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
    public void switchViewMode(int v) { State.view = v; }
    public String printGfxStreamStatus() { return "currentViewMode = MAP"; }
}
EOF

cat > "$T/stockfakes/ClusterService.java" <<'EOF'
package de.audi.tghu.navi.app.cluster;
import de.audi.atip.hmi.model.ModelGroup;
import de.audi.atip.metrics.Distance;
import de.audi.tghu.combi.ddp2.fw.CombiAppConnector;
import de.audi.tghu.navi.app.State;
import org.dsi.ifc.komoview.RouteInfoElement;

public final class ClusterService {
    private boolean rgActive = false;
    private boolean rgiDataValid = false;
    private final ModelGroup travelParametersGroup = new ModelGroup();
    private final Distance distanceToManeuver = new Distance();
    private final Distance distanceToDestination = new Distance();
    private final CombiAppConnector combiService = new CombiAppConnector();

    public void mostAvailable(boolean f) {}
    public void updateRgActive(boolean flag) {
        this.rgActive = flag;
        State.rgActiveCalls++;
        State.lastRgActiveArg = flag;
        if (flag && State.simulateConfirmFrame5) {
            State.frame5Req = 1;
        } else if (!flag) {
            State.frame5Req = 0;
        }
    }
    public void updateCurrentStreet(String s) { State.lastCurrentStreet = s; }
    public void updateTurnToStreet(String s, boolean flag) { State.lastTurnStreet = s; }
    public void updateRGIString(short[] rgi) {
        this.rgiDataValid = rgi != null && rgi.length > 0;
        State.lastStockRgi = rgi;
    }
    public void refreshDistanceToNextManeuver() { State.refreshDistCalls++; }
    public void setRouteInfo(RouteInfoElement[] arr) {}
    private void updateDistanceToDestination(int m) { State.lastDestDist = m; }
    private void updateRemainingTravelTime(boolean valid, long ms) {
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
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Arrays;

public class RunRgdTest {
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

        /* 6. Auto-fallback: when Frame 5 stays unconfirmed (req5=0) for >=3000 ms, switch to direct path */
        stateCls.getField("simulateConfirmFrame5").setBoolean(null, false);
        stateCls.getField("frame5Req").setInt(null, 0);
        writeFile("/tmp/clustermap-rgd.state", activeRightTurn.replace("seq=12", "seq=17").replace("end=12", "end=17"));
        stepRgd.invoke(gk, new Object[] {new Long(30000L), Boolean.FALSE});
        if (stateCls.getField("directManeuverCalls").getInt(null) != 0) {
            throw new IllegalStateException("Switched to direct before 3s verification window");
        }
        stepRgd.invoke(gk, new Object[] {new Long(33200L), Boolean.FALSE});
        if (stateCls.getField("directManeuverCalls").getInt(null) == 0
                || stateCls.getField("directFrame5Req").getInt(null) != 1) {
            throw new IllegalStateException("Auto-fallback to direct DDP2 path did not fire at 3.2s");
        }

        /* End Step 6 CarPlay session cleanly before starting Android Auto session */
        new File("/tmp/clustermap-rgd.state").delete();
        stepRgd.invoke(gk, new Object[] {new Long(34000L), Boolean.FALSE});
        Field fallbackField = gkCls.getDeclaredField("stockFallbackTriggered");
        fallbackField.setAccessible(true);
        fallbackField.setBoolean(gk, false);
        writeFile("/tmp/gal_dualscreen.conf", "GAL_NAV_RGD_STATE=1\n");
        refreshCfg.invoke(gk, new Object[] {new Long(34500L), Boolean.TRUE});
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
                || logText.indexOf("RGD stock path fallback") < 0
                || logText.indexOf("writer pid 4242 exited") < 0
                || logText.indexOf("supervisor exited") < 0) {
            throw new IllegalStateException("Expected diagnostic log entries missing:\n" + logText);
        }

        System.out.println("GFXKEEP_RGD_STOCK_AND_FALLBACK_OK");
    }
}
EOF
javac -nowarn -d "$T/rgdrun" "$T/rgdrun/RunRgdTest.java"
java -cp "$T/rgdrun" RunRgdTest "$T/stockfakes" "$ROOT/build/ClusterMapGfxKeep.jar"
