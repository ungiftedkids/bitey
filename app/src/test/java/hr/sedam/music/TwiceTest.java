package hr.sedam.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The 2× oversampler around every saturator: silent in silence, flat in the band, and it really stops aliasing. */
public class TwiceTest {
    static final int R = 48000;

    static float shape(float x) {
        return Desk.soft(x, 2.0f);
    }

    /** Level (dB) of one frequency in a signal (Goertzel, Hann window). */
    static double level(float[] x, double hz) {
        double w = 2.0 * Math.PI * hz / R;
        double c = 2.0 * Math.cos(w);
        double s1 = 0.0;
        double s2 = 0.0;
        for (int i = 0; i < x.length; i++) {
            double win = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / (x.length - 1));
            double s0 = x[i] * win + c * s1 - s2;
            s2 = s1;
            s1 = s0;
        }
        double power = s1 * s1 + s2 * s2 - c * s1 * s2;
        return 10.0 * Math.log10(power + 1e-30);
    }

    static float[] sine(double hz, float amp, int n) {
        float[] x = new float[n];
        for (int i = 0; i < n; i++) {
            x[i] = (float) (amp * Math.sin(2.0 * Math.PI * hz * i / R));
        }
        return x;
    }

    @Test
    public void silenceStaysSilent() {
        Twice t = new Twice();
        for (int i = 0; i < 4800; i++) {
            t.up(0.0f);
            assertEquals(0.0f, t.down(shape(t.a), shape(t.b)), 0.0f);
        }
    }

    @Test
    public void flatInTheBand() {
        for (double hz : new double[]{100.0, 1000.0, 8000.0, 15000.0, 19000.0}) {
            Twice t = new Twice();
            float[] in = sine(hz, 0.5f, R / 2);
            float[] out = new float[in.length];
            for (int i = 0; i < in.length; i++) {
                t.up(in[i]);
                out[i] = t.down(t.a, t.b);
            }
            double db = level(java.util.Arrays.copyOfRange(out, 4800, out.length), hz) - level(java.util.Arrays.copyOfRange(in, 4800, in.length), hz);
            System.out.printf("Twice %5.0f Hz: %+.3f dB%n", hz, db);
            assertTrue(hz + " Hz moved " + db + " dB", Math.abs(db) < 0.05);
        }
    }

    @Test
    public void stopsAliasing() {
        // a 9 kHz tone driven hard: its 5th harmonic (45 kHz) folds to 3 kHz at 48 kHz, but not at 2x
        float[] in = sine(9000.0, 0.9f, R / 2);
        float[] plain = new float[in.length];
        float[] twice = new float[in.length];
        Twice t = new Twice();
        for (int i = 0; i < in.length; i++) {
            plain[i] = shape(in[i]);
            t.up(in[i]);
            twice[i] = t.down(shape(t.a), shape(t.b));
            assertTrue(Float.isFinite(twice[i]));
        }
        double tonePlain = level(plain, 9000.0);
        double aliasPlain = level(plain, 3000.0) - tonePlain;
        double aliasTwice = level(twice, 3000.0) - level(twice, 9000.0);
        System.out.printf("Twice alias at 3 kHz: plain %.1f dB, 2x %.1f dB%n", aliasPlain, aliasTwice);
        assertTrue("alias plain " + aliasPlain + " 2x " + aliasTwice, aliasTwice < aliasPlain - 25.0);
        // and nothing breaks at absurd levels
        Twice big = new Twice();
        for (int i = 0; i < 1000; i++) {
            big.up(i % 2 == 0 ? 1.0e6f : -1.0e6f);
            assertTrue(Float.isFinite(big.down(shape(big.a), shape(big.b))));
        }
    }
}
