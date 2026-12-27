package hr.sedam.music;

import java.util.Arrays;

/**
 * The channel settings of the eight drum pads or the eight bites, beside their level and pitch: pan, decay (how much
 * of the sound plays before it fades), tone (one knob: left darker, down to a 280 Hz low-pass; right thinner, up to
 * a 2.5 kHz high-pass; the middle is open) and the two sends to the {@link Rack} (reverb and delay). All 0–100.
 * {@link Bank} plays them on the audio thread.
 */
final class Strips {
    static final int SIZE = 40;
    final int[] pan = new int[8];
    final int[] decay = new int[8];
    final int[] tone = new int[8];
    final int[] rev = new int[8];
    final int[] dly = new int[8];

    Strips(int[] pan, int[] rev) {
        System.arraycopy(pan, 0, this.pan, 0, 8);
        System.arraycopy(rev, 0, this.rev, 0, 8);
        Arrays.fill(this.decay, 100);
        Arrays.fill(this.tone, 50);
    }

    Strips(Strips strips) {
        copy(strips.pan, this.pan);
        copy(strips.decay, this.decay);
        copy(strips.tone, this.tone);
        copy(strips.rev, this.rev);
        copy(strips.dly, this.dly);
    }

    private static void copy(int[] from, int[] to) {
        System.arraycopy(from, 0, to, 0, 8);
    }

    void save(int[] out, int at) {
        System.arraycopy(this.pan, 0, out, at, 8);
        System.arraycopy(this.decay, 0, out, at + 8, 8);
        System.arraycopy(this.tone, 0, out, at + 16, 8);
        System.arraycopy(this.rev, 0, out, at + 24, 8);
        System.arraycopy(this.dly, 0, out, at + 32, 8);
    }

    void read(int[] in, int at) {
        int[][] all = {this.pan, this.decay, this.tone, this.rev, this.dly};
        for (int k = 0; k < 5; k++) {
            for (int i = 0; i < 8; i++) {
                all[k][i] = Math.max(0, Math.min(100, in[at + k * 8 + i]));
            }
        }
    }

    /** Pan -1..1 of a channel. */
    float pan(int channel) {
        return (this.pan[channel] - 50) * 0.02f;
    }

    /** The pan as shown: C, L 40, R 20. */
    static String panText(int value) {
        return value == 50 ? "C" : (value < 50 ? "L " : "R ") + Math.abs(value - 50) * 2;
    }

    /** The tone as shown: open, or how far darker (−) or thinner (+). */
    static String toneText(int value) {
        return value == 50 ? "Open" : (value < 50 ? "Dark " : "Thin ") + Math.abs(value - 50) * 2;
    }

    /**
     * The decay's fade at {@code pos} frames into a sound {@code length} frames long: 1 while it holds, then a
     * cosine fade to 0. At 100 the whole sound plays; lower, it is cut shorter (to 3 % of it at 0, never under
     * 20 ms), the fade taking the last half.
     */
    static float decay(int value, double pos, double length, int sr) {
        if (value >= 100) {
            return 1.0f;
        }
        float d = value * 0.01f;
        double end = Math.max(0.02 * sr, length * (0.03 + 0.97 * d * d));
        double hold = end * 0.5;
        if (pos <= hold) {
            return 1.0f;
        }
        if (pos >= end) {
            return 0.0f;
        }
        return (float) (0.5 + 0.5 * Math.cos(Math.PI * (pos - hold) / (end - hold)));
    }

    /**
     * Eight channels on the audio thread: each channel's tone (a low-pass and a high-pass, state-variable, their
     * cutoffs gliding so a drag never clicks; skipped while open) and pan, and the sums sent to the rack.
     */
    static final class Bank {
        private final int sr;
        private final float[] lowG = new float[8];
        private final float[] highG = new float[8];
        private final float[][] state = new float[8][8];
        private final float open;
        private final float shut;
        private final int[] wanted = new int[8];
        private final float[] lowWant = new float[8];
        private final float[] highWant = new float[8];
        float revL;
        float revR;
        float dlyL;
        float dlyR;
        float l;
        float r;

        Bank(int sr) {
            this.sr = sr;
            this.open = g(Math.min(20000.0, 0.45 * sr));
            this.shut = g(20.0);
            for (int c = 0; c < 8; c++) {
                this.lowG[c] = this.open;
                this.highG[c] = this.shut;
                this.lowWant[c] = this.open;
                this.highWant[c] = this.shut;
                this.wanted[c] = 50;
            }
        }

        private float g(double hz) {
            return (float) Math.tan(Math.PI * hz / this.sr);
        }

        void begin() {
            this.revL = 0.0f;
            this.revR = 0.0f;
            this.dlyL = 0.0f;
            this.dlyR = 0.0f;
        }

        /** One channel's frame (mono-ish source x, y already at its level): tone, pan, sends. Result in l, r. */
        void run(int c, Strips strips, float x, float y) {
            int tone = strips.tone[c];
            if (tone != this.wanted[c]) {
                this.wanted[c] = tone;
                this.lowWant[c] = tone < 50 ? g(20000.0 * Math.pow(280.0 / 20000.0, (50 - tone) / 50.0)) : this.open;
                this.highWant[c] = tone > 50 ? g(20.0 * Math.pow(2500.0 / 20.0, (tone - 50) / 50.0)) : this.shut;
                if (tone != 50 && this.lowG[c] == this.open && this.highG[c] == this.shut) {
                    Arrays.fill(this.state[c], 0.0f);
                }
            }
            float lg = this.lowG[c];
            float hg = this.highG[c];
            if (lg != this.lowWant[c] || hg != this.highWant[c]) {
                lg += 0.002f * (this.lowWant[c] - lg) + Math.signum(this.lowWant[c] - lg) * Math.min(Math.abs(this.lowWant[c] - lg), 1.0e-5f);
                hg += 0.002f * (this.highWant[c] - hg) + Math.signum(this.highWant[c] - hg) * Math.min(Math.abs(this.highWant[c] - hg), 1.0e-5f);
                if (Math.abs(lg - this.lowWant[c]) < 1.0e-5f * this.lowWant[c]) {
                    lg = this.lowWant[c];
                }
                if (Math.abs(hg - this.highWant[c]) < 1.0e-5f * this.highWant[c]) {
                    hg = this.highWant[c];
                }
                this.lowG[c] = lg;
                this.highG[c] = hg;
            }
            if (lg != this.open || hg != this.shut) {
                float[] s = this.state[c];
                x = high(s, 4, hg, low(s, 0, lg, x));
                y = high(s, 6, hg, low(s, 2, lg, y));
            }
            float pan = strips.pan(c);
            float outL = x * (1.0f - pan);
            float outR = y * (1.0f + pan);
            this.l = outL;
            this.r = outR;
            float rev = strips.rev[c];
            if (rev > 0.0f) {
                rev = rev * rev * 3.0e-4f;
                this.revL += outL * rev;
                this.revR += outR * rev;
            }
            float dly = strips.dly[c];
            if (dly > 0.0f) {
                dly = dly * dly * 3.0e-4f;
                this.dlyL += outL * dly;
                this.dlyR += outR * dly;
            }
        }

        /** Zavalishin's state-variable filter (TPT, Q 0.707): its low-pass and high-pass outputs. */
        private static float low(float[] s, int at, float g, float x) {
            float a1 = 1.0f / (1.0f + g * (g + 1.4142135f));
            float a2 = g * a1;
            float a3 = g * a2;
            float v3 = x - s[at + 1];
            float v1 = a1 * s[at] + a2 * v3;
            float v2 = s[at + 1] + a2 * s[at] + a3 * v3;
            s[at] = flush(2.0f * v1 - s[at]);
            s[at + 1] = flush(2.0f * v2 - s[at + 1]);
            return v2;
        }

        private static float high(float[] s, int at, float g, float x) {
            float a1 = 1.0f / (1.0f + g * (g + 1.4142135f));
            float a2 = g * a1;
            float a3 = g * a2;
            float v3 = x - s[at + 1];
            float v1 = a1 * s[at] + a2 * v3;
            float v2 = s[at + 1] + a2 * s[at] + a3 * v3;
            s[at] = flush(2.0f * v1 - s[at]);
            s[at + 1] = flush(2.0f * v2 - s[at + 1]);
            return x - 1.4142135f * v1 - v2;
        }

        private static float flush(float x) {
            return Math.abs(x) < 1.0e-20f ? 0.0f : x;
        }
    }
}
