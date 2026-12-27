// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum;

/**
 * Finds two knocks on the back of the tablet in raw accelerometer readings. A knock is one short push towards the screen;
 * a finger on the screen pushes the other way. The limits come from recordings on the pad: knocks reach 0.5 to 3 m/s²,
 * 0.12 to 0.2 s apart, on a tablet held still, while picking it up gives far stronger or many more.
 */
public final class Knocks {
    /** Time between readings the limits were measured with. */
    public static final int PERIOD_US = 2500;
    private static final int SPAN = 13, SLOW = 200; // Readings averaged to take out gravity, and to tell whether the tablet is held still.
    private static final float SHAKE = 0.4f, WEAKEST = 0.5f, STRONGEST = 6f, STILL = 0.4f;
    private static final long MS = 1_000_000, RISE = 25 * MS, RING = 80 * MS, MIN_GAP = 90 * MS, MAX_GAP = 350 * MS, QUIET = 400 * MS, AFTER = 300 * MS;

    private final float[][] recent = new float[SPAN][3];
    private final long[] times = new long[SPAN];
    private long count;
    /** The current shake and the one before: start, push towards the screen, push sideways. */
    private long start, before;
    private float push, side;
    private final float[] jolt = new float[3];
    /** Average reading and how far readings stray from it, over about half a second; and the latter when the pair began. */
    private final float[] mean = new float[3];
    private float stray, moving;
    /** The first knock of a possible pair was fine; the pair was. */
    private boolean first, pair;

    /** Takes the next reading. True once two knocks are over and it stayed quiet; {@code touched} is when a finger last landed on the screen. */
    public boolean add(long time, float x, float y, float z, long touched) {
        int at = (int) (count++ % SPAN);
        recent[at][0] = x;
        recent[at][1] = y;
        recent[at][2] = z;
        times[at] = time;
        float far = 0;
        for (int i = 0; i < 3; i++) {
            float off = recent[at][i] - mean[i];
            mean[i] += off / Math.min(count, SLOW);
            far += off * off;
        }
        if (count > 1) stray += (far - stray) / SLOW;
        if (count < SPAN) return false;
        int middle = (at + SPAN - SPAN / 2) % SPAN;
        for (int i = 0; i < 3; i++) {
            float sum = 0;
            for (float[] reading : recent) sum += reading[i];
            jolt[i] = recent[middle][i] - sum / SPAN;
        }
        long now = times[middle];
        if (start != 0 && now - start < RING) {
            if (now - start < RISE && Math.abs(jolt[2]) > Math.abs(push)) push = jolt[2];
            side = Math.max(side, Math.max(Math.abs(jolt[0]), Math.abs(jolt[1])));
        } else if (Math.abs(jolt[2]) > SHAKE) {
            long gap = now - start;
            boolean clean = knock();
            // A third shake spoils the pair; a pair begins after a quiet moment.
            boolean second = first && clean && gap >= MIN_GAP && gap <= MAX_GAP;
            first = start == 0 || gap > QUIET;
            pair = second;
            if (first) moving = stray;
            before = start;
            start = now;
            push = jolt[2];
            side = 0;
        }
        if (!pair || now - start < AFTER) return false;
        pair = false;
        return knock() && before - touched > QUIET && moving < STILL;
    }

    private boolean knock() {
        return push >= WEAKEST && push <= STRONGEST && side <= push;
    }
}
