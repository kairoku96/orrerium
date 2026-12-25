/**
 * When to build a GPU renderer again after its graphics context was lost, as when Windows sleeps
 * and wakes: at once, then after longer and longer waits, and after the last of them not at all,
 * so that a GPU that has stopped working costs a few attempts and no more. Once drawing has gone
 * well for {@link #CALM_S} the count starts again. Times are {@link System#nanoTime}.
 */
final class GpuRetry {
    /** The wait before each attempt (s). */
    static final double[] WAIT_S = {0, 2, 10, 60};
    /** How long after a failure drawing must still work for the next one to count as the first (s). */
    static final double CALM_S = 300;

    private int failures;
    private long last;

    /** The GPU failed, in a frame or in being set up again. Returns the wait before the next attempt (s), or −1 for none. */
    double failed(long now) {
        failures++;
        last = now;
        return waitS();
    }

    /** The GPU drew a frame. */
    void worked(long now) {
        if (failures > 0 && now - last >= CALM_S * 1e9) failures = 0;
    }

    /** Whether an attempt may be made now. */
    boolean due(long now) { return !gaveUp() && now - last >= waitS() * 1e9; }

    boolean gaveUp() { return failures > WAIT_S.length; }

    /** Start again, at the user's wish. */
    void reset() { failures = 0; }

    private double waitS() { return failures == 0 ? 0 : gaveUp() ? -1 : WAIT_S[failures - 1]; }
}
