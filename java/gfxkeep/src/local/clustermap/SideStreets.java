/*
 * Copyright (c) 2026 fifthBro
 * https://fifthbro.github.io
 *
 * Licensed under CC BY-NC-SA 4.0
 * https://creativecommons.org/licenses/by-nc-sa/4.0/
 * NOT FOR COMMERCIAL USE
 *
 * Adapted from luka-dev/mib2q-carplay-rgi SideStreets.java for local.clustermap.
 * Mirrors MHI3 tbt_renderer logic for junction element angles -> BAP side-street
 * direction codes (0..240 step 16). Compiled as a single Java 1.2 class (version 46)
 * with no inner classes, autoboxing, or StringBuilder.
 */
package local.clustermap;

public final class SideStreets {

    private SideStreets() {
    }

    private static final float[] EXITS_FULL_17 = new float[] {
        -180.0f, -157.5f, -135.0f, -112.5f, -90.0f, -67.5f, -45.0f, -22.5f,
           0.0f,
          22.5f,  45.0f,  67.5f,  90.0f, 112.5f, 135.0f, 157.5f, 180.0f
    };

    private static final float[] EXITS_15 = new float[] {
        -157.5f, -135.0f, -112.5f, -90.0f, -67.5f, -45.0f, -22.5f,
           0.0f,
          22.5f,  45.0f,  67.5f,  90.0f, 112.5f, 135.0f, 157.5f
    };

    private static final float[] EXITS_7 = new float[] {
        135.0f, 90.0f, 45.0f, 0.0f, -45.0f, -90.0f, -135.0f
    };

    public static final int EXIT_ANGLE_MISSING = 1000;

    private static final int SIDE_FIXED_LEFT = 192;
    private static final int SIDE_FIXED_RIGHT = 64;
    private static final int SIDE_FIXED_ZERO = 0;

    public static byte[] calcSideStreetsBytes(int maneuverType, int junctionType, int drivingSide,
                                              int[] junctionAngles, int exitAngle) {
        int[] dirs = calcSideStreetDirections(maneuverType, junctionType, drivingSide, junctionAngles, exitAngle);
        if (dirs == null || dirs.length == 0) {
            return new byte[0];
        }
        byte[] out = new byte[dirs.length];
        for (int i = 0; i < dirs.length; i++) {
            out[i] = (byte) (dirs[i] & 0xFF);
        }
        return out;
    }

    /**
     * Returns BAP direction codes (0..240 step 16) to be packed after the 0xFFFF (-1)
     * side-street separator in the DDP2 RGI stream, or an empty array when none apply.
     */
    public static int[] calcSideStreetDirections(int maneuverType, int junctionType, int drivingSide,
                                                 int[] junctionAngles, int exitAngle) {
        if (maneuverType == 7) {
            return new int[0];
        }
        if (maneuverType == 6) {
            return new int[] { (drivingSide == 1) ? SIDE_FIXED_LEFT : SIDE_FIXED_RIGHT };
        }
        if (maneuverType == 8 || maneuverType == 22 || maneuverType == 23) {
            return new int[] { SIDE_FIXED_ZERO };
        }

        if (!computesSidestreets(maneuverType, junctionType)) {
            return new int[0];
        }
        if (junctionAngles == null || junctionAngles.length == 0) {
            return new int[0];
        }
        if (exitAngle == EXIT_ANGLE_MISSING || exitAngle == -EXIT_ANGLE_MISSING) {
            return new int[0];
        }
        if (junctionType != 0 && junctionType != 1) {
            return new int[0];
        }

        if (junctionType == 1) {
            return occupiedSidestreetsRoundabout(drivingSide, junctionAngles, exitAngle);
        }
        return occupiedSidestreetsIntersection(junctionAngles, exitAngle);
    }

    private static int[] occupiedSidestreetsIntersection(int[] junctionAngles, int exitAngle) {
        int[] below = filterAngles(junctionAngles, exitAngle, false);
        int[] above = filterAngles(junctionAngles, exitAngle, true);

        float exitMatch = closestExit((float) exitAngle, EXITS_7);
        int idx = indexOf(EXITS_7, exitMatch);
        if (idx < 0) {
            return new int[0];
        }

        float[] exitsForAbove = slice(EXITS_7, 0, idx);
        float[] exitsForBelow = reverseSlice(EXITS_7, idx + 1, EXITS_7.length);

        if (above.length > exitsForAbove.length || below.length > exitsForBelow.length) {
            return new int[0];
        }

        int maxEntries = above.length + below.length;
        if (maxEntries == 0) {
            return new int[0];
        }
        float[] minDiffs = new float[maxEntries];
        float[][] pairsList = new float[maxEntries][];
        int count = appendEntries(minDiffs, pairsList, 0, above, exitsForAbove);
        count = appendEntries(minDiffs, pairsList, count, below, exitsForBelow);
        return emitUniqueDirectionCodes(minDiffs, pairsList, count);
    }

    private static int[] occupiedSidestreetsRoundabout(int drivingSide, int[] junctionAngles, int exitAngle) {
        float exitMatch = closestExit((float) exitAngle, EXITS_FULL_17);

        int[] below = filterAngles(junctionAngles, exitAngle, false);
        int[] above = filterAngles(junctionAngles, exitAngle, true);

        int[] sidBefore = (drivingSide == 1) ? below : above;
        int[] sidAfter = (drivingSide == 1) ? above : below;

        float[] exitsBefore;
        float[] exitsAfter;

        if (exitMatch == 180.0f || exitMatch == -180.0f) {
            exitsBefore = copyFloats(EXITS_15);
            exitsAfter = new float[0];
        } else {
            int idx = indexOf(EXITS_15, exitMatch);
            if (idx < 0) {
                exitsBefore = copyFloats(EXITS_15);
                exitsAfter = new float[0];
            } else {
                float[] exitsAbove = reverseSlice(EXITS_15, idx + 1, EXITS_15.length);
                float[] exitsBelow = slice(EXITS_15, 0, idx);
                exitsBefore = (drivingSide == 1) ? exitsBelow : exitsAbove;
                exitsAfter = (drivingSide == 1) ? exitsAbove : exitsBelow;
            }
        }

        if (sidBefore.length > exitsBefore.length) {
            return new int[0];
        }

        boolean includeAfter = sidAfter.length <= exitsAfter.length;
        int maxEntries = sidBefore.length + (includeAfter ? sidAfter.length : 0);
        if (maxEntries == 0) {
            return new int[0];
        }
        float[] minDiffs = new float[maxEntries];
        float[][] pairsList = new float[maxEntries][];
        int count = appendEntries(minDiffs, pairsList, 0, sidBefore, exitsBefore);
        if (includeAfter) {
            count = appendEntries(minDiffs, pairsList, count, sidAfter, exitsAfter);
        }
        return emitUniqueDirectionCodes(minDiffs, pairsList, count);
    }

    private static int appendEntries(float[] minDiffs, float[][] pairsList, int count,
                                     int[] sidestreets, float[] exits) {
        if (sidestreets == null || sidestreets.length == 0 || exits == null || exits.length == 0) {
            return count;
        }
        int matchCount = sidestreets.length;
        for (int i = 0; i < sidestreets.length; i++) {
            float[] pairs = bestMatchingExitPairs(sidestreets[i], matchCount, exits);
            float minDiff = (pairs.length >= 2) ? pairs[0] : Float.MAX_VALUE;
            minDiffs[count] = minDiff;
            pairsList[count] = pairs;
            count++;
        }
        return count;
    }

    private static int[] emitUniqueDirectionCodes(float[] minDiffs, float[][] pairsList, int count) {
        if (count <= 0) {
            return new int[0];
        }

        /* Stable insertion sort by minDiff ascending */
        for (int i = 1; i < count; i++) {
            float kd = minDiffs[i];
            float[] kp = pairsList[i];
            int j = i - 1;
            while (j >= 0 && minDiffs[j] > kd) {
                minDiffs[j + 1] = minDiffs[j];
                pairsList[j + 1] = pairsList[j];
                j--;
            }
            minDiffs[j + 1] = kd;
            pairsList[j + 1] = kp;
        }

        int[] codes = new int[count];
        int nCodes = 0;
        for (int i = 0; i < count; i++) {
            float[] p = pairsList[i];
            if (p == null) continue;
            for (int j = 1; j < p.length; j += 2) {
                int code = angleToDirectionCode(p[j]);
                boolean exists = false;
                for (int k = 0; k < nCodes; k++) {
                    if (codes[k] == code) {
                        exists = true;
                        break;
                    }
                }
                if (!exists) {
                    codes[nCodes++] = code;
                    break;
                }
            }
        }
        if (nCodes == 0) {
            return new int[0];
        }
        if (nCodes == codes.length) {
            return codes;
        }
        int[] out = new int[nCodes];
        for (int i = 0; i < nCodes; i++) {
            out[i] = codes[i];
        }
        return out;
    }

    private static float[] bestMatchingExitPairs(int angle, int topN, float[] exits) {
        if (exits == null || exits.length == 0 || topN <= 0) {
            return new float[0];
        }
        if (topN > exits.length) {
            topN = exits.length;
        }

        float target = (float) angle;
        float[] diffs = new float[exits.length];
        int[] idx = new int[exits.length];
        for (int i = 0; i < exits.length; i++) {
            float d = exits[i] - target;
            if (d < 0.0f) d = -d;
            diffs[i] = d;
            idx[i] = i;
        }

        for (int i = 1; i < idx.length; i++) {
            int k = idx[i];
            float kd = diffs[k];
            int j = i - 1;
            while (j >= 0) {
                int pj = idx[j];
                float pd = diffs[pj];
                if (pd <= kd) break;
                idx[j + 1] = pj;
                j--;
            }
            idx[j + 1] = k;
        }

        float[] out = new float[topN * 2];
        for (int i = 0; i < topN; i++) {
            int k = idx[i];
            out[i * 2] = diffs[k];
            out[i * 2 + 1] = exits[k];
        }
        return out;
    }

    private static float closestExit(float angle, float[] exits) {
        if (exits == null || exits.length == 0) return 0.0f;
        float best = exits[0];
        float bestDiff = abs(best - angle);
        for (int i = 1; i < exits.length; i++) {
            float d = abs(exits[i] - angle);
            if (d < bestDiff) {
                bestDiff = d;
                best = exits[i];
            }
        }
        return best;
    }

    private static float abs(float v) {
        return (v < 0.0f) ? -v : v;
    }

    private static int indexOf(float[] a, float v) {
        if (a == null) return -1;
        for (int i = 0; i < a.length; i++) {
            if (a[i] == v) return i;
        }
        return -1;
    }

    private static float[] slice(float[] a, int from, int to) {
        if (a == null) return new float[0];
        if (from < 0) from = 0;
        if (to > a.length) to = a.length;
        if (to <= from) return new float[0];
        float[] out = new float[to - from];
        for (int i = 0; i < out.length; i++) {
            out[i] = a[from + i];
        }
        return out;
    }

    private static float[] reverseSlice(float[] a, int from, int to) {
        float[] s = slice(a, from, to);
        for (int i = 0; i < s.length / 2; i++) {
            float t = s[i];
            s[i] = s[s.length - 1 - i];
            s[s.length - 1 - i] = t;
        }
        return s;
    }

    private static float[] copyFloats(float[] a) {
        if (a == null) return new float[0];
        float[] out = new float[a.length];
        for (int i = 0; i < a.length; i++) {
            out[i] = a[i];
        }
        return out;
    }

    private static int[] filterAngles(int[] angles, int exitAngle, boolean wantAbove) {
        if (angles == null || angles.length == 0) {
            return new int[0];
        }
        int n = 0;
        for (int i = 0; i < angles.length; i++) {
            int a = angles[i];
            if (wantAbove ? (a > exitAngle) : (a < exitAngle)) {
                n++;
            }
        }
        if (n == 0) {
            return new int[0];
        }
        int[] out = new int[n];
        int w = 0;
        for (int i = 0; i < angles.length; i++) {
            int a = angles[i];
            if (wantAbove ? (a > exitAngle) : (a < exitAngle)) {
                out[w++] = a;
            }
        }
        return out;
    }

    static int angleToDirectionCode(float angle) {
        int step = (int) (angle / 22.5f);
        if (angle < 0.0f && ((float) step) * 22.5f != angle) {
            step -= 1;
        }
        if (step < -8) step = -8;
        if (step > 8) step = 8;
        if (step <= 0) {
            return (-step) * 16;
        }
        return (16 - step) * 16;
    }

    private static boolean computesSidestreets(int maneuverType, int junctionType) {
        switch (maneuverType) {
            case 11: case 16: case 19: case 51:
                return true;
            /* Not 13/14 (keep left/right): the car draws its fork icon without rays. */
            case 1: case 2: case 3:
            case 20: case 21: case 47: case 48: case 49: case 50:
                return junctionType == 0;
            default:
                return maneuverType >= 28 && maneuverType <= 46 && junctionType == 1;
        }
    }
}

