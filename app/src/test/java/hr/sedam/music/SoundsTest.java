package hr.sedam.music;

import static org.junit.Assert.assertTrue;

import java.io.FileInputStream;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * The Keys' 22 instruments: each plays, stays finite and near the others' loudness, and no two are alike in how
 * they start, hold, let go and in their spectrum (octave by octave, with their air over 8 kHz).
 */
public class SoundsTest {
    static final int SR = 48000;
    static final int HELD = SR * 3 / 2;
    static final int AFTER = SR;

    @BeforeClass
    public static void samples() throws Exception {
        Ivory.read(new FileInputStream("src/main/assets/ivory.bin"));
        Ivory.readTines(new FileInputStream("src/main/assets/tines.bin"));
    }

    /** A Cmaj7 chord held 1.5 s and let go, as the engine plays chord notes (no effects, no master). */
    static float[] play(int patch) {
        int model = Music.model(patch);
        int[] notes = {60, 64, 67, 71};
        Voice[] voices = new Voice[notes.length];
        for (int n = 0; n < notes.length; n++) {
            voices[n] = new Voice(SR);
            voices[n].on(notes[n], model, 0, 0.128f, 80, n + 1);
        }
        float[] out = new float[(HELD + AFTER) * 2];
        for (int i = 0; i < HELD + AFTER; i++) {
            if (i == HELD) {
                for (Voice v : voices) {
                    v.off();
                }
            }
            float spin = (float) Math.sin(2 * Math.PI * 0.3 * i / SR);
            for (Voice v : voices) {
                v.render(1.0f, spin, 0.5f);
                out[i * 2] += v.L;
                out[i * 2 + 1] += v.R;
            }
        }
        return out;
    }

    static double[] envelope(float[] x) {
        int w = SR / 200;
        double[] env = new double[x.length / 2 / w];
        for (int k = 0; k < env.length; k++) {
            double sum = 0;
            for (int i = k * w; i < (k + 1) * w; i++) {
                sum += x[i * 2] * x[i * 2] + x[i * 2 + 1] * x[i * 2 + 1];
            }
            env[k] = 10 * Math.log10(sum / (2 * w) + 1e-20);
        }
        return env;
    }

    /** Loudness, attack (ms to 6 dB under the peak), hold (dB at 1.2 s under the peak), let go (dB 0.3 s after), octaves. */
    static double[] features(float[] x) {
        double[] env = envelope(x);
        double peak = -400;
        for (int k = 0; k < HELD / (SR / 200); k++) {
            peak = Math.max(peak, env[k]);
        }
        int attack = 0;
        while (env[attack] < peak - 6) {
            attack++;
        }
        int off = HELD / (SR / 200);
        double hold = env[(int) (1.2 * 200)] - peak;
        double letGo = Math.max(-60, env[off + 60] - env[off - 1]);
        short[] pcm = new short[HELD * 2];
        double rms = 0;
        for (int i = 0; i < HELD * 2; i++) {
            pcm[i] = (short) Math.max(-32767, Math.min(32767, x[i] * 32767 * 4));
            rms += x[i] * x[i];
        }
        double[] oct = Balance.octaves(pcm);
        double mean = 0;
        for (int b = 2; b <= 7; b++) {
            mean += oct[b] / 6;
        }
        double[] f = new double[5 + 7];
        f[0] = 10 * Math.log10(rms / (HELD * 2));
        f[1] = attack * 5.0;
        f[2] = hold;
        f[3] = letGo;
        f[4] = Math.max(-40, oct[8] - mean);
        for (int b = 2; b <= 8; b++) {
            f[5 + b - 2] = Math.max(-40, oct[b] - mean);
        }
        return f;
    }

    static double distance(double[] a, double[] b) {
        double d = 0;
        double at = Math.log((a[1] + 2) / (b[1] + 2)) / Math.log(2);
        d += at * at;
        d += Math.pow((a[2] - b[2]) / 6, 2);
        d += Math.pow((a[3] - b[3]) / 10, 2);
        double spec = 0;
        for (int k = 4; k < a.length; k++) {
            spec += Math.pow((a[k] - b[k]) / 5, 2);
        }
        d += spec * 4 / (a.length - 4);
        return Math.sqrt(d);
    }

    @Test
    public void sounds() {
        int n = Music.PATCH.length;
        double[][] f = new double[n][];
        for (int p = 0; p < n; p++) {
            float[] x = play(p);
            for (float v : x) {
                assertTrue(Music.PATCH[p] + " is not finite", Float.isFinite(v));
            }
            f[p] = features(x);
            System.out.printf("%-13s %6.1f dB  attack %5.0f ms  hold %6.1f  let go %6.1f  air %6.1f | %s%n", Music.PATCH[p], f[p][0], f[p][1], f[p][2], f[p][3], f[p][4],
                    java.util.Arrays.toString(java.util.Arrays.stream(java.util.Arrays.copyOfRange(f[p], 5, 12)).map(v -> Math.round(v)).toArray()));
        }
        double[] loud = new double[n];
        for (int p = 0; p < n; p++) {
            loud[p] = f[p][0];
        }
        double[] sorted = loud.clone();
        java.util.Arrays.sort(sorted);
        double median = sorted[n / 2];
        double closest = 99;
        String pair = "";
        for (int a = 0; a < n; a++) {
            for (int b = a + 1; b < n; b++) {
                double d = distance(f[a], f[b]);
                if (d < closest) {
                    closest = d;
                    pair = Music.PATCH[a] + " / " + Music.PATCH[b];
                }
                if (d < 1.2) {
                    System.out.printf("alike: %s / %s %.2f%n", Music.PATCH[a], Music.PATCH[b], d);
                }
            }
        }
        System.out.printf("closest pair: %s %.2f; median loudness %.1f dB%n", pair, closest, median);
        // every instrument its own: none closer to another than this (a third of the way between the two pianos)
        assertTrue(pair + " sound alike: " + closest, closest > 1.15);
        for (int p = 0; p < n; p++) {
            System.out.printf("%s %+.1f dB from the median%n", Music.PATCH[p], loud[p] - median);
            assertTrue(Music.PATCH[p] + " is " + (loud[p] - median) + " dB from the others", Math.abs(loud[p] - median) < 4.0);
        }
    }

    /**
     * Chords played live through the whole engine, changed fast as on the joystick: no instrument may click (a jump
     * in the waveform's curvature 20 times over what came just before it). A Nylon Guitar note used to start with a
     * step (its pluck began at the triangle's corner).
     */
    @Test
    public void noClicks() {
        for (int p = 0; p < Music.PATCH.length; p++) {
            Music song = new Music();
            song.patch = p;
            song.beat.soloOff |= 1;
            song.beat.drumVol = 0;
            Engine engine = new Engine(SR);
            engine.input = new Music(song).ready();
            java.util.Random rnd = new java.util.Random(p);
            float[] out = new float[2];
            float a1 = 0.0f;
            float a2 = 0.0f;
            double mean = 1.0e-3;
            double worst = 0.0;
            int next = SR / 4;
            for (int f = 0; f < SR * 5; f++) {
                if (f == next) {
                    song.live = rnd.nextInt(7) * 10 + rnd.nextInt(9);
                    song.trigger++;
                    engine.input = new Music(song).ready();
                    next = f + SR / 30 + rnd.nextInt(SR / 3);
                }
                engine.render(out, 1);
                float d = Math.abs(out[0] - 2.0f * a1 + a2);
                if (f > SR / 8 && d > 0.03f) {
                    worst = Math.max(worst, d / mean);
                }
                mean += (d - mean) * 0.01;
                a2 = a1;
                a1 = out[0];
            }
            System.out.printf("%s: worst jump %.1f%n", Music.PATCH[p], worst);
            assertTrue(Music.PATCH[p] + " clicks: " + worst, worst < 20.0);
        }
    }
}
