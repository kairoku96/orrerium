import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** How the detail of a moving view follows the user's choice and the time its frames take. */
class DetailTest {
    private final Detail d = new Detail();
    private long now = 1_000_000_000L;

    /** Frames of a moving view that take {@code full} ms at full detail, {@code fixed} of them whatever the detail. */
    private void run(int frames, double full, double fixed) {
        for (int i = 0; i < frames; i++) {
            double s = d.scale(), ms = fixed + (full - fixed) * s * s;
            now += (long) (Math.max(16, ms) * 1e6);
            d.frame(now, ms, true);
        }
    }

    @Test void aFastComputerDrawsInFull() {
        run(500, 12, 4);
        assertEquals(1, d.scale());
    }

    @Test void aSlowOneDrawsCoarselyWhileThingsMoveAndInFullAtRest() {
        run(100, 80, 10);
        assertEquals(0.5, d.scale());
        d.frame(now += 100_000_000L, 27, false);
        assertEquals(0.5, d.scale(), "a pause in a drag is no rest");
        d.frame(now += 150_000_000L, 27, false);
        assertEquals(1, d.scale());
        d.frame(now += 16_000_000L, 80, true);
        assertEquals(0.5, d.scale(), "it need not find out again");
    }

    @Test void itReturnsToFullDetailWhenThereIsTimeAndDoesNotFlicker() {
        run(100, 80, 10);
        run(100, 10, 3);
        assertEquals(1, d.scale());
        run(60, 34, 2);                              // too slow in full, fine at three quarters
        double s = d.scale();
        assertEquals(0.75, s);
        for (int i = 0; i < 300; i++) { run(1, 34, 2); assertEquals(s, d.scale()); }
    }

    @Test void coarsenessThatDoesNotHelpIsGivenUp() {
        run(30, 60, 59);
        assertEquals(1, d.scale());
        run(100, 60, 59);                            // under fifteen seconds: not tried again
        assertEquals(1, d.scale());
    }

    @Test void theUsersChoiceHoldsWhateverTheTime() {
        d.set(Detail.Level.HIGH); run(50, 200, 10); assertEquals(1, d.scale());
        d.set(Detail.Level.BALANCED); run(50, 2, 1); assertEquals(0.75, d.scale());
        d.set(Detail.Level.LOW); run(50, 2, 1); assertEquals(0.5, d.scale());
    }

    @Test void enlargingKeepsAPlainPictureAndAnEvenSlope() {
        int[] plain = new int[12], out = new int[63];
        java.util.Arrays.fill(plain, 0x0A64FF);
        Detail.enlarge(plain, 4, 3, out, 9, 7);
        for (int p : out) assertEquals(0x0A64FF, p);
        int[] slope = new int[40];
        for (int i = 0; i < 40; i++) slope[i] = (i % 10) * 20 * 0x010101;
        out = new int[20 * 8];
        Detail.enlarge(slope, 10, 4, out, 20, 8);
        for (int y = 0; y < 8; y++) for (int x = 1; x < 19; x++)
            for (int c = 0; c < 24; c += 8) assertEquals(((x + 0.5) / 2 - 0.5) * 20, out[y * 20 + x] >> c & 255, 1);
    }
}
