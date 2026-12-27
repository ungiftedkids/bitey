package hr.sedam.music;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Kick: a pure sub boom gets its knock and a beater click (heard on small speakers) and a shorter tail; a kick that knocks is left. */
public class KickTest {
    static final int R = 48000;

    /** A stereo kick: a sine falling from 150 to 55 Hz, decaying with the given time constant, plus optional noise. */
    static short[] kick(double decay, double knock) {
        int n = (int) (0.7 * R);
        short[] pcm = new short[n * 2];
        double phase = 0.0;
        java.util.Random random = new java.util.Random(3);
        for (int i = 0; i < n; i++) {
            double t = i / (double) R;
            double hz = 55.0 + 95.0 * Math.exp(-t / 0.012);
            phase += 2.0 * Math.PI * hz / R;
            double x = 0.85 * Math.exp(-t / decay) * (Math.sin(phase) + knock * Math.signum(Math.sin(phase * 3.0)) * 0.5)
                    + knock * 0.1 * random.nextGaussian() * Math.exp(-t / 0.03);
            short s = Sample.quant((float) Math.max(-1.0, Math.min(1.0, x)));
            pcm[2 * i] = s;
            pcm[2 * i + 1] = s;
        }
        return pcm;
    }

    static double band(short[] pcm, int from, int to, boolean high) {
        Desk.Biquad a = Desk.Biquad.highPass(250.0, 0.5412, R);
        Desk.Biquad b = Desk.Biquad.highPass(250.0, 1.3066, R);
        double sum = 0.0;
        for (int i = 0; i < to; i++) {
            float x = pcm[2 * i] / 32768.0f;
            float y = high ? b.run(a.run(x)) : x;
            if (i >= from) {
                sum += y * y;
            }
        }
        return 10.0 * Math.log10(sum + 1e-12);
    }

    static float peak(short[] pcm) {
        int p = 0;
        for (short s : pcm) {
            p = Math.max(p, Math.abs((int) s));
        }
        return p / 32768.0f;
    }

    /** 2.5-7 kHz in the first 20 ms against all of it (dB). */
    static double click(short[] pcm) {
        Desk.Biquad a = Desk.Biquad.highPass(2500.0, 0.5412, R);
        Desk.Biquad b = Desk.Biquad.highPass(2500.0, 1.3066, R);
        Desk.Biquad c = Desk.Biquad.lowPass(7000.0, 0.7, R);
        double all = 0.0;
        double band = 0.0;
        for (int i = 0; i < R / 50; i++) {
            float x = pcm[2 * i] / 32768.0f;
            float y = c.run(b.run(a.run(x)));
            all += x * x;
            band += y * y;
        }
        return 10.0 * Math.log10(band / all);
    }

    @Test
    public void kick() {
        short[] boom = kick(0.25, 0.0);
        short[] shaped = Kick.shape(boom);
        int body0 = R * 15 / 1000;
        int body1 = R * 150 / 1000;
        double before = band(boom, body0, body1, true) - band(boom, body0, body1, false);
        double after = band(shaped, body0, body1, true) - band(shaped, body0, body1, false);
        double tailBefore = band(boom, R * 300 / 1000, R * 500 / 1000, false);
        double tailAfter = band(shaped, R * 300 / 1000, R * 500 / 1000, false);
        System.out.printf("kick: body over 250 Hz %.1f -> %.1f dB; tail 300-500 ms %.1f dB; peak %.3f -> %.3f%n",
                before, after, tailAfter - tailBefore, peak(boom), peak(shaped));
        assertTrue("no knock added", after > before + 4.0);
        assertTrue("knock too loud", after < -9.0);
        assertTrue("the tail is not closed", tailAfter < tailBefore - 3.0);
        assertTrue("louder peak", peak(shaped) <= peak(boom) + 1.0e-3f);
        // the beater: a bright tick in the first 20 ms, heard but not a snap
        double click = click(shaped) ;
        System.out.printf("kick: beater 2.5-7 kHz in the first 20 ms %.1f -> %.1f dB%n", click(boom), click);
        assertTrue("no click", click > -24.0 && click(boom) < -40.0);
        assertTrue("click too loud", click < -12.0);

        // a short kick that already knocks is left exactly as it is
        short[] tight = kick(0.035, 1.0);
        assertSame(tight, Kick.shape(tight));
    }
}
