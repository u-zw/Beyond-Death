package dev.deathcam;

import java.util.Random;

/**
 * Real fight rhythm, measured from recorded sword fights between players (59 swing gaps, 46 strafe bursts, 44 pauses).
 * The rematch copy draws from these instead of from hand-picked ranges, and from what was seen of the killer itself
 * once enough of it has been watched. Odd values were dropped first (a swing gap over 60 ticks, a burst over 40).
 */
final class FightSamples {
    private FightSamples() {}

    /** Ticks between one swing and the next, for a sword (cooldown 13). Kept as a share of the cooldown so other weapons can use it. */
    static final int[] SWING_GAP = {
        7, 8, 8, 8, 8, 8, 9, 9, 10, 10, 11, 11, 11, 11, 12, 12, 12, 12, 12, 12, 12, 12, 12, 13, 13, 13, 13, 13, 13,
        14, 14, 14, 15, 15, 16, 16, 16, 16, 18, 18, 19, 19, 20, 20, 20, 21, 23, 23, 24, 24, 24, 25, 25, 25, 27, 27, 32, 41, 46
    };
    static final int SWING_GAP_BASE = 13;

    /** How long one strafe direction lasted, in ticks. */
    static final int[] STRAFE_BURST = {
        3, 3, 3, 3, 3, 3, 3, 3, 3, 4, 4, 4, 4, 4, 4, 5, 5, 5, 5, 5, 5, 5, 6, 7, 7, 7, 8, 8, 8, 8, 9, 10, 10, 11, 11,
        12, 12, 13, 13, 14, 14, 14, 15, 15, 17, 18
    };

    /** How long the pauses between strafes lasted, in ticks. */
    static final int[] STRAFE_PAUSE = {
        2, 2, 2, 2, 3, 3, 3, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 6, 6, 6, 6, 6, 7, 7, 7, 8, 8, 9, 9, 10, 10, 10, 11,
        16, 19, 19, 21, 26, 28, 31, 36, 37
    };

    /** Ticks from being hit to a jump reset (only four were recorded, so it is spread a little). */
    static final int[] JUMP_DELAY = { 6, 7, 9, 11 };

    /** One recorded value, nudged by a tick so the same few numbers do not repeat. */
    static int pick(int[] data, Random rng) {
        return Math.max(2, data[rng.nextInt(data.length)] + rng.nextInt(3) - 1);
    }

    /** From what was seen of this player when there is enough of it (more of it the longer it was watched), else from the recordings. */
    static int pick(int[] own, int count, int[] fallback, Random rng) {
        int n = Math.min(count, own.length);
        if (n >= 4 && rng.nextDouble() < Math.min(0.85, n / 12.0)) return Math.max(2, own[rng.nextInt(n)] + rng.nextInt(3) - 1);
        return pick(fallback, rng);
    }
}
