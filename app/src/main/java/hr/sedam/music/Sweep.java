package hr.sedam.music;

/**
 * Bitey's filter sweep, a filter with a character of its own (no setting): dragged left it is a four-pole
 * transistor ladder low-pass (after the Moog ladder: four one-poles in a loop, the loop driven into soft
 * saturation, so the resonance sings and thickens instead of whistling); dragged right a two-pole high-pass with
 * a resonance that bites (after the Korg MS-20: the peak itself saturates). The further the sweep, the more
 * resonance. Zero-delay-feedback (TPT) structures after Zavalishin, "The Art of VA Filter Design"; both run at 2×
 * ({@link Twice}) so the saturation does not alias. Open and untouched, the sound goes straight through (the 2×
 * trip cost about a tenth of the whole engine for nothing); touched, the 2× path warms up for 3 ms and fades in over
 * 5 ms, and let go it fades back out, so engaging the filter never clicks or jumps in phase.
 */
final class Sweep {
    private final int sr2;
    private final Twice[] twice = {new Twice(), new Twice()};
    /** Per channel: the ladder's four states, then the high-pass's two. */
    private final float[][] s = new float[2][6];
    private boolean high;
    /** This frame's settings, for a second filter that follows this one ({@link #follow}). */
    private float depth;
    private float g;
    /** The depth the filtered path last ran at: let go, it keeps running there while it fades out. */
    private float lastDepth;
    float L;
    float R;
    /** Open and resting: the sound goes straight through. */
    private boolean cold = true;
    /** How much of the filtered (2×) path is heard, 0…1, and frames left before it starts to fade in. */
    private float wet;
    private int warm;
    private final float fade;
    private final int warmUp;

    Sweep(int sr) {
        this.sr2 = 2 * sr;
        this.fade = 1.0f / (0.005f * sr);
        this.warmUp = Math.round(0.003f * sr);
    }

    /** Leaves rest: the 2× path starts from silence and is not heard until it has settled. */
    private void wake() {
        this.cold = false;
        this.twice[0].clear();
        this.twice[1].clear();
        java.util.Arrays.fill(this.s[0], 0.0f);
        java.util.Arrays.fill(this.s[1], 0.0f);
    }

    /** One frame; {@code sweep} -1 (low-pass, darkest) … 0 (open) … 1 (high-pass, thinnest). */
    void process(float l, float r, float sweep) {
        float depth = Math.abs(sweep);
        if (depth < 2.0e-4f) {
            this.depth = 0.0f;
            if (this.cold) {
                this.L = l;
                this.R = r;
                return;
            }
            // let go: the filter keeps running where it was (nearly open) while it fades out, so nothing jumps
            float pl = channel(0, l, this.g, this.lastDepth, this.high);
            float pr = channel(1, r, this.g, this.lastDepth, this.high);
            this.warm = 0;
            this.wet -= this.fade;
            if (this.wet <= 0.0f) {
                this.wet = 0.0f;
                this.cold = true;
            }
            this.L = l + (pl - l) * this.wet;
            this.R = r + (pr - r) * this.wet;
            return;
        }
        if (this.cold) {
            wake();
            this.wet = 0.0f;
            this.warm = this.warmUp;
        }
        boolean high = sweep > 0.0f;
        if (high != this.high) {
            this.high = high;
            java.util.Arrays.fill(this.s[0], 0.0f);
            java.util.Arrays.fill(this.s[1], 0.0f);
        }
        double hz = high ? 20.0 * Math.pow(6000.0 / 20.0, depth) : 20000.0 * Math.pow(150.0 / 20000.0, depth);
        float g = (float) Math.tan(Math.PI * Math.min(hz, 0.45 * this.sr2) / this.sr2);
        this.depth = depth;
        this.lastDepth = depth;
        this.g = g;
        float pl = channel(0, l, g, depth, high);
        float pr = channel(1, r, g, depth, high);
        if (this.warm > 0) {
            this.warm--;
        } else if (this.wet < 1.0f) {
            this.wet = Math.min(1.0f, this.wet + this.fade);
        }
        this.L = l + (pl - l) * this.wet;
        this.R = r + (pr - r) * this.wet;
    }

    /**
     * The same filter, at the same place, on another pair of signals (the bites' sends to the reverb and delay:
     * they used to reach the rack unfiltered, so a closed filter still rang out bright and full in the reverb).
     */
    void follow(Sweep lead, float l, float r) {
        if (lead.cold) {
            this.cold = true;
            this.L = l;
            this.R = r;
            return;
        }
        if (this.cold) {
            wake();
        }
        float pl;
        float pr;
        if (this.high != lead.high) {
            this.high = lead.high;
            java.util.Arrays.fill(this.s[0], 0.0f);
            java.util.Arrays.fill(this.s[1], 0.0f);
        }
        this.depth = lead.depth;
        pl = channel(0, l, lead.g, lead.lastDepth, lead.high);
        pr = channel(1, r, lead.g, lead.lastDepth, lead.high);
        this.L = l + (pl - l) * lead.wet;
        this.R = r + (pr - r) * lead.wet;
    }

    private float channel(int c, float x, float g, float depth, boolean high) {
        Twice t = this.twice[c];
        t.up(x);
        float a = high ? highPass(this.s[c], t.a, g, depth) : ladder(this.s[c], t.a, g, depth);
        float b = high ? highPass(this.s[c], t.b, g, depth) : ladder(this.s[c], t.b, g, depth);
        return t.down(a, b);
    }

    /**
     * The ladder: four TPT one-poles, the fourth fed back (resonance k from 0 up to 3 of the 4 where it would
     * ring on its own, rising with the sweep), the loop's input through a soft saturator; the input is lifted by
     * (1 + 0.85 k), so engaging the filter does not drop the level (it did, by 2–3 dB) and the lows thin out only
     * about 1 dB at full resonance, as on the original.
     */
    private static float ladder(float[] s, float x, float g, float depth) {
        float k = 3.0f * (float) Math.pow(depth, 0.8);
        float big = g / (1.0f + g);
        float beta = 1.0f - big;
        float g2 = big * big;
        float g4 = g2 * g2;
        float sum = big * g2 * beta * s[0] + g2 * beta * s[1] + big * beta * s[2] + beta * s[3];
        float in = x * (1.0f + 0.85f * k);
        float y4 = (g4 * in + sum) / (1.0f + k * g4);
        float u = Desk.soft(in - k * y4, 0.5f);
        float y = u;
        for (int i = 0; i < 4; i++) {
            float v = (y - s[i]) * big;
            float out = v + s[i];
            s[i] = flush(out + v);
            y = out;
        }
        return y;
    }

    /**
     * The bite: a resonant state-variable high-pass (from a flat Q 0.67 up to about 2.5). Only the resonant peak
     * saturates (the part above a plain high-pass); the passband stays clean (the whole output used to be
     * saturated, which distorted every normal-level sound by about 1.3 dB of squash).
     */
    private static float highPass(float[] s, float x, float g, float depth) {
        float k = 1.5f - 1.1f * depth;
        float a1 = 1.0f / (1.0f + g * (g + k));
        float a2 = g * a1;
        float a3 = g * a2;
        float v3 = x - s[5];
        float v1 = a1 * s[4] + a2 * v3;
        float v2 = s[5] + a2 * s[4] + a3 * v3;
        s[4] = flush(2.0f * v1 - s[4]);
        s[5] = flush(2.0f * v2 - s[5]);
        return (x - 1.5f * v1 - v2) + Desk.soft((1.5f - k) * v1, 1.4f);
    }

    private static float flush(float x) {
        return Math.abs(x) < 1.0e-20f ? 0.0f : x;
    }
}
