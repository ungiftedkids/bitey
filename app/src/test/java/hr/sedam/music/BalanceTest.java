package hr.sedam.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Random;
import org.junit.Test;

/** Balance evens a loaded sound towards the app's balance, gently, at the same loudness. */
public class BalanceTest {
    @Test
    public void evensGently() {
        // white noise: far brighter than finished records
        Random random = new Random(7);
        short[] pcm = new short[48000 * 4 * 2];
        for (int i = 0; i < pcm.length; i++) {
            pcm[i] = (short) (random.nextGaussian() * 3000);
        }
        double[] gains = Balance.gains(pcm);
        System.out.println("gains " + java.util.Arrays.toString(gains));
        for (double g : gains) {
            assertTrue("too strong: " + g, g >= -Balance.CUT - 1e-9 && g <= Balance.LIFT + 1e-9);
        }
        assertTrue("the top of white noise must come down", gains[7] < -2.0 && gains[8] < -2.0);
        short[] even = Balance.even(pcm, gains);
        double before = 0;
        double after = 0;
        for (int i = 0; i < pcm.length; i++) {
            before += (double) pcm[i] * pcm[i];
            after += (double) even[i] * even[i];
        }
        assertEquals("loudness kept", 0.0, 10 * Math.log10(after / before), 0.5);
        double[] was = Balance.deviation(Balance.octaves(pcm));
        double[] now = Balance.deviation(Balance.octaves(even));
        assertTrue("closer to the balance on top", Math.abs(now[7]) < Math.abs(was[7]));
        // a sound too short to judge is left as it is
        for (double g : Balance.gains(new short[1000])) {
            assertEquals(0.0, g, 0.0);
        }
    }
}
