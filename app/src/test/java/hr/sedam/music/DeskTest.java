package hr.sedam.music;

import static org.junit.Assert.assertTrue;

import java.io.FileInputStream;
import java.io.InputStream;
import org.junit.Test;

/** The mixing desk: clean when quiet, punch kept, a room you can hear but that stays back, no peak over the ceiling. */
public class DeskTest {
    static final int R = 48000;

    static Sample[] kit() throws Exception {
        Sample[] kit = new Sample[8];
        for (int pad = 0; pad < 8; pad++) {
            try (InputStream in = new FileInputStream("src/main/assets/kit/" + Beat.LABEL[pad] + ".wav")) {
                kit[pad] = Sample.wav(in, Beat.LABEL[pad]);
            }
        }
        return kit;
    }

    /** Harmonics 2–10 over the fundamental of a steady sine (Blackman window, last half second). */
    static double thd(float[] x, double hz) {
        int n = R / 2;
        double fundamental = 0;
        double harmonics = 0;
        for (int k = 1; k <= 10; k++) {
            double re = 0;
            double im = 0;
            for (int i = 0; i < n; i++) {
                double w = 0.42 - 0.5 * Math.cos(2 * Math.PI * i / n) + 0.08 * Math.cos(4 * Math.PI * i / n);
                double phase = 2 * Math.PI * hz * k * i / R;
                re += x[x.length - n + i] * w * Math.cos(phase);
                im += x[x.length - n + i] * w * Math.sin(phase);
            }
            double power = re * re + im * im;
            if (k == 1) {
                fundamental = power;
            } else {
                harmonics += power;
            }
        }
        return Math.sqrt(harmonics / fundamental);
    }

    @Test
    public void drumBusIsCleanWhenQuiet() {
        for (double hz : new double[] {80, 1000}) {
            Beat beat = new Beat();
            beat.mode = 0;
            Master master = new Master(R);
            Drums drums = new Drums(R);
            float[] out = new float[R];
            for (int i = 0; i < R; i++) {
                float x = 0.05f * (float) Math.sin(2 * Math.PI * hz * i / R);
                drums.padL[7] = x;
                drums.padR[7] = x;
                master.mix(beat, 0, 0, 0, 0, drums, 0, 0, 90f / R / 60);
                out[i] = master.L;
            }
            double d = thd(out, hz);
            System.out.printf("drum bus THD at -26 dBFS, %.0f Hz: %.3f%%%n", hz, d * 100);
            assertTrue("drum bus distorts quiet sounds: " + d, d < 0.004);
        }
    }

    @Test
    public void limiterHoldsTheCeiling() {
        Desk desk = new Desk(R);
        java.util.Random rnd = new java.util.Random(5);
        float peak = 0;
        for (int i = 0; i < 4 * R; i++) {
            float burst = (i / 4800) % 3 == 0 ? 3.0f : 0.3f;
            desk.master((float) rnd.nextGaussian() * burst, (float) rnd.nextGaussian() * burst);
            assertTrue(Float.isFinite(desk.outL) && Float.isFinite(desk.outR));
            peak = Math.max(peak, Math.max(Math.abs(desk.outL), Math.abs(desk.outR)));
        }
        assertTrue("peak " + peak, peak <= Desk.CEILING + 1e-6f);
        assertTrue("the limiter works: " + peak, peak > 0.8f);
    }

    @Test
    public void roomStaysBehindTheSnare() throws Exception {
        Sample snare = kit()[1];
        Desk.Room room = new Desk.Room(R);
        double dry = 0;
        double wet = 0;
        float level = 0.5f + 0.6f * 0.72f;
        for (int i = 0; i < R; i++) {
            float x = i * 2 < snare.clean.length ? snare.clean[i * 2] / 32768f : 0f;
            room.process(Desk.SEND[1] * 2 * x * 0.5f);
            dry += x * x;
            wet += room.L * level * room.L * level;
        }
        double under = 10 * Math.log10(dry / wet);
        System.out.printf("room %.1f dB under the snare%n", under);
        assertTrue("room level " + under, under > 12 && under < 20);
    }

    /** The real kit through the whole engine: the hits keep their punch and nothing passes the ceiling. */
    @Test
    public void kitKeepsItsPunch() throws Exception {
        Music m = new Music();
        m.beat.samples = kit();
        m.beat.groove(0);
        m.beat.keyVol = 0;
        m.run = true;
        Engine e = new Engine(R);
        e.input = m.ready();
        float[] frame = new float[2];
        double rawSum = 0;
        double outSum = 0;
        float rawPeak = 0;
        float outPeak = 0;
        for (int i = 0; i < 6 * R; i++) {
            e.render(frame, 1);
            if (i < R) {
                continue;
            }
            rawSum += e.drums.left * e.drums.left;
            outSum += frame[0] * frame[0];
            rawPeak = Math.max(rawPeak, Math.abs(e.drums.left));
            outPeak = Math.max(outPeak, Math.max(Math.abs(frame[0]), Math.abs(frame[1])));
        }
        double rawCrest = 20 * Math.log10(rawPeak / Math.sqrt(rawSum / (5 * R)));
        double outCrest = 20 * Math.log10(outPeak / Math.sqrt(outSum / (5 * R)));
        System.out.printf("crest raw %.1f dB, out %.1f dB, peak %.3f%n", rawCrest, outCrest, outPeak);
        assertTrue("punch lost: " + rawCrest + " -> " + outCrest, outCrest > rawCrest - 1.5);
        assertTrue("peak " + outPeak, outPeak <= Desk.CEILING + 1e-6f);
    }

    /** The overheads open the kit's top in the sides only: a centred hat gets wide, a kick stays in the middle. */
    @Test
    public void overheadsWidenTheTopOnly() {
        for (int pad : new int[] {0, 2}) {
            Desk desk = new Desk(R);
            java.util.Random rnd = new java.util.Random(9);
            float[] l = new float[8];
            float[] r = new float[8];
            double sl = 0, sr = 0, slr = 0;
            for (int i = 0; i < R; i++) {
                int t = i % (R / 4);
                float x = pad == 0 ? (float) (0.5 * Math.sin(2 * Math.PI * 55 * t / R) * Math.exp(-t / 4800.0))
                        : (float) (0.2 * rnd.nextGaussian() * Math.exp(-t / 1500.0));
                l[pad] = x;
                r[pad] = x;
                desk.drums(l, r, 1.0f, 0.0f, 0.0f, 0.0f);
                sl += desk.L * desk.L;
                sr += desk.R * desk.R;
                slr += desk.L * desk.R;
            }
            double corr = slr / Math.sqrt(sl * sr);
            System.out.printf("pad %d in the middle: left/right correlation %.2f%n", pad, corr);
            assertTrue(pad == 0 ? corr > 0.99 : corr < 0.9 && corr > 0.2);
        }
    }
}
