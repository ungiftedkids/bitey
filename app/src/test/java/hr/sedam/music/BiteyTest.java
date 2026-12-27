package hr.sedam.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;
import org.junit.Test;

/** Bitey's ear and stretch (Chop, Stretch) on drum loops made here with known tempo and hits. */
public class BiteyTest {
    static final int R = 48000;

    /** A drum loop: kick, snare on 2 and 4, hats on eighths and some sixteenths; optional pad chord, swing and tail. */
    static short[] loop(float bpm, int bars, long seed, List<Integer> hits, boolean pad, double swing, double tail) {
        return loop(bpm, bars, seed, hits, new ArrayList<>(), pad, swing, tail);
    }

    /** As above; kinds gets each hit's sound: 0 hat, 1 kick, 2 snare. */
    static short[] loop(float bpm, int bars, long seed, List<Integer> hits, List<Integer> kinds, boolean pad, double swing, double tail) {
        Random rnd = new Random(seed);
        double six = 60.0 * R / (4 * bpm);
        int len = (int) Math.round(bars * 16 * six + tail * R);
        float[] l = new float[len];
        float[] r = new float[len];
        int[][] patterns = {{1, 0, 0, 0, 2, 0, 0, 1, 0, 0, 1, 0, 2, 0, 0, 0}, {1, 0, 0, 1, 2, 0, 1, 0, 0, 1, 1, 0, 2, 0, 0, 1}};
        int[] pattern = patterns[rnd.nextInt(patterns.length)];
        for (int s = 0; s < bars * 16; s++) {
            int at = (int) Math.round(s * six + (s % 2 == 1 ? swing * six : 0));
            int kind = pattern[s % 16];
            boolean hat = s % 2 == 0 || rnd.nextFloat() < 0.4f;
            if (kind == 0 && !hat) {
                continue;
            }
            hits.add(at);
            kinds.add(kind);
            float amp = 0.5f + 0.5f * rnd.nextFloat();
            if (kind == 1) {
                for (int n = 0; n < R / 2 && at + n < len; n++) {
                    double t = n / (double) R;
                    float v = (float) (Math.sin(2 * Math.PI * (50 * t + 3 * (1 - Math.exp(-t * 30)))) * Math.exp(-t * 9) * amp * Math.min(1, (R / 2 - n) / 2400.0));
                    l[at + n] += v;
                    r[at + n] += v;
                }
            } else if (kind == 2) {
                for (int n = 0; n < R / 3 && at + n < len; n++) {
                    double t = n / (double) R;
                    float v = (float) ((rnd.nextGaussian() * 0.4 + Math.sin(2 * Math.PI * 190 * t) * 0.5) * Math.exp(-t * 18) * amp * Math.min(1, (R / 3 - n) / 2400.0));
                    l[at + n] += v * 0.9f;
                    r[at + n] += v;
                }
            } else {
                float previous = 0;
                for (int n = 0; n < R / 20 && at + n < len; n++) {
                    float w = (float) rnd.nextGaussian();
                    float v = (float) ((w - previous) * 0.15 * Math.exp(-n / (double) R * 60) * amp);
                    previous = w;
                    l[at + n] += v;
                    r[at + n] += v * 0.8f;
                }
            }
        }
        if (pad) {
            for (int n = 0; n < len; n++) {
                double t = n / (double) R;
                double v = 0;
                for (double f : new double[]{220, 261.6, 329.6, 392}) {
                    v += Math.sin(2 * Math.PI * f * t) * 0.06;
                }
                l[n] += (float) v;
                r[n] += (float) v;
            }
        }
        float peak = 1e-6f;
        for (int n = 0; n < len; n++) {
            peak = Math.max(peak, Math.max(Math.abs(l[n]), Math.abs(r[n])));
        }
        short[] pcm = new short[len * 2];
        for (int n = 0; n < len; n++) {
            pcm[2 * n] = (short) Math.round(l[n] / peak * 29000);
            pcm[2 * n + 1] = (short) Math.round(r[n] / peak * 29000);
        }
        return pcm;
    }

    static int distance(TreeSet<Integer> hits, int frame) {
        Integer below = hits.floor(frame);
        Integer above = hits.ceiling(frame);
        return Math.min(below == null ? Integer.MAX_VALUE : frame - below, above == null ? Integer.MAX_VALUE : above - frame);
    }

    /**
     * Every bite is a one-shot for finger drumming: its hit untouched, its tail faded to silence before the next
     * hit with no step; and the 8 bites are like a kit (a kick, a snare and a hat each start one).
     */
    @Test
    public void bitesHaveWholeHitsAndShapedTails() {
        int kits = 0;
        int loops = 0;
        for (float bpm : new float[]{84, 100, 120, 140}) {
            for (int variant = 0; variant < 4; variant++) {
                List<Integer> list = new ArrayList<>();
                List<Integer> kinds = new ArrayList<>();
                short[] pcm = loop(bpm, 1, (long) bpm * 7 + variant, list, kinds, variant % 2 == 1, variant >= 2 ? 0.12 : 0, variant == 3 ? 0.25 : 0);
                Chop.Map map = Chop.analyse(pcm);
                short[] shaped = Chop.shape(pcm, map);
                assertEquals(pcm.length, shaped.length);
                boolean[] kind = new boolean[3];
                for (int i = 0; i < Chop.BITES; i++) {
                    int a = map.cuts[i];
                    int b = map.cuts[i + 1];
                    if (b - a < 64) {
                        continue;
                    }
                    for (int f = a + 16; f < a + Math.min(960, (b - a) / 3); f++) {
                        assertEquals("bite " + i + " hit changed at " + (f - a), pcm[2 * f], shaped[2 * f]);
                    }
                    assertEquals("bite " + i + " not silent before the next", 0, shaped[2 * (b - 1)]);
                    int end = b - 1;
                    while (end > a && shaped[2 * end] == 0 && shaped[2 * end + 1] == 0) {
                        end--;
                    }
                    int peak = 1;
                    for (int f = a; f < b; f++) {
                        peak = Math.max(peak, Math.abs(pcm[2 * f]));
                    }
                    for (int f = Math.max(a, end - 24); f <= end; f++) {
                        assertTrue("bite " + i + " tail ends with a step", Math.abs(shaped[2 * f]) < 0.05 * peak);
                    }
                    for (int k = 0; k < list.size(); k++) {
                        if (Math.abs(list.get(k) - a) < 96) {
                            kind[kinds.get(k)] = true;
                        }
                    }
                }
                loops++;
                if (kind[0] && kind[1] && kind[2]) {
                    kits++;
                }
            }
        }
        System.out.println("kick, snare and hat among the bites in " + kits + " of " + loops + " loops");
        assertTrue(kits >= loops - 1);
    }

    @Test
    public void tempoHitsAndBites() {
        int right = 0;
        int cases = 0;
        int found = 0;
        int onsets = 0;
        int real = 0;
        long error = 0;
        int worst = 0;
        for (float bpm : new float[]{72, 84, 90, 93, 110, 120, 128, 140, 160}) {
            for (int bars = 1; bars <= 2; bars++) {
                for (int variant = 0; variant < 4; variant++) {
                    if (bars * 240.0 / bpm > 5.9) {
                        continue;
                    }
                    List<Integer> list = new ArrayList<>();
                    short[] pcm = loop(bpm, bars, (long) bpm * 100 + bars * 10 + variant, list, variant % 2 == 1, variant >= 2 ? 0.12 : 0, variant == 3 ? 0.25 : 0);
                    TreeSet<Integer> hits = new TreeSet<>(list);
                    Chop.Map map = Chop.analyse(pcm);
                    Chop.follow(map, bpm * 1.05f, pcm.length / 2);
                    cases++;
                    if (Math.abs(map.bpm / bpm - 1) < 0.01) {
                        right++;
                    }
                    for (int o : map.onsets) {
                        int d = distance(hits, o);
                        if (d < 96) { // 2 ms
                            found++;
                            error += d;
                            worst = Math.max(worst, d);
                        }
                    }
                    onsets += map.onsets.length;
                    real += hits.size();
                    assertEquals(0, map.cuts[0]);
                    assertEquals(pcm.length / 2, map.cuts[Chop.BITES]);
                    for (int i = 1; i < Chop.BITES; i++) {
                        assertTrue("bite " + i + " starts on a hit at " + bpm, distance(hits, map.cuts[i]) < 96);
                        assertTrue(map.cuts[i] > map.cuts[i - 1]);
                    }
                }
            }
        }
        System.out.printf("tempo %d/%d, hits found %d of %d real (%d onsets), mean error %.2f ms, worst %.2f ms%n",
                right, cases, found, real, onsets, error * 1000.0 / found / R, worst * 1000.0 / R);
        assertTrue("tempo right in " + right + " of " + cases, right >= cases - 1);
        assertTrue("precision " + found + "/" + onsets, found >= 0.85 * onsets);
        assertTrue("recall " + found + "/" + real, found >= 0.85 * real);
    }

    @Test
    public void stretchKeepsPitchAndLength() {
        short[] sine = new short[2 * R * 2];
        for (int n = 0; n < 2 * R; n++) {
            short v = (short) (Math.sin(2 * Math.PI * 220 * n / (double) R) * 20000);
            sine[2 * n] = v;
            sine[2 * n + 1] = v;
        }
        for (double k : new double[]{0.7, 1.3}) {
            int length = (int) (2 * R * k);
            short[] out = Stretch.piece(sine, 0, 2 * R, length);
            assertEquals(length * 2, out.length);
            int crossings = 0;
            for (int n = R / 10 + 1; n < length - R / 10; n++) {
                if (out[2 * n - 2] < 0 && out[2 * n] >= 0) {
                    crossings++;
                }
            }
            double hz = crossings / ((length - R / 5 - 1) / (double) R);
            assertEquals(220.0, hz, 1.0);
        }
    }

    @Test
    public void fitPutsALoopOnTheSongTempo() {
        for (float[] pair : new float[][]{{90, 120}, {120, 90}, {100, 84}}) {
            short[] pcm = loop(pair[0], 2, 7, new ArrayList<>(), true, 0, 0);
            Chop.Map map = Chop.analyse(pcm);
            int[] cuts = map.cuts.clone();
            short[] fitted = Stretch.fit(pcm, cuts, map.sixteenths, pair[1], map.onsets);
            assertEquals(2 * 240.0 / pair[1], fitted.length / 2.0 / R, 0.001);
            // the tempo of the fitted loop, as the song's or its half/double (a tempo is only known up to that)
            float bpm = Chop.analyse(fitted).bpm;
            while (bpm > pair[1] * 1.41f) {
                bpm /= 2.0f;
            }
            while (bpm < pair[1] / 1.41f) {
                bpm *= 2.0f;
            }
            assertEquals(pair[1], bpm, pair[1] * 0.005);
        }
    }

    static Bites loaded(float loopBpm, int songBpm) throws Exception {
        short[] pcm = loop(loopBpm, 2, 7, new ArrayList<>(), true, 0, 0);
        float[] data = new float[pcm.length];
        for (int i = 0; i < pcm.length; i++) {
            data[i] = pcm[i] / 32768.0f;
        }
        Bites bites = new Bites();
        bites.sample = Sample.prepare("loop", data, pcm.length / 2, 2, R, false);
        bites.chop = Bites.Cut.analyse(bites.sample, songBpm);
        bites.fit = bites.chop.fit(songBpm);
        bites.found = Math.round(bites.chop.map.bpm * 100);
        return bites;
    }

    @Test
    public void loadLaysOutAndPlaysFlavoursAndFingers() throws Exception {
        Bites bites = loaded(100, 120);
        assertEquals(100, bites.chop.map.bpm, 1.0);
        assertEquals(120, bites.fit.bpm);
        assertTrue(bites.play() == bites.fit);
        bites.sync = false;
        assertTrue(bites.play() == bites.chop);
        bites.sync = true;

        // home pattern: bite 1 on step 1, every bite on its own step, two bars = pages A and B
        bites.layout();
        assertEquals(1, bites.cells[0]);
        assertEquals(3, bites.pages);
        int placed = 0;
        for (int c : bites.cells) {
            placed += c > 0 ? 1 : 0;
        }
        assertEquals(8, placed);

        // a bite's channel: it sounds; an octave down lasts twice as long; a short decay cuts it; panned hard
        // left the right side is silent; a reverb send reaches the rack
        Music music = new Music();
        music.bpm = 120;
        music.bites = bites;
        int plain = heard(music, 1);
        assertTrue("bite is silent", plain > 500);
        bites.pitch[1] = -12;
        int low = heard(music, 1);
        bites.pitch[1] = 0;
        assertTrue("octave down " + low + " vs " + plain, low > plain * 1.6);
        bites.strips.decay[1] = 0;
        int cut = heard(music, 1);
        bites.strips.decay[1] = 100;
        assertTrue("decay 0 " + cut + " vs " + plain, cut < plain * 0.5 && cut > 200);
        bites.strips.pan[1] = 0;
        bites.strips.rev[1] = 60;
        Bites.Player panned = new Bites.Player(R);
        panned.trigger(music, Bites.cell(1), true);
        float left = 0;
        float right = 0;
        float sent = 0;
        for (int i = 0; i < R / 4; i++) {
            panned.render(music);
            left += Math.abs(panned.l);
            right += Math.abs(panned.r);
            sent += Math.abs(panned.bank.revL);
        }
        bites.strips.pan[1] = 50;
        bites.strips.rev[1] = 0;
        assertTrue(left > 1 && right < left * 1e-3f && sent > left * 0.2f);

        // the filter sweep: all the way to the left the highs are gone (the sound's slope, its first difference,
        // falls); all the way to the right the lows are gone
        float open = loudness(music, 0.0f);
        float swept = loudness(music, -1.0f);
        float thin = loudness(music, 1.0f);
        assertTrue("low-pass " + swept + " vs " + open, swept < open * 0.7f);
        assertTrue("high-pass " + thin + " vs " + open, thin > open * 0.3f);

        // finger drumming: taps on three faces in one block all play, over each other; the same face again
        // chokes its last hit instead of piling up
        Bites.Player fingers = new Bites.Player(R);
        fingers.tap(Bites.cell(0));
        fingers.tap(Bites.cell(3));
        fingers.tap(Bites.cell(5));
        fingers.preview(music);
        fingers.render(music);
        assertEquals((1 << 0) | (1 << 3) | (1 << 5), fingers.lit);
        assertEquals(0L, fingers.taps.get());
        for (int i = 0; i < 480; i++) {
            fingers.render(music);
        }
        fingers.tap(Bites.cell(3));
        fingers.preview(music);
        int sounding = 0;
        for (Bites.Head head : fingers.voices) {
            sounding += head.pcm != null ? 1 : 0;
        }
        for (Bites.Head head : fingers.fading) {
            sounding += head.pcm != null ? 1 : 0;
        }
        assertTrue("voices " + sounding, sounding <= 4);
        for (int i = 0; i < R / 50; i++) {
            fingers.render(music);
        }
        for (Bites.Head head : fingers.fading) {
            assertTrue("the choked hit is gone after 20 ms", head.pcm == null);
        }

        // saved and read back; a step saved reversed (0.9.10) plays plain; the channels come back
        int[] state = bites.save(new int[700], new Beat());
        Bites back = new Bites();
        back.read(state, new Beat());
        assertEquals(bites.found, back.found);
        assertTrue(java.util.Arrays.equals(bites.cells, back.cells));
        state[625] = 3 + 8;
        back.read(state, new Beat());
        assertEquals(Bites.cell(2), back.cells[0]);
        bites.pitch[4] = 7;
        bites.strips.tone[4] = 20;
        bites.strips.dly[4] = 33;
        Music song = new Music();
        song.bites = bites;
        Music again = Music.from(song.save());
        assertEquals(7, again.bites.pitch[4]);
        assertEquals(20, again.bites.strips.tone[4]);
        assertEquals(33, again.bites.strips.dly[4]);
    }

    /**
     * The harmony ear: eighth-note kicks, all alike, over chords that move on two offbeats. The beats are on the
     * stronger grid, yet the bites start where the music moves.
     */
    @Test
    public void cutsWhereTheHarmonyMoves() {
        int eighth = R / 4; // 120 bpm
        int frames = 16 * eighth;
        double[][] chords = {{261.63, 329.63, 392.0}, {349.23, 440.0, 523.25}, {220.0, 261.63, 329.63}};
        int[] at = {0, 5 * eighth, 11 * eighth};
        short[] pcm = new short[frames * 2];
        double[] phase = new double[3];
        for (int f = 0; f < frames; f++) {
            int c = f >= at[2] ? 2 : f >= at[1] ? 1 : 0;
            double x = 0;
            for (int k = 0; k < 3; k++) {
                phase[k] += 2 * Math.PI * chords[c][k] / R;
                x += Math.sin(phase[k]) * 1800;
            }
            int t = f % eighth;
            x += Math.sin(2 * Math.PI * 60 * t / R) * 14000 * Math.exp(-t / (0.05 * R)) + (t < 48 ? 9000 * (1 - t / 48.0) : 0);
            short v = (short) Math.max(-32768, Math.min(32767, Math.round(x)));
            pcm[f * 2] = v;
            pcm[f * 2 + 1] = v;
        }
        Chop.Map map = Chop.analyse(pcm);
        StringBuilder cuts = new StringBuilder();
        for (int c : map.cuts) {
            cuts.append(Math.round(c / (double) eighth * 10) / 10.0).append(' ');
        }
        for (int i = 1; i < 3; i++) {
            boolean found = false;
            for (int c : map.cuts) {
                found |= Math.abs(c - at[i]) < R / 100;
            }
            assertTrue("no bite at the chord change on eighth " + at[i] / eighth + ": " + cuts, found);
        }
    }

    /** Sum of |change from the last frame| (the highs) of every bite played in turn, the sweep held at {@code sweep}. */
    private static float loudness(Music music, float sweep) {
        Bites.Player player = new Bites.Player(R);
        player.sweep = sweep;
        for (int i = 0; i < R / 5; i++) {
            player.render(music);
        }
        float sum = 0;
        float last = 0;
        for (int bite = 0; bite < 8; bite++) {
            player.trigger(music, Bites.cell(bite), true);
            for (int i = 0; i < R / 4; i++) {
                player.render(music);
                sum += Math.abs(player.l - last);
                last = player.l;
            }
        }
        return sum;
    }

    /** Frames a bite is heard for, played alone. */
    private static int heard(Music music, int bite) {
        Bites.Player player = new Bites.Player(R);
        player.trigger(music, Bites.cell(bite), true);
        int heard = 0;
        for (int i = 0; i < 2 * R; i++) {
            player.render(music);
            if (Math.abs(player.l) + Math.abs(player.r) > 1e-3f) {
                heard++;
            }
        }
        return heard;
    }
}
