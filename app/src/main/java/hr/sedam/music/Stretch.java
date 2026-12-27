package hr.sedam.music;

/**
 * Pitch-keeping time-stretch (WSOLA) for 48 kHz stereo 16-bit PCM. Each piece keeps its first 16 ms exactly
 * as it was, so drum hits stay sharp; the rest is rebuilt from overlapping 32 ms grains, each grain chosen
 * within ±8 ms of where it should come from so that it continues the previous grain without a seam.
 */
final class Stretch {
    static final int GRAIN = 1536;
    static final int HOP = GRAIN / 2;
    static final int SEEK = 384;
    static final float[] HANN = new float[GRAIN];

    static {
        for (int n = 0; n < GRAIN; n++) {
            HANN[n] = (float) (0.5 - 0.5 * Math.cos(2.0 * Math.PI * n / GRAIN));
        }
    }

    /** Frames of one sixteenth note at this tempo, at 48 kHz. */
    static double sixteenth(float bpm) {
        return 60.0 * Sample.RATE / (4.0 * bpm);
    }

    /** Stretches pcm frames [from, to) to {@code length} frames without changing the pitch. */
    static short[] piece(short[] pcm, int from, int to, int length) {
        int size = to - from;
        short[] out = new short[Math.max(0, length) * 2];
        if (length <= 0 || size <= 0) {
            return out;
        }
        if (size == length) {
            System.arraycopy(pcm, from * 2, out, 0, length * 2);
            return out;
        }
        if (size < 2 * GRAIN) {
            // too short to rebuild: a hit. Keep it as it is, cut or padded with silence, with a short fade.
            int keep = Math.min(size, length);
            int fade = Math.min(240, keep / 4);
            for (int f = 0; f < keep; f++) {
                float g = f >= keep - fade ? (float) (keep - f) / (fade + 1) : 1.0f;
                out[2 * f] = (short) Math.round(pcm[2 * (from + f)] * g);
                out[2 * f + 1] = (short) Math.round(pcm[2 * (from + f) + 1] * g);
            }
            return out;
        }
        float[] mix = new float[(length + GRAIN) * 2];
        float[] weight = new float[length + GRAIN];
        double rate = (double) size / length;
        int previous = 0;
        for (int k = 0; k * HOP < length; k++) {
            int o = k * HOP;
            int pos;
            if (k == 0) {
                pos = 0;
            } else {
                int nominal = (int) Math.round(o * rate);
                pos = seek(pcm, from, size, previous + HOP, nominal);
            }
            for (int n = 0; n < GRAIN; n++) {
                int src = pos + n;
                if (src >= size || o + n >= length) {
                    break;
                }
                float w = k == 0 && n < HOP ? 1.0f : HANN[n];
                mix[2 * (o + n)] += pcm[2 * (from + src)] * w;
                mix[2 * (o + n) + 1] += pcm[2 * (from + src) + 1] * w;
                weight[o + n] += w;
            }
            previous = pos;
        }
        for (int f = 0; f < length; f++) {
            // overlapping Hann grains sum to 1; where only one grain's tail is left it fades out by itself
            float w = Math.max(weight[f], 1.0f);
            out[2 * f] = clip(mix[2 * f] / w);
            out[2 * f + 1] = clip(mix[2 * f + 1] / w);
        }
        return out;
    }

    /**
     * The grain start within ±SEEK of {@code nominal} that best continues the previous grain, whose natural
     * continuation starts at {@code natural} (normalised cross-correlation on the mono mix).
     */
    static int seek(short[] pcm, int from, int size, int natural, int nominal) {
        int lo = Math.max(0, nominal - SEEK);
        int hi = Math.min(size - GRAIN, nominal + SEEK);
        if (hi < lo) {
            return Math.max(0, Math.min(size - 1, nominal));
        }
        if (natural < 0 || natural + GRAIN > size) {
            return Math.max(lo, Math.min(hi, nominal));
        }
        int best = Math.max(lo, Math.min(hi, nominal));
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int p = lo; p <= hi; p += 4) {
            double score = match(pcm, from, natural, p, 8);
            if (score > bestScore) {
                bestScore = score;
                best = p;
            }
        }
        int centre = best;
        bestScore = Double.NEGATIVE_INFINITY;
        for (int p = Math.max(lo, centre - 3); p <= Math.min(hi, centre + 3); p++) {
            double score = match(pcm, from, natural, p, 2);
            if (score > bestScore) {
                bestScore = score;
                best = p;
            }
        }
        return best;
    }

    /** Normalised correlation of the grain at {@code a} with the grain at {@code b}, every {@code step} frames. */
    static double match(short[] pcm, int from, int a, int b, int step) {
        double cross = 0.0;
        double energy = 1e3;
        for (int n = 0; n < GRAIN; n += step) {
            int x = pcm[2 * (from + a + n)] + pcm[2 * (from + a + n) + 1];
            int y = pcm[2 * (from + b + n)] + pcm[2 * (from + b + n) + 1];
            cross += (double) x * y;
            energy += (double) y * y;
        }
        return cross / Math.sqrt(energy);
    }

    static short clip(float x) {
        return (short) Math.max(-32768, Math.min(32767, Math.round(x)));
    }

    /** A hit closer than this (10 ms) to the bite's start or to the hit before it moves with that one. */
    static final int APART = Sample.RATE / 100;

    /**
     * Fits every bite to the song's tempo: bite i becomes {@code sixteenths[i]} sixteenth notes long at {@code bpm}.
     * Every hit inside a bite ({@code onsets}) keeps its attack exactly and moves to its place in the new time, like
     * a drummer playing the same groove faster or slower. Only sound that holds (a pad, a long note) between two
     * hits is stretched (WSOLA); a hit that dies away is placed as it is, its tail cut short with a fade when the
     * time is faster, or followed by silence when slower, so drums never smear, flam or crackle.
     * Returns the new PCM; {@code cuts} (BITES + 1 frame positions) is rewritten for it.
     */
    static short[] fit(short[] pcm, int[] cuts, int[] sixteenths, float bpm, int[] onsets) {
        int bites = sixteenths.length;
        double unit = sixteenth(bpm);
        int[] lengths = new int[bites];
        int total = 0;
        double clock = 0.0;
        for (int i = 0; i < bites; i++) {
            if (cuts[i + 1] <= cuts[i]) {
                continue; // an empty bite stays empty
            }
            // round the running position, not each length, so the bites stay on the grid
            int start = (int) Math.round(clock);
            clock += sixteenths[i] * unit;
            lengths[i] = (int) Math.round(clock) - start;
            total += lengths[i];
        }
        short[] out = new short[total * 2];
        int at = 0;
        for (int i = 0; i < bites; i++) {
            bite(pcm, cuts[i], cuts[i + 1], lengths[i], onsets, out, at);
            cuts[i] = at;
            at += lengths[i];
        }
        cuts[bites] = at;
        return out;
    }

    /** Bite [a, b) of pcm, made {@code length} frames long, into out from frame {@code at}. */
    static void bite(short[] pcm, int a, int b, int length, int[] onsets, short[] out, int at) {
        if (length <= 0 || b <= a) {
            return;
        }
        int[] points = new int[(onsets == null ? 0 : onsets.length) + 2];
        int count = 0;
        points[count++] = a;
        if (onsets != null) {
            for (int onset : onsets) {
                if (onset >= points[count - 1] + APART && onset <= b - APART && jumps(pcm, onset)) {
                    points[count++] = onset;
                }
            }
        }
        points[count++] = b;
        double ratio = (double) length / (b - a);
        for (int j = 0; j + 1 < count; j++) {
            int t0 = (int) Math.round((points[j] - a) * ratio);
            int t1 = j + 2 == count ? length : (int) Math.round((points[j + 1] - a) * ratio);
            if (t1 <= t0) {
                continue;
            }
            short[] part = segment(pcm, points[j], points[j + 1], t1 - t0);
            System.arraycopy(part, 0, out, (at + t0) * 2, part.length);
        }
    }

    /**
     * Whether a hit stands out of what sounds before it, so it masks a seam: in its first 10 ms the wave peaks
     * 6 dB over the 20 ms before (a kick, a snare), or its edge, the second difference, 10 dB over (a hat over a
     * pad). Peaks over 20 ms ride over the beating of a held chord, so a bump in held sound is not a hit.
     */
    static boolean jumps(short[] pcm, int at) {
        int w = Sample.RATE / 100;
        float before = 1.0f;
        float edgeBefore = 1.0f;
        float after = 0.0f;
        float edgeAfter = 0.0f;
        for (int f = at - 2 * w; f < at + w; f++) {
            float x = Math.abs(Chop.mono(pcm, f));
            float edge = Math.abs(Chop.mono(pcm, f) - 2.0f * Chop.mono(pcm, f - 1) + Chop.mono(pcm, f - 2));
            if (f < at) {
                before = Math.max(before, x);
                edgeBefore = Math.max(edgeBefore, edge);
            } else {
                after = Math.max(after, x);
                edgeAfter = Math.max(edgeAfter, edge);
            }
        }
        return after >= 2.0f * before || edgeAfter >= 3.16f * edgeBefore;
    }

    /** One hit and what follows it up to the next hit, made {@code length} frames long. */
    static short[] segment(short[] pcm, int from, int to, int length) {
        int size = to - from;
        if (length == size) {
            short[] out = new short[length * 2];
            System.arraycopy(pcm, from * 2, out, 0, length * 2);
            return out;
        }
        if (size >= 2 * GRAIN && holds(pcm, from, to)) {
            short[] out = piece(pcm, from, to, length);
            fadeOut(out, length, Math.min(64, length / 4));
            return out;
        }
        return place(pcm, from, to, length);
    }

    /**
     * Whether the sound holds between two hits (its last 20 ms are no more than 20 dB under its first 20 ms), so
     * it needs stretching; a hit that dies away does not.
     */
    static boolean holds(short[] pcm, int from, int to) {
        int w = Math.min(Sample.RATE / 50, (to - from) / 3);
        double head = 0.0;
        double tail = 0.0;
        for (int f = 0; f < w; f++) {
            double x = pcm[2 * (from + f)] + pcm[2 * (from + f) + 1];
            double y = pcm[2 * (to - w + f)] + pcm[2 * (to - w + f) + 1];
            head += x * x;
            tail += y * y;
        }
        return tail >= 0.01 * head;
    }

    /**
     * Frames [from, to) as they are, {@code length} frames long: cut short with a 3 ms fade, or ending with a
     * 5 ms fade and then silence.
     */
    static short[] place(short[] pcm, int from, int to, int length) {
        short[] out = new short[length * 2];
        int keep = Math.min(to - from, length);
        System.arraycopy(pcm, from * 2, out, 0, keep * 2);
        int fade = (to - from > length ? 3 : 5) * Sample.RATE / 1000;
        fadeOut(out, keep, Math.min(fade, keep / 4));
        return out;
    }

    /** Raised-cosine fade over the {@code fade} frames before {@code end}. */
    static void fadeOut(short[] pcm, int end, int fade) {
        for (int f = end - fade; f < end; f++) {
            float t = (float) (f - (end - fade) + 1) / (fade + 1);
            float g = 0.5f + 0.5f * (float) Math.cos(Math.PI * t);
            pcm[2 * f] = (short) Math.round(pcm[2 * f] * g);
            pcm[2 * f + 1] = (short) Math.round(pcm[2 * f + 1] * g);
        }
    }
}
