package hr.sedam.music;

import java.util.Arrays;

import java.util.ArrayList;
import java.util.List;

/**
 * Bitey's ear: finds the hits (onsets) in a sample, its tempo and bar grid, and cuts it into 8 bites.
 * Each hit's start is found to the sample (where the sound leaves the floor, on a zero crossing); the bites
 * start on the main hits (loud, a clear jump, on the grid), chosen so the 8 differ (lows, mids, highs) like a
 * kit, and, listening to the music as well as the drums, where the harmony moves (a new chord or note, from the
 * hit's pitch classes against those just before it) and unlike each other in it, so each bite is a hit and a
 * musical idea of its own; ghost notes only fill in. {@link #shape} gives each bite a clean start and a tail shaped to its decay,
 * ending before the next hit, so bites play as one-shots for finger drumming. Works on 48 kHz stereo 16-bit PCM.
 */
final class Chop {
    /** Analysis hop and window, in frames (5.3 ms and 21 ms at 48 kHz). */
    static final int HOP = 256;
    static final int WIN = 1024;
    static final int RATE = Sample.RATE;
    static final int BITES = 8;

    /** What was found in a sample. Positions are frames of the sample. */
    static final class Map {
        /** Detected tempo; 0 when the sample has no clear pulse (a single hit, a pad, speech). */
        float bpm;
        /** 0–1: how sure the tempo is. */
        float confidence;
        /** Frames per beat (quarter note) at {@link #bpm}; 0 without a tempo. */
        double beat;
        /** Frame of the first beat on the grid (can be after 0 when the sample starts with a pickup). */
        double phase;
        /** Whole bars of 4/4 in the sample (0 without a tempo). */
        int bars;
        /** Every hit found, in frames, in time order. */
        int[] onsets;
        /** Strength of each hit, 0–1 (how much the spectrum jumps). */
        float[] strength;
        /** How much each hit counts as a main hit (loud, a clear jump over what came before); ghosts score low. */
        float[] main;
        /** Each hit's colour in its first 40 ms: share of energy below 200 Hz and above 3 kHz. */
        float[] low;
        float[] high;
        /** Each hit's pitch classes (12, unit length; null when it has hardly any tone) and how far the harmony
         *  moves at it (0 the same as just before, 1 all new). */
        float[][] chroma;
        float[] change;
        /** Start of each bite and, last, the end of the last one: BITES + 1 values. */
        int[] cuts;
        /** Length of each bite in sixteenths of a bar (0 without a tempo). */
        int[] sixteenths;
    }

    /** Analyses a stereo sample. */
    static Map analyse(short[] pcm) {
        int frames = pcm.length / 2;
        float[] novelty = novelty(pcm);
        Map map = new Map();
        pickOnsets(pcm, novelty, map);
        tempo(novelty, frames, map);
        cut(frames, map);
        return map;
    }

    // ---------------------------------------------------------------- onset strength

    /**
     * Onset strength per hop: rise of log spectral magnitude summed over bins (spectral flux), with the
     * local average taken off so that steady sounds give zero.
     */
    static float[] novelty(short[] pcm) {
        int frames = pcm.length / 2;
        int count = frames / HOP + 1;
        float[] flux = new float[count];
        float[] window = new float[WIN];
        for (int n = 0; n < WIN; n++) {
            window[n] = (float) (0.5 - 0.5 * Math.cos(2.0 * Math.PI * n / WIN));
        }
        float[] re = new float[WIN];
        float[] im = new float[WIN];
        float[] previous = new float[WIN / 2];
        float[] magnitude = new float[WIN / 2];
        for (int t = 0; t < count; t++) {
            int start = t * HOP - WIN / 2; // frame t is centred on t * HOP
            for (int n = 0; n < WIN; n++) {
                int f = start + n;
                re[n] = f < 0 || f >= frames ? 0.0f : (pcm[2 * f] + pcm[2 * f + 1]) * (window[n] / 65536.0f);
                im[n] = 0.0f;
            }
            fft(re, im);
            float sum = 0.0f;
            for (int k = 1; k < WIN / 2; k++) {
                magnitude[k] = (float) Math.log1p(100.0 * Math.hypot(re[k], im[k]));
                float rise = magnitude[k] - previous[k]; // before the first frame: silence
                if (rise > 0.0f) {
                    sum += rise;
                }
            }
            float[] swap = previous;
            previous = magnitude;
            magnitude = swap;
            flux[t] = sum;
        }
        float[] out = new float[count];
        float peak = 1e-9f;
        for (int t = 0; t < count; t++) {
            float mean = 0.0f;
            int a = Math.max(0, t - 8);
            int b = Math.min(count - 1, t + 8);
            for (int u = a; u <= b; u++) {
                mean += flux[u];
            }
            mean /= (b - a + 1);
            out[t] = Math.max(0.0f, flux[t] - mean);
            peak = Math.max(peak, out[t]);
        }
        for (int t = 0; t < count; t++) {
            out[t] /= peak;
        }
        return out;
    }

    /** In-place radix-2 FFT; length must be a power of two. */
    static void fft(float[] re, float[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) {
                j ^= bit;
            }
            j ^= bit;
            if (i < j) {
                float r = re[i];
                re[i] = re[j];
                re[j] = r;
                float m = im[i];
                im[i] = im[j];
                im[j] = m;
            }
        }
        for (int size = 2; size <= n; size <<= 1) {
            double angle = -2.0 * Math.PI / size;
            float wr = (float) Math.cos(angle);
            float wi = (float) Math.sin(angle);
            int half = size >> 1;
            for (int s = 0; s < n; s += size) {
                float cr = 1.0f;
                float ci = 0.0f;
                for (int k = 0; k < half; k++) {
                    int a = s + k;
                    int b = a + half;
                    float tr = re[b] * cr - im[b] * ci;
                    float ti = re[b] * ci + im[b] * cr;
                    re[b] = re[a] - tr;
                    im[b] = im[a] - ti;
                    re[a] += tr;
                    im[a] += ti;
                    float next = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = next;
                }
            }
        }
    }

    // ---------------------------------------------------------------- hits

    /** Peaks of the onset strength above an adaptive threshold, at least 45 ms apart, placed on the attack. */
    static void pickOnsets(short[] pcm, float[] novelty, Map map) {
        int count = novelty.length;
        int gap = Math.round(0.045f * RATE / HOP);
        List<Integer> found = new ArrayList<>();
        List<Float> strengths = new ArrayList<>();
        int last = -gap;
        for (int t = 0; t < count; t++) {
            float v = novelty[t];
            if (v < 0.06f) {
                continue;
            }
            boolean peak = true;
            for (int u = Math.max(0, t - 3); u <= Math.min(count - 1, t + 3) && peak; u++) {
                if (novelty[u] > v || (novelty[u] == v && u < t)) {
                    peak = false;
                }
            }
            if (!peak) {
                continue;
            }
            float mean = 0.0f;
            int a = Math.max(0, t - 24);
            int b = Math.min(count - 1, t + 24);
            for (int u = a; u <= b; u++) {
                mean += novelty[u];
            }
            mean /= (b - a + 1);
            if (v < mean * 1.5f + 0.04f) {
                continue;
            }
            if (t - last < gap) {
                if (!strengths.isEmpty() && v > strengths.get(strengths.size() - 1)) {
                    found.set(found.size() - 1, t);
                    strengths.set(strengths.size() - 1, v);
                    last = t;
                }
                continue;
            }
            found.add(t);
            strengths.add(v);
            last = t;
        }
        int frames = pcm.length / 2;
        map.onsets = new int[found.size()];
        map.strength = new float[found.size()];
        for (int i = 0; i < found.size(); i++) {
            map.onsets[i] = onset(pcm, frames, found.get(i) * HOP);
            map.strength[i] = strengths.get(i);
        }
        // attacks can land on each other after refinement; keep them in order and apart
        for (int i = 1; i < map.onsets.length; i++) {
            map.onsets[i] = Math.max(map.onsets[i], map.onsets[i - 1] + 1);
        }
        weigh(pcm, frames, map);
    }

    /** Mono sample (sum of both channels) at frame f; 0 outside the sound. */
    static float mono(short[] pcm, int f) {
        return f < 0 || f >= pcm.length / 2 ? 0.0f : pcm[2 * f] + pcm[2 * f + 1];
    }

    /**
     * The exact start of a hit near an onset-strength peak (which comes up to a quarter window before the
     * attack). Two ears: the plain signal (a kick starts low) and its second difference (a hat or a snare starts
     * with a click). For each, the 1 ms point where the next 2 ms rise most over the 10 ms before; the clearer
     * ear wins. Then the first sample that leaves the noise floor there, moved back to the zero crossing it
     * rises from, so a bite starts with all of its attack and nothing of what came before.
     */
    static int onset(short[] pcm, int frames, int around) {
        int from = Math.max(0, around - 3 * HOP / 2);
        int to = Math.min(frames - 1, around + 3 * WIN / 4);
        if (to - from < 600) {
            return Math.max(0, Math.min(frames - 1, around));
        }
        int lead = 480;
        int lo = from - lead; // before the sample is silence
        int hi = Math.min(frames - 1, to + 240);
        int n = hi - lo;
        double[] plain = new double[n + 1];
        double[] click = new double[n + 1];
        for (int k = 0; k < n; k++) {
            int f = lo + k;
            double m = mono(pcm, f);
            double d = sharp(pcm, f);
            plain[k + 1] = plain[k] + m * m;
            click[k + 1] = click[k] + d * d;
        }
        int best = -1;
        double bestRise = 0.0;
        boolean bestClick = false;
        for (int ear = 0; ear < 2; ear++) {
            double[] c = ear == 0 ? plain : click;
            double loudest = 1.0;
            for (int f = from; f + 96 <= hi; f += 24) {
                loudest = Math.max(loudest, (c[f + 96 - lo] - c[f - lo]) / 96.0);
            }
            double floor = loudest * 1.0e-4 + 4.0;
            for (int f = Math.max(from, lo + lead); f + 96 <= hi && f <= to; f += 6) {
                double after = (c[f + 96 - lo] - c[f - lo]) / 96.0;
                double before = (c[f - 24 - lo] - c[f - lead - lo]) / (lead - 24.0);
                double rise = after / (before + floor);
                if (rise > bestRise) {
                    bestRise = rise;
                    best = f;
                    bestClick = ear == 1;
                }
            }
        }
        if (best < 0) {
            return Math.max(0, Math.min(frames - 1, around));
        }
        // the first sample that leaves the floor, from 1 ms before the best point
        double[] c = bestClick ? click : plain;
        double before = Math.sqrt((c[best - 24 - lo] - c[best - lead - lo]) / (lead - 24.0));
        double peak = 0.0;
        for (int f = best; f < Math.min(hi, best + 240); f++) {
            peak = Math.max(peak, Math.abs(bestClick ? sharp(pcm, f) : mono(pcm, f)));
        }
        double threshold = 3.0 * before + 0.06 * peak;
        int start = best;
        for (int f = Math.max(0, best - 48); f < Math.min(hi, best + 96); f++) {
            if (Math.abs(bestClick ? sharp(pcm, f) : mono(pcm, f)) > threshold) {
                start = f;
                break;
            }
        }
        // back to the zero crossing the attack rises from (at most 1.5 ms), else a quarter millisecond
        float sign = Math.signum(mono(pcm, start));
        for (int f = start; f > Math.max(0, start - 72); f--) {
            float x = mono(pcm, f - 1);
            if (x == 0.0f || Math.signum(x) != sign) {
                return f - 1;
            }
        }
        return Math.max(0, start - 12);
    }

    /**
     * How much each hit counts: its peak over the loudest hit and its jump over the 25 ms before (a ghost note
     * is quiet and barely rises), and its colour (share of lows and highs in its first 40 ms).
     */
    static void weigh(short[] pcm, int frames, Map map) {
        int n = map.onsets.length;
        map.main = new float[n];
        map.low = new float[n];
        map.high = new float[n];
        float[] peak = new float[n];
        float[] jump = new float[n];
        float loudest = 1.0f;
        float lowK = Master.lp(200.0f, RATE);
        float highK = Master.lp(3000.0f, RATE);
        for (int i = 0; i < n; i++) {
            int o = map.onsets[i];
            float top = 0.0f;
            for (int f = o; f < Math.min(frames, o + 1440); f++) {
                top = Math.max(top, Math.abs(mono(pcm, f)));
            }
            double sum = 0.0;
            int count = 0;
            for (int f = Math.max(0, o - 1200); f < o - 96; f++) {
                float x = mono(pcm, f);
                sum += x * x;
                count++;
            }
            float floor = count > 0 ? (float) Math.sqrt(sum / count) * 1.414f : 0.0f;
            peak[i] = top;
            jump[i] = 20.0f * (float) Math.log10((top + 1.0f) / (floor + 1.0f));
            loudest = Math.max(loudest, top);
            float lowState = 0.0f;
            float highState = 0.0f;
            double all = 1.0e-9;
            double lows = 0.0;
            double highs = 0.0;
            for (int f = o; f < Math.min(frames, o + 1920); f++) {
                float x = mono(pcm, f);
                lowState += lowK * (x - lowState);
                highState += highK * (x - highState);
                float h = x - highState;
                all += x * x;
                lows += lowState * lowState;
                highs += h * h;
            }
            map.low[i] = (float) Math.min(1.0, lows / all);
            map.high[i] = (float) Math.min(1.0, highs / all);
        }
        harmony(pcm, frames, map);
        for (int i = 0; i < n; i++) {
            float level = 20.0f * (float) Math.log10(Math.max(1.0f, peak[i]) / loudest);
            float rise = Math.max(0.15f, Math.min(1.5f, jump[i] / 12.0f));
            float loud = level > -20.0f ? 1.0f + level / 30.0f : 0.08f;
            map.main[i] = map.strength[i] * rise * loud;
            if (level < -15.0f || jump[i] < 3.0f) {
                map.main[i] *= 0.25f; // a ghost note
            }
        }
    }

    /** Window of the harmony ear: 4096 frames (85 ms), from 20 ms after the hit (past its click). */
    static final int CHROMA = 4096;

    /**
     * The harmony at each hit: pitch classes of the 85 ms after it, against the 85 ms before it. A pitch class
     * gathers the magnitude of every FFT bin from 80 Hz to 5 kHz whose note it is. Silence before a hit counts
     * as all new; a hit with hardly any tone (noise, a hat) gets no chroma and no change.
     */
    static void harmony(short[] pcm, int frames, Map map) {
        int n = map.onsets.length;
        map.chroma = new float[n][];
        map.change = new float[n];
        for (int i = 0; i < n; i++) {
            int o = map.onsets[i];
            float[] after = chroma(pcm, frames, o + RATE / 50);
            float[] before = chroma(pcm, frames, o - CHROMA - RATE / 100);
            map.chroma[i] = after;
            if (after == null) {
                continue;
            }
            if (before == null) {
                map.change[i] = 1.0f;
                continue;
            }
            double dot = 0.0;
            for (int k = 0; k < 12; k++) {
                dot += after[k] * before[k];
            }
            map.change[i] = (float) Math.max(0.0, Math.min(1.0, (1.0 - dot) * 2.5));
        }
    }

    /** Pitch classes (unit length) of the window starting at {@code from}; null when it is silent or toneless. */
    static float[] chroma(short[] pcm, int frames, int from) {
        if (from < 0 || from + CHROMA > frames) {
            return null;
        }
        float[] re = new float[CHROMA];
        float[] im = new float[CHROMA];
        double energy = 0.0;
        for (int k = 0; k < CHROMA; k++) {
            float x = mono(pcm, from + k);
            energy += x * x;
            re[k] = x * (0.5f - 0.5f * (float) Math.cos(2.0 * Math.PI * k / CHROMA));
        }
        if (energy / CHROMA < 100.0 * 100.0) { // under about -50 dBFS
            return null;
        }
        fft(re, im);
        float[] c = new float[12];
        double all = 0.0;
        double peaky = 0.0;
        int first = (int) Math.ceil(80.0 * CHROMA / RATE);
        int last = (int) (5000.0 * CHROMA / RATE);
        for (int b = first; b <= last; b++) {
            double m = Math.sqrt(re[b] * re[b] + im[b] * im[b]);
            all += m;
            // a bin counts only where it stands out of its neighbours: a tone, not noise
            double around = 0.0;
            for (int d = -3; d <= 3; d++) {
                if (d != 0) {
                    int j = b + d;
                    around += Math.sqrt(re[j] * re[j] + im[j] * im[j]);
                }
            }
            double tone = Math.max(0.0, m - around / 6.0 * 1.5);
            if (tone <= 0.0) {
                continue;
            }
            peaky += tone;
            double note = 12.0 * Math.log(b * (double) RATE / CHROMA / 440.0) / Math.log(2.0) + 69.0;
            int pc = ((int) Math.round(note) % 12 + 12) % 12;
            c[pc] += (float) tone;
        }
        if (peaky < all * 0.08) {
            return null;
        }
        double length = 0.0;
        for (float v : c) {
            length += v * v;
        }
        length = Math.sqrt(length);
        if (length <= 0.0) {
            return null;
        }
        for (int k = 0; k < 12; k++) {
            c[k] /= (float) length;
        }
        return c;
    }

    /** How unlike two hits' harmonies are: 0 the same, 1 nothing in common; 0 when either has no tone. */
    static double apart(float[] a, float[] b) {
        if (a == null || b == null) {
            return 0.0;
        }
        double dot = 0.0;
        for (int k = 0; k < 12; k++) {
            dot += a[k] * b[k];
        }
        return Math.max(0.0, 1.0 - dot);
    }

    /** Second difference of the mono mix: high frequencies only. */
    static float sharp(short[] pcm, int f) {
        if (f < 2 || f >= pcm.length / 2) {
            return 0.0f;
        }
        return 0.5f * ((pcm[2 * f] + pcm[2 * f + 1]) - 2.0f * (pcm[2 * f - 2] + pcm[2 * f - 1]) + (pcm[2 * f - 4] + pcm[2 * f - 3]));
    }

    // ---------------------------------------------------------------- tempo

    /**
     * Tempo. Most samples in Bitey are loops, so first: is the sample a whole number of beats whose
     * sixteenth grid catches the hits? If not, the autocorrelation of the onset strength, scored over
     * 60–190 BPM with a gentle preference for 75–140.
     */
    static void tempo(float[] novelty, int frames, Map map) {
        double seconds = (double) frames / RATE;
        if (map.onsets.length < 4 || seconds < 0.9) {
            return;
        }
        float[] acf = autocorrelation(novelty);
        if (acf[0] <= 0.0f) {
            return;
        }
        double bpm = loop(map, frames);
        if (bpm > 0.0) {
            // the loop's grid must also be a pulse the hits really repeat at (or its half or double)
            double strongest = 0.0;
            for (double b = 60.0; b <= 190.0; b += 0.5) {
                strongest = Math.max(strongest, pulse(acf, b));
            }
            double here = Math.max(pulse(acf, bpm), Math.max(pulse(acf, bpm * 2.0), pulse(acf, bpm / 2.0)));
            if (here < 0.6 * strongest) {
                bpm = 0.0;
            }
        }
        float confidence;
        if (bpm > 0.0) {
            map.phase = 0.0;
            confidence = 1.0f;
        } else {
            double bestScore = 0.0;
            for (double b = 60.0; b <= 190.0; b += 0.25) {
                double score = pulse(acf, b) * prior(b);
                if (score > bestScore) {
                    bestScore = score;
                    bpm = b;
                }
            }
            if (bpm <= 0.0) {
                return;
            }
            bpm = refine(acf, bpm);
            confidence = Math.max(0.0f, Math.min(1.0f, (float) (pulse(acf, bpm) / acf[0] - 0.05) * 2.5f));
            if (confidence < 0.15f) {
                return;
            }
            map.phase = phase(novelty, 60.0 * RATE / bpm);
        }
        map.confidence = confidence;
        setTempo(map, bpm, frames);
    }

    static void setTempo(Map map, double bpm, int frames) {
        map.bpm = (float) bpm;
        map.beat = 60.0 * RATE / bpm;
        map.bars = (int) Math.max(1, Math.round((frames - map.phase) / (4.0 * map.beat)));
    }

    /**
     * Loop test: for 2–32 beats over the whole sample, how much of the hits' strength sits on that
     * sixteenth grid, above what random hits would give. Returns the tempo of the best grid, or 0.
     */
    static double loop(Map map, int frames) {
        double total = 0.0;
        for (float s : map.strength) {
            total += s;
        }
        double best = 0.0;
        double bestScore = 0.62;
        for (int beats : new int[]{2, 3, 4, 6, 8, 12, 16, 24, 32}) {
            double bpm = 60.0 * beats * RATE / frames;
            if (bpm < 60.0 || bpm > 190.0) {
                continue;
            }
            double grid = frames / (4.0 * beats);
            double tolerance = Math.min(0.02 * RATE, grid / 4.0);
            double on = 0.0;
            for (int i = 0; i < map.onsets.length; i++) {
                double off = map.onsets[i] % grid;
                if (Math.min(off, grid - off) < tolerance) {
                    on += map.strength[i];
                }
            }
            double chance = 2.0 * tolerance / grid;
            double score = (on / total - chance) / (1.0 - chance);
            // a denser grid catches more by luck: it must be clearly better than a sparser one
            score -= 0.1 * Math.abs(Math.log(bpm / 102.0) / Math.log(2.0));
            if (score > bestScore + 0.04) {
                bestScore = score;
                best = bpm;
            }
        }
        return best;
    }

    static float[] autocorrelation(float[] novelty) {
        int count = novelty.length;
        int maxLag = Math.min(count - 1, (int) Math.ceil(4.0 * RATE / HOP) + 2);
        float[] acf = new float[maxLag + 1];
        for (int lag = 0; lag <= maxLag; lag++) {
            double sum = 0.0;
            for (int t = 0; t + lag < count; t++) {
                sum += novelty[t] * novelty[t + lag];
            }
            acf[lag] = (float) (sum / count); // biased: long lags, seen only a few times, count less
        }
        return acf;
    }

    /**
     * Picks the reading of the tempo (half, as found, or double) closest to the song's tempo, so a bite needs
     * the least stretching: a 70 BPM loop in a 140 BPM song plays as two bars of 140. Recounts the bites.
     */
    static void follow(Map map, float songBpm, int frames) {
        if (map.bpm <= 0.0f) {
            return;
        }
        double bpm = map.bpm;
        double best = bpm;
        for (double k : new double[]{0.5, 2.0}) {
            if (Math.abs(Math.log(bpm * k / songBpm)) < Math.abs(Math.log(best / songBpm))) {
                best = bpm * k;
            }
        }
        setTempo(map, best, frames);
        count(map);
    }

    /** How strongly the onsets repeat at this tempo: autocorrelation at 1, 2 and 4 beats and at half a beat. */
    static double pulse(float[] acf, double bpm) {
        double lag = 60.0 * RATE / (bpm * HOP);
        return at(acf, lag) + 0.5 * at(acf, 2.0 * lag) + 0.25 * at(acf, 4.0 * lag) + 0.35 * at(acf, 0.5 * lag);
    }

    static double prior(double bpm) {
        double octaves = Math.log(bpm / 102.0) / Math.log(2.0);
        return Math.exp(-0.5 * (octaves / 0.75) * (octaves / 0.75));
    }

    /** Peak of the score near a tempo, to a hundredth of a BPM, keeping a snapped loop tempo as it is. */
    static double refine(float[] acf, double bpm) {
        double best = bpm;
        double bestScore = pulse(acf, bpm);
        for (double d = -0.25; d <= 0.25; d += 0.01) {
            double score = pulse(acf, bpm + d);
            if (score > bestScore * 1.02) {
                bestScore = score;
                best = bpm + d;
            }
        }
        return best;
    }

    /** Linear interpolation into the autocorrelation; 0 past its end. */
    static double at(float[] acf, double lag) {
        int i = (int) lag;
        if (i + 1 >= acf.length) {
            return 0.0;
        }
        double f = lag - i;
        return acf[i] * (1.0 - f) + acf[i + 1] * f;
    }

    /** Where the beat grid starts: the offset (within one beat) that lines up the most onset strength. */
    static double phase(float[] novelty, double beat) {
        double step = beat / HOP;
        double bestPhase = 0.0;
        double bestScore = -1.0;
        for (double p = 0.0; p < step; p += 0.25) {
            double score = 0.0;
            for (double t = p; t < novelty.length - 1; t += step) {
                int i = (int) t;
                double f = t - i;
                score += novelty[i] * (1.0 - f) + novelty[i + 1] * f;
            }
            // the first beat is usually the start of the sample: favour it a little
            score *= 1.0 + 0.15 * Math.max(0.0, 1.0 - p / (0.25 * step));
            if (score > bestScore) {
                bestScore = score;
                bestPhase = p;
            }
        }
        return bestPhase * HOP;
    }

    // ---------------------------------------------------------------- bites

    /**
     * Cuts the sample into 8 bites. The first starts at 0. The others start on the main hits: each hit scores
     * by how much it is a main hit, more on the grid (sixteenth, beat, bar), and more when it sounds unlike the
     * hits already taken (lows, mids, highs), so the 8 bites play like a kit. Bites are at least 55 ms and 1/48
     * of the sample apart. Ghost notes only fill in; without enough hits the longest bites are split in half,
     * on the grid when there is one.
     */
    static void cut(int frames, Map map) {
        int n = map.onsets.length;
        double sixteenth = map.beat / 4.0;
        double[] score = new double[n];
        for (int i = 0; i < n; i++) {
            double s = map.main != null ? map.main[i] : map.strength[i];
            if (sixteenth > 0.0) {
                double pos = (map.onsets[i] - map.phase) / sixteenth;
                long grid = Math.round(pos);
                double off = Math.abs(pos - grid) * sixteenth / RATE; // seconds off the grid
                if (off < 0.03) {
                    s *= 1.25;
                    if (grid % 4 == 0) {
                        s *= 1.25;
                    }
                    if (grid % 16 == 0) {
                        s *= 1.25;
                    }
                }
            }
            if (map.change != null) {
                // where the music moves on (a new chord or note) a bite starts a new idea
                s *= 0.75 + 0.75 * map.change[i];
            }
            score[i] = s;
        }
        int spacing = Math.max(RATE / 18, frames / 48);
        List<Integer> starts = new ArrayList<>();
        List<float[]> colours = new ArrayList<>();
        List<float[]> harmonies = new ArrayList<>();
        starts.add(0);
        colours.add(n > 0 && map.onsets[0] < spacing && map.low != null ? new float[]{map.low[0], map.high[0]} : null);
        harmonies.add(n > 0 && map.onsets[0] < spacing && map.chroma != null ? map.chroma[0] : null);
        boolean[] taken = new boolean[n];
        while (starts.size() < BITES) {
            int pick = -1;
            double pickScore = 0.0;
            for (int i = 0; i < n; i++) {
                int at = map.onsets[i];
                if (taken[i] || at >= frames - spacing / 2 || score[i] <= 0.0) {
                    continue;
                }
                boolean free = true;
                for (int s : starts) {
                    if (Math.abs(s - at) < spacing) {
                        free = false;
                        break;
                    }
                }
                if (!free) {
                    continue;
                }
                double unlike = 1.0;
                if (map.low != null) {
                    unlike = 2.0;
                    for (float[] c : colours) {
                        if (c != null) {
                            double dl = c[0] - map.low[i];
                            double dh = c[1] - map.high[i];
                            unlike = Math.min(unlike, Math.sqrt(dl * dl + dh * dh));
                        }
                    }
                    unlike = 0.7 + 0.6 * Math.min(1.0, unlike);
                }
                if (map.chroma != null && map.chroma[i] != null) {
                    // and unlike in harmony: the nearest bite already taken that has a tone
                    double near = 1.0;
                    for (float[] h : harmonies) {
                        if (h != null) {
                            near = Math.min(near, apart(h, map.chroma[i]));
                        }
                    }
                    unlike *= 0.9 + 0.25 * near;
                }
                double total = score[i] * unlike;
                if (total > pickScore) {
                    pickScore = total;
                    pick = i;
                }
            }
            if (pick < 0) {
                break;
            }
            taken[pick] = true;
            starts.add(map.onsets[pick]);
            colours.add(map.low != null ? new float[]{map.low[pick], map.high[pick]} : null);
            harmonies.add(map.chroma != null ? map.chroma[pick] : null);
        }
        starts.sort(null);
        while (starts.size() < BITES) {
            int longest = 0;
            int length = -1;
            for (int i = 0; i < starts.size(); i++) {
                int end = i + 1 < starts.size() ? starts.get(i + 1) : frames;
                if (end - starts.get(i) > length) {
                    length = end - starts.get(i);
                    longest = i;
                }
            }
            if (length < 2) {
                break;
            }
            int middle = starts.get(longest) + length / 2;
            if (sixteenth > 0.0) {
                double grid = Math.round((middle - map.phase) / sixteenth) * sixteenth + map.phase;
                if (grid > starts.get(longest) && grid < starts.get(longest) + length) {
                    middle = (int) Math.round(grid);
                }
            }
            starts.add(longest + 1, middle);
        }
        map.cuts = new int[BITES + 1];
        for (int i = 0; i < BITES; i++) {
            map.cuts[i] = i < starts.size() ? starts.get(i) : frames;
        }
        map.cuts[BITES] = frames;
        count(map);
    }

    /**
     * Shapes every bite into a one-shot for finger drumming, on a copy of the PCM. The start fades in: 1/3 ms
     * when the cut comes out of quiet (it is on the zero crossing before the attack, so the hit stays whole), up
     * to 3 ms when it falls inside sound, so it never pops (see {@link #rises}). The tail: the bite
     * ends where its sound has died away (-50 dB) or half a millisecond before the next hit, whichever comes
     * first. If it has died away, a short 4 ms fade; if it is still sounding when the next hit comes, a longer
     * one (up to a quarter of the bite, 80 ms), so it lets go like a released note and not like a cut. The fade
     * is a raised cosine and never touches the first 20 ms (the hit itself).
     */
    static short[] shape(short[] pcm, Map map) {
        return shape(pcm, map.cuts, rises(pcm, map.cuts, map.onsets));
    }

    static short[] shape(short[] pcm, int[] cuts, int[] rises) {
        short[] out = pcm.clone();
        for (int i = 0; i + 1 < cuts.length; i++) {
            tail(out, cuts[i], cuts[i + 1], rises[i]);
        }
        return out;
    }

    /**
     * Fade-in of each bite, in frames: 16 (1/3 ms) on a hit (its cut is on the zero crossing before the attack)
     * or out of quiet; a cut that is not a hit (a bite split on the grid) gets up to 144 (3 ms) as the sound
     * before it is as loud as after it, so a cut inside held sound never pops. Measured on the sample as
     * recorded, so a stretched copy fades the same.
     */
    static int[] rises(short[] pcm, int[] cuts, int[] onsets) {
        int[] rises = new int[cuts.length];
        int frames = pcm.length / 2;
        for (int i = 0; i + 1 < cuts.length; i++) {
            int a = cuts[i];
            int w = Math.min(240, Math.min(a, frames - a));
            rises[i] = 16;
            if (w < 16 || (onsets != null && Arrays.binarySearch(onsets, a) >= 0)) {
                continue;
            }
            double before = 0.0;
            double after = 0.0;
            for (int f = 0; f < w; f++) {
                float x = mono(pcm, a - w + f);
                float y = mono(pcm, a + f);
                before += x * x;
                after += y * y;
            }
            double ratio = Math.sqrt(before / Math.max(after, 1.0e-12));
            float t = (float) Math.max(0.0, Math.min(1.0, (ratio - 0.1) / 0.4));
            rises[i] = Math.round(16 + t * 128);
        }
        return rises;
    }

    static void tail(short[] pcm, int a, int b, int rise) {
        int length = b - a;
        if (length < 64) {
            return;
        }
        int end = b - Math.min(24, length / 16);
        int block = 240;
        float loudest = 0.0f;
        int blocks = (end - a) / block;
        float[] level = new float[Math.max(1, blocks)];
        for (int k = 0; k < blocks; k++) {
            double sum = 0.0;
            for (int f = a + k * block; f < a + (k + 1) * block; f++) {
                float x = mono(pcm, f);
                sum += x * x;
            }
            level[k] = (float) Math.sqrt(sum / block);
            loudest = Math.max(loudest, level[k]);
        }
        float fadeOut;
        if (blocks >= 2 && loudest > 0.0f) {
            float quiet = loudest * 0.00316f; // -50 dB
            int last = blocks - 1;
            while (last > 0 && level[last] < quiet) {
                last--;
            }
            end = Math.min(end, a + (last + 2) * block);
            float atEnd = Math.max(level[Math.min(last, blocks - 1)], 1.0e-6f);
            float db = 20.0f * (float) Math.log10(atEnd / loudest);
            float sounding = Math.max(0.0f, Math.min(1.0f, (db + 42.0f) / 32.0f));
            float longest = Math.min(0.08f * RATE, 0.25f * length);
            fadeOut = 0.004f * RATE + sounding * Math.max(0.0f, longest - 0.004f * RATE);
        } else {
            fadeOut = Math.min(0.004f * RATE, length / 4.0f);
        }
        // end on a zero crossing (at most 1 ms back)
        float sign = Math.signum(mono(pcm, end - 1));
        for (int f = end - 1; f > Math.max(a + 1, end - 48); f--) {
            float x = mono(pcm, f - 1);
            if (x == 0.0f || Math.signum(x) != sign) {
                end = f;
                break;
            }
        }
        int hit = a + Math.min(Math.round(0.02f * RATE), length / 3);
        int fade = (int) Math.min(fadeOut, Math.max(1, end - hit));
        for (int f = end - fade; f < end; f++) {
            float t = (float) (f - (end - fade) + 1) / (fade + 1);
            float g = 0.5f + 0.5f * (float) Math.cos(Math.PI * t);
            pcm[2 * f] = (short) Math.round(pcm[2 * f] * g);
            pcm[2 * f + 1] = (short) Math.round(pcm[2 * f + 1] * g);
        }
        for (int f = end; f < b; f++) {
            pcm[2 * f] = 0;
            pcm[2 * f + 1] = 0;
        }
        rise = Math.min(rise, (end - a) / 4);
        for (int f = a; f < a + rise; f++) {
            float g = 0.5f - 0.5f * (float) Math.cos(Math.PI * (f - a + 1) / (rise + 1.0));
            pcm[2 * f] = (short) Math.round(pcm[2 * f] * g);
            pcm[2 * f + 1] = (short) Math.round(pcm[2 * f + 1] * g);
        }
    }

    /** Length of each bite in sixteenths at the map's tempo; empty bites count 0. */
    static void count(Map map) {
        map.sixteenths = new int[BITES];
        double sixteenth = map.beat / 4.0;
        for (int i = 0; i < BITES && sixteenth > 0.0; i++) {
            int length = map.cuts[i + 1] - map.cuts[i];
            map.sixteenths[i] = length <= 0 ? 0 : (int) Math.max(1, Math.round(length / sixteenth));
        }
    }
}
