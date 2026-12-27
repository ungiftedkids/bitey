package hr.sedam.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.FileInputStream;
import java.io.InputStream;
import org.junit.Test;

/**
 * The app's own sound, the old 12-bit samplers ({@link Machine}): clean and level in the body of the sound,
 * a softer top, 12-bit grain only where a sound gets quiet, never clipped, as loud to the ear, nothing moved in time.
 */
public class MachineTest {
    static short[] sine(double hz, double amp, int frames, double decay) {
        short[] pcm = new short[frames * 2];
        for (int i = 0; i < frames; i++) {
            double a = decay > 0 ? amp * Math.exp(-i / (decay * 48000)) : amp;
            short v = (short) Math.round(a * 32767 * Math.sin(2 * Math.PI * hz * i / 48000));
            pcm[i * 2] = v;
            pcm[i * 2 + 1] = v;
        }
        return pcm;
    }

    /**
     * The tone at {@code hz} (fading with {@code decay} seconds) fitted in [from, from + n) of the left channel:
     * its amplitude before the fade, its amplitude in the window, and the RMS of everything else there.
     */
    static double[] fit(short[] pcm, double hz, int from, int n, double decay) {
        double ss = 0, cc = 0, sc = 0, sy = 0, cy = 0;
        for (int i = from; i < from + n; i++) {
            double e = decay > 0 ? Math.exp(-i / (decay * 48000)) : 1;
            double s = Math.sin(2 * Math.PI * hz * i / 48000) * e;
            double c = Math.cos(2 * Math.PI * hz * i / 48000) * e;
            double y = pcm[i * 2] / 32768.0;
            ss += s * s;
            cc += c * c;
            sc += s * c;
            sy += s * y;
            cy += c * y;
        }
        double det = ss * cc - sc * sc;
        double a = (sy * cc - cy * sc) / det;
        double b = (cy * ss - sy * sc) / det;
        double tone = 0, rest = 0;
        for (int i = from; i < from + n; i++) {
            double e = decay > 0 ? Math.exp(-i / (decay * 48000)) : 1;
            double t = (a * Math.sin(2 * Math.PI * hz * i / 48000) + b * Math.cos(2 * Math.PI * hz * i / 48000)) * e;
            double r = pcm[i * 2] / 32768.0 - t;
            tone += t * t;
            rest += r * r;
        }
        return new double[]{Math.hypot(a, b), Math.sqrt(2 * tone / n), Math.sqrt(rest / n)};
    }

    static double db(double v) {
        return 20 * Math.log10(Math.max(v, 1e-12));
    }

    static double top(short[] pcm) {
        Desk.Biquad high = Desk.Biquad.highPass(10000, 0.7071, 48000);
        double sum = 0;
        for (int i = 0; i < pcm.length; i += 2) {
            double v = high.run(pcm[i] / 32768f);
            sum += v * v;
        }
        return sum;
    }

    static int peak(short[] pcm) {
        int peak = 0;
        for (short s : pcm) {
            peak = Math.max(peak, Math.abs(s));
        }
        return peak;
    }

    /** Lag (frames) of b against a by cross-correlation over the first 100 ms. */
    static int lag(short[] a, short[] b) {
        int n = Math.min(a.length / 2, 4800);
        int best = 0;
        double most = -1e300;
        for (int lag = -8; lag <= 8; lag++) {
            double sum = 0;
            for (int i = 8; i < n - 8; i++) {
                sum += (double) a[i * 2] * b[(i + lag) * 2];
            }
            if (sum > most) {
                most = sum;
                best = lag;
            }
        }
        return best;
    }

    @Test
    public void tonesThroughTheMachines() {
        for (Machine.Model model : new Machine.Model[]{Machine.DRUMS, Machine.SAMPLER}) {
            String name = model == Machine.DRUMS ? "drums" : "sampler";
            // a low and a middle tone alone, then a bright tone next to a louder middle one (as in real sounds)
            double[] low = fit(Machine.convert(sine(200, 0.5, 24000, 0), model), 200, 4800, 9600, 0);
            double[] mid = fit(Machine.convert(sine(1000, 0.5, 24000, 0), model), 1000, 4800, 9600, 0);
            short[] pair = sine(1000, 0.4, 24000, 0);
            short[] bright = sine(10000, 0.1, 24000, 0);
            for (int i = 0; i < pair.length; i++) {
                pair[i] += bright[i];
            }
            double[] high = fit(Machine.convert(pair, model), 10000, 4800, 9600, 0);
            System.out.printf("%s: 200 Hz %.2f dB, 1 kHz %.2f dB (rest %.1f dB), 10 kHz %.2f dB%n", name,
                    db(low[0] / 0.5), db(mid[0] / 0.5), db(mid[2] / mid[1]), db(high[0] / 0.1));
            assertEquals(name + " 200 Hz", 0, db(low[0] / 0.5), 0.5);
            assertEquals(name + " 1 kHz", 0, db(mid[0] / 0.5), 0.5);
            assertTrue(name + " clean when loud", db(mid[2] / mid[1]) < -60);
            assertTrue(name + " softer top", db(high[0] / 0.1) < -1.0 && db(high[0] / 0.1) > -6.0);

            // a fading tone: clean while loud, the 12-bit grain only as it gets quiet
            short[] fade = Machine.convert(sine(440, 0.9, 144000, 0.4), model);
            double[] loud = fit(fade, 440, 9600, 4800, 0.4);
            double[] quiet = fit(fade, 440, 115200, 4800, 0.4);
            System.out.printf("%s: fading tone, noise %.0f dB under it while loud, %.0f dB at -57 dB%n", name,
                    db(loud[2] / loud[1]), db(quiet[2] / quiet[1]));
            assertTrue(name + " loud part clean", db(loud[2] / loud[1]) < -60);
            assertTrue(name + " 12-bit grain in the tail", db(quiet[2] / quiet[1]) > -40);
        }
    }

    @Test
    public void theKitThroughTheDrumMachine() throws Exception {
        long time = 0;
        boolean failed = false;
        for (int pad = 0; pad < 8; pad++) {
            Sample source;
            try (InputStream in = new FileInputStream("src/main/assets/kit/" + Beat.LABEL[pad] + ".wav")) {
                source = Sample.wav(in, Beat.LABEL[pad]);
            }
            long t0 = System.nanoTime();
            Sample made = Machine.drum(source);
            time += System.nanoTime() - t0;
            assertEquals(source.clean.length, made.clean.length);
            float[] a = new float[source.clean.length];
            float[] b = new float[made.clean.length];
            for (int i = 0; i < a.length; i++) {
                a[i] = source.clean[i] / 32768f;
                b[i] = made.clean[i] / 32768f;
            }
            double level = db(Math.sqrt(Machine.audible(b) / Machine.audible(a)));
            double darker = top(source.clean) > 0 ? db(Math.sqrt(top(made.clean) / top(source.clean))) : 0;
            int lag = lag(source.clean, made.clean);
            System.out.printf("%-6s level %.2f dB, top %.1f dB, peak %.2f -> %.2f, lag %d%n", Beat.LABEL[pad], level,
                    darker, peak(source.clean) / 32768.0, peak(made.clean) / 32768.0, lag);
            failed |= Math.abs(level) > 1.5 || darker > 0.5 || peak(made.clean) > 0.951 * 32768 || Math.abs(lag) > 2;
        }
        assertTrue("a pad came out louder or quieter to the ear, brighter, clipped or moved", !failed);
        System.out.println("kit through the drum machine in " + time / 1000000 + " ms");
        // the kit made on the worker keeps the machine's sound and only warms it again when the amount changes
        Sample[] kit = new Sample[8];
        for (int pad = 0; pad < 8; pad++) {
            try (InputStream in = new FileInputStream("src/main/assets/kit/" + Beat.LABEL[pad] + ".wav")) {
                kit[pad] = Sample.wav(in, Beat.LABEL[pad]);
            }
        }
        Warm.Kit hot = Warm.kit(kit, null, 60);
        Warm.Kit again = Warm.kit(kit, hot, 40);
        assertTrue(again.machine[2] == hot.machine[2]);
        assertTrue(again.to[2] != hot.to[2]);
        Beat beat = new Beat();
        beat.samples = kit;
        beat.hot = hot;
        beat.warmOn = true;
        assertTrue(beat.sound(2) == hot.to[2]);
        beat.warmOn = false;
        assertTrue(beat.sound(2) == hot.machine[2]);
    }

    @Test
    public void liveChordsThroughTheSampler() {
        Machine.Live live = new Machine.Live(48000);
        short[] fade = sine(440, 0.3, 144000, 0.4);
        short[] out = new short[fade.length];
        for (int i = 0; i < fade.length / 2; i++) {
            live.process(fade[i * 2] / 32768f, fade[i * 2 + 1] / 32768f);
            out[i * 2] = Sample.quant(live.L);
            out[i * 2 + 1] = Sample.quant(live.R);
        }
        double[] loud = fit(out, 440, 9600, 4800, 0.4);
        double[] quiet = fit(out, 440, 115200, 4800, 0.4);
        System.out.printf("live: level %.2f dB, noise %.0f dB under it while loud, %.0f dB in the tail%n",
                db(loud[0] / 0.3), db(loud[2] / loud[1]), db(quiet[2] / quiet[1]));
        assertEquals(0, db(loud[0] / 0.3), 0.3);
        assertTrue(db(loud[2] / loud[1]) < -60);
        assertTrue(db(quiet[2] / quiet[1]) > -50);
    }
}
