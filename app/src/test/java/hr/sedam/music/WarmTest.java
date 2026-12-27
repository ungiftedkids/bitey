package hr.sedam.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.FileInputStream;
import java.io.InputStream;
import org.junit.Test;

/** The drums' Warm converter on the real kit: darker, softer attacks, same loudness, no clipping. */
public class WarmTest {
    static double rms(short[] pcm) {
        double sum = 0;
        for (short s : pcm) {
            sum += (double) s * s;
        }
        return Math.sqrt(sum / pcm.length) / 32768.0;
    }

    /** Peak in the first 5 ms over the RMS of the first 80 ms: how clicky the attack is. */
    static double crest(short[] pcm) {
        int start = 0;
        while (start < pcm.length / 2 - 1 && Math.abs(pcm[start * 2]) < 300) {
            start++;
        }
        double peak = 0;
        double sum = 0;
        int n = 0;
        for (int i = start; i < Math.min(pcm.length / 2, start + 3840); i++) {
            double x = Math.abs(pcm[i * 2]) / 32768.0;
            if (i < start + 240) {
                peak = Math.max(peak, x);
            }
            sum += x * x;
            n++;
        }
        return peak / Math.sqrt(sum / Math.max(1, n));
    }

    @Test
    public void warmsTheKit() throws Exception {
        Sample[] kit = new Sample[8];
        for (int pad = 0; pad < 8; pad++) {
            try (InputStream in = new FileInputStream("src/main/assets/kit/" + Beat.LABEL[pad] + ".wav")) {
                kit[pad] = Sample.wav(in, Beat.LABEL[pad]);
            }
        }
        long t0 = System.nanoTime();
        Warm.Kit hot = Warm.kit(kit, null, 60);
        long ms = (System.nanoTime() - t0) / 1000000;
        System.out.println("warm kit in " + ms + " ms");
        for (int pad = 0; pad < 8; pad++) {
            // Warm works on the pad as sampled into the drum machine (see MachineTest)
            Sample dry = hot.machine[pad];
            Sample wet = hot.to[pad];
            assertEquals(dry.clean.length, wet.clean.length);
            float[] d = Warm.measure(dry.clean);
            float[] w = Warm.measure(wet.clean);
            double level = rms(wet.clean) / rms(dry.clean);
            System.out.printf("%-6s bright %.3f -> %.3f  low %.3f -> %.3f  crest %.2f -> %.2f  level %.2f%n",
                    Beat.LABEL[pad], d[0], w[0], d[1], w[1], crest(dry.clean), crest(wet.clean), level);
            assertTrue(Beat.LABEL[pad] + " is not darker", w[0] <= d[0] * 1.02 + 1e-4);
            assertTrue(Beat.LABEL[pad] + " loudness " + level, level > 0.8 && level < 1.25);
            int peak = 0;
            for (short s : wet.clean) {
                peak = Math.max(peak, Math.abs(s));
            }
            assertTrue(peak <= 0.951 * 32768);
        }
        // the same amount and sources reuse the work; amount 0 is the source itself
        assertTrue(Warm.kit(kit, hot, 60).to[3] == hot.to[3]);
        assertTrue(Warm.apply(kit[0], 0) == kit[0]);
        assertTrue(Warm.kit(kit, hot, 0).to[0] == hot.machine[0]);
    }
}
