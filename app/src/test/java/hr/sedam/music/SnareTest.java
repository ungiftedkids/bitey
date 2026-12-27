package hr.sedam.music;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Snare: a shell tone that rings on is closed after the hit; the crack and the wires stay; a tight snare is left. */
public class SnareTest {
    static final int R = 48000;

    /** A stereo snare: a 190 Hz body decaying with the given time constant, plus wires (noise, 60 ms). */
    static short[] snare(double body) {
        int n = (int) (0.6 * R);
        short[] pcm = new short[n * 2];
        java.util.Random random = new java.util.Random(5);
        for (int i = 0; i < n; i++) {
            double t = i / (double) R;
            double x = 0.6 * Math.exp(-t / body) * Math.sin(2.0 * Math.PI * 190.0 * t) + 0.3 * random.nextGaussian() * Math.exp(-t / 0.06);
            short s = Sample.quant((float) Math.max(-1.0, Math.min(1.0, x)));
            pcm[2 * i] = s;
            pcm[2 * i + 1] = s;
        }
        return pcm;
    }

    static float[] mono(short[] pcm) {
        float[] m = new float[pcm.length / 2];
        for (int i = 0; i < m.length; i++) {
            m[i] = (pcm[2 * i] + pcm[2 * i + 1]) / 65536.0f;
        }
        return m;
    }

    /** Level (dB) of the part over 2 kHz, from 0 to 50 ms. */
    static double wires(float[] x) {
        float[] high = new float[x.length];
        Desk.Biquad hp = Desk.Biquad.highPass(2000.0, 0.7, R);
        double sum = 0.0;
        for (int i = 0; i < x.length; i++) {
            high[i] = hp.run(x[i]);
            if (i < R / 20) {
                sum += high[i] * high[i];
            }
        }
        return 10.0 * Math.log10(sum + 1e-20);
    }

    @Test
    public void closesARingingBody() {
        short[] in = snare(0.35);
        short[] out = Snare.shape(in);
        float[] a = mono(in);
        float[] b = mono(out);
        double before = Snare.level(Snare.body(a), 0, 0.12f);
        double after = Snare.level(Snare.body(b), 0, 0.12f);
        double hit = Snare.level(Snare.body(b), 0, 0.01f) - Snare.level(Snare.body(a), 0, 0.01f);
        double wires = wires(b) - wires(a);
        float peakIn = 0.0f;
        float peakOut = 0.0f;
        for (int i = 0; i < in.length; i++) {
            peakIn = Math.max(peakIn, Math.abs(in[i]));
            peakOut = Math.max(peakOut, Math.abs(out[i]));
        }
        System.out.printf("Snare body at 120 ms %.1f -> %.1f dB, hit %+.2f dB, wires %+.2f dB%n", before, after, hit, wires);
        assertTrue("body not closed", after < before - 10.0);
        assertTrue("hit changed", Math.abs(hit) < 0.5);
        assertTrue("wires changed", Math.abs(wires) < 0.5);
        assertTrue("peak rose", peakOut <= peakIn + 2);
    }

    @Test
    public void leavesATightSnare() {
        short[] in = snare(0.02);
        assertSame(in, Snare.shape(in));
    }
}
