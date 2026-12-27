package hr.sedam.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The filter sweep: open it passes the sound; the ladder takes the highs, the high-pass the lows; it rings at its
 *  cutoff (resonance); nothing blows up at the extremes. */
public class SweepTest {
    private static final int R = 48000;

    /** RMS of a sine through the sweep held at {@code sweep}, after it settles. */
    private static double gain(double hz, float sweep) {
        return gain(hz, sweep, 0.3);
    }

    private static double gain(double hz, float sweep, double amp) {
        Sweep f = new Sweep(R);
        double sum = 0;
        double ref = 0;
        for (int i = 0; i < R / 2; i++) {
            float x = (float) (amp * Math.sin(2 * Math.PI * hz * i / R));
            f.process(x, x, sweep);
            assertTrue(Float.isFinite(f.L) && Float.isFinite(f.R));
            if (i > R / 4) {
                sum += f.L * f.L;
                ref += x * x;
            }
        }
        return 10 * Math.log10(sum / ref);
    }

    @Test
    public void shapes() {
        assertEquals(0.0, gain(1000, 0.0f), 0.1);
        assertEquals(0.0, gain(100, 0.0f), 0.1);
        // low-pass half way (about 1.7 kHz): lows pass, highs fall away steeply (24 dB an octave)
        double low = gain(200, -0.5f);
        double top = gain(8000, -0.5f);
        System.out.printf("ladder at -0.5: 200 Hz %.1f dB, 8 kHz %.1f dB%n", low, top);
        assertTrue(low > -4.5 && top < -40); // a ladder gives up a little bass as it rings
        // high-pass half way (about 350 Hz): highs pass, lows fall away
        double bottom = gain(60, 0.5f);
        double up = gain(4000, 0.5f);
        System.out.printf("high-pass at 0.5: 60 Hz %.1f dB, 4 kHz %.1f dB%n", bottom, up);
        assertTrue(bottom < -20 && up > -3);
        // the resonance: at the cutoff it stands above the passband
        double fc = 20000.0 * Math.pow(150.0 / 20000.0, 0.8);
        double peak = gain(fc, -0.8f, 0.05) - gain(fc / 4, -0.8f, 0.05);
        double loud = gain(fc, -0.8f, 0.5) - gain(fc / 4, -0.8f, 0.5);
        System.out.printf("ladder at -0.8 (%.0f Hz): peak %.1f dB over its passband quiet, %.1f dB loud%n", fc, peak, loud);
        assertTrue(peak > 4 && loud > -2); // loud, the ladder saturates and the peak flattens, as on the original
        double bite = gain(20.0 * Math.pow(300.0, 0.8), 0.8f, 0.05) - gain(4 * 20.0 * Math.pow(300.0, 0.8), 0.8f, 0.05);
        System.out.printf("high-pass at 0.8: peak %.1f dB over its passband%n", bite);
        assertTrue(bite > 3);
        // engaging it does not drop the level (the ladder used to lose 2-3 dB at a touch), and the high-pass leaves
        // a loud sound clean in its passband (it used to squash the whole sound)
        double touch = gain(500, -0.02f);
        double loudPass = gain(4000, 0.5f, 0.5);
        System.out.printf("touch %.1f dB, loud high-pass passband %.1f dB%n", touch, loudPass);
        assertTrue(touch > -0.6 && Math.abs(loudPass) < 0.3);
        // extremes, loud: finite, bounded
        for (float s : new float[]{-1f, 1f}) {
            Sweep f = new Sweep(R);
            for (int i = 0; i < R; i++) {
                float x = (i / 37) % 2 == 0 ? 1.5f : -1.5f;
                f.process(x, -x, s);
                assertTrue(Math.abs(f.L) < 4 && Math.abs(f.R) < 4);
            }
        }
    }

    /**
     * Open and untouched the filter is not there at all (the sound comes out exactly as it went in, at no cost);
     * touched, it fades in and let go fades out with no click (no jump in the waveform's curvature).
     */
    @Test
    public void engagesWithoutClick() {
        int sr = 48000;
        Sweep sweep = new Sweep(sr);
        double pure = 0.5 * Math.pow(2 * Math.PI * 440 / sr, 2);
        double worst = 0;
        float a1 = 0, a2 = 0;
        float swept = 0.0f;
        for (int i = 0; i < 3 * sr; i++) {
            float x = (float) (0.5 * Math.sin(2 * Math.PI * 440 * i / sr));
            // a finger on the waveform, glided as Bitey glides it (Bites.Player)
            float target = i >= sr / 2 && i < sr ? -0.6f : 0.0f;
            swept += (target - swept) * (target == 0.0f ? 2.0e-4f : 1.2e-3f);
            if (Math.abs(swept) < 2.0e-4f && target == 0.0f) {
                swept = 0.0f;
            }
            sweep.process(x, x, swept);
            if (i < sr / 2 || i > 2 * sr) {
                assertEquals("open and resting, the sound is untouched", x, sweep.L, 0.0f);
            }
            if (i > 2) {
                worst = Math.max(worst, Math.abs(sweep.L - 2 * a1 + a2));
            }
            a2 = a1;
            a1 = sweep.L;
        }
        System.out.printf("sweep engaged and let go: worst curvature %.2f of the sine's own%n", worst / pure);
        assertTrue("a click when the filter engages or lets go: " + worst / pure, worst < 3 * pure);
    }
}
