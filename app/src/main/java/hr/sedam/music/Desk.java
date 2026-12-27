package hr.sedam.music;

/**
 * The mixing desk, built like an analogue console with its outboard.
 * <ul>
 *   <li>Channel strips: every drum pad gets a high-pass by its role (no rumble or mud piling up), the hats and the
 *       shaker a high shelf down (they were the loudest thing in the mix's top), and a send to the drum room.</li>
 *   <li>Drum bus: drums and Bitey meet here. A short, dark room; a VCA glue compressor whose side-chain ignores the
 *       lows (the kick does not pump the bus) and whose slow attack lets every hit through; parallel ("New York")
 *       compression under it for body; console saturation (soft, rising with level, a little even, a little odd).</li>
 *   <li>Mix bus: a gentle bus compressor and a true-peak look-ahead limiter at -1 dBTP, instead of clipping.</li>
 * </ul>
 * Body (0–1) sets how hard the drum bus works: glue, parallel body and room.
 */
final class Desk {
    /**
     * A state that has died away to almost nothing (under -400 dB) becomes 0. Left alone it would sink into the
     * denormal floats, which a processor works through many times slower: after Stop the engine could no longer
     * keep up with the speaker and it crackled and roared.
     */
    static float flush(float v) {
        return Math.abs(v) < 1.0e-20f ? 0.0f : v;
    }

    /** High-pass (Hz) and room send of each pad by its role: Kick, Snare, Hat, Open, Clap, Rim, Shake, Perc. */
    static final float[] CUT = {24.0f, 48.0f, 150.0f, 130.0f, 80.0f, 90.0f, 180.0f, 38.0f};
    static final float[] SEND = {0.02f, 0.32f, 0.07f, 0.12f, 0.26f, 0.24f, 0.1f, 0.18f};
    /**
     * How much of each pad the overheads hear (the kit's top, over about 600 Hz, from a spaced pair above it): the
     * kick none, the cymbals, shaker and hand percussion most.
     */
    static final float[] AIR = {0.0f, 0.45f, 0.8f, 0.8f, 0.6f, 0.5f, 0.8f, 0.55f};
    /** The hats and the shaker sit under the rest: a high shelf (dB over 6 kHz) on their strips. */
    static final float[] TOP = {0.0f, 0.0f, -4.0f, -4.0f, 0.0f, 0.0f, -4.0f, 0.0f};
    /** Where the limiter holds the true peak: -1 dBTP. */
    static final float CEILING = 0.891f;

    final int sr;
    private final Biquad[] cutL = new Biquad[8];
    private final Biquad[] cutR = new Biquad[8];
    private final Biquad[] topL = new Biquad[8];
    private final Biquad[] topR = new Biquad[8];
    private final int[] idle = new int[8];
    private final int rest;
    final Room room;
    /** The overheads: the top of the kit, spread as a spaced pair hears it (only in the sides: mono is unchanged). */
    private final Biquad airA;
    private final Biquad airB;
    private final Biquad airTop;
    private final Spread spread;
    final Comp glue;
    final Comp fat;
    final Comp bus;
    final Limiter limiter;
    private final Biquad sideL;
    private final Biquad sideR;
    private final Biquad darkL;
    private final Biquad darkR;
    private final float busSide;
    private float busLow;
    private final Console consoleL = new Console();
    /** The mix's voice, before the colours: one balance fitted to the average of finished records. */
    private final Biquad[][] voice = new Biquad[2][];
    float voiceL;
    float voiceR;
    private final Console consoleR = new Console();
    /** Drum bus out (after drums(...)) and mix out (after master(...)). */
    float L;
    float R;
    float outL;
    float outR;

    Desk(int sr) {
        this.sr = sr;
        for (int pad = 0; pad < 8; pad++) {
            this.cutL[pad] = Biquad.highPass(CUT[pad], 0.6, sr);
            this.cutR[pad] = Biquad.highPass(CUT[pad], 0.6, sr);
            if (TOP[pad] != 0.0f) {
                this.topL[pad] = Biquad.shelf(false, 6000.0, TOP[pad], sr);
                this.topR[pad] = Biquad.shelf(false, 6000.0, TOP[pad], sr);
            }
        }
        this.rest = sr / 2;
        this.room = new Room(sr);
        this.airA = Biquad.highPass(600.0, 0.5412, sr);
        this.airB = Biquad.highPass(600.0, 1.3066, sr);
        this.airTop = Biquad.lowPass(11000.0, 0.7, sr);
        this.spread = new Spread(sr);
        this.glue = new Comp(sr, -17.0f, 3.0f, 8.0f, 0.009f, 0.16f);
        this.fat = new Comp(sr, -28.0f, 5.0f, 6.0f, 0.003f, 0.09f);
        this.bus = new Comp(sr, -11.0f, 2.0f, 10.0f, 0.03f, 0.3f);
        this.limiter = new Limiter(sr);
        this.sideL = Biquad.highPass(95.0, 0.7, sr);
        this.sideR = Biquad.highPass(95.0, 0.7, sr);
        this.darkL = Biquad.lowPass(7500.0, 0.6, sr);
        this.darkR = Biquad.lowPass(7500.0, 0.6, sr);
        this.busSide = Master.lp(70.0f, sr);
        for (int c = 0; c < 2; c++) {
            this.voice[c] = new Biquad[]{Biquad.highPass(40.0, 0.7, sr), Biquad.shelf(true, 150.0, 3.0, sr),
                    Biquad.peak(1200.0, 0.8, 1.0, sr), Biquad.peak(3000.0, 0.8, -1.0, sr), Biquad.shelf(false, 6000.0, -6.0, sr)};
        }
    }

    /**
     * The voice of the whole mix (chords, bass, drums, Bitey), before the colours: one balance that sounds about
     * right wherever it plays, not tuned to any one device. Fitted so the mix of all twelve sounds sits, on average,
     * on the long-term spectrum of finished commercial records (each octave within ~1.5 dB): rumble under 40 Hz
     * goes, +3 dB under 150 Hz, +1 dB at 1.2 kHz, -1 dB at 3 kHz, -6 dB over 6 kHz (the hats were far too hot).
     * The colours then add their own character on top. Result in voiceL, voiceR.
     */
    void voice(float l, float r) {
        for (Biquad stage : this.voice[0]) {
            l = stage.run(l);
        }
        for (Biquad stage : this.voice[1]) {
            r = stage.run(r);
        }
        this.voiceL = l;
        this.voiceR = r;
    }

    /**
     * One frame of the drum bus: the eight pads (each already at its level and pan) and Bitey meet, go through the
     * room, the glue, the parallel compression and the console. Result in L, R.
     */
    void drums(float[] padL, float[] padR, float level, float bitesL, float bitesR, float body) {
        float sumL = 0.0f;
        float sumR = 0.0f;
        float send = 0.0f;
        float air = 0.0f;
        for (int pad = 0; pad < 8; pad++) {
            float x = padL[pad];
            float y = padR[pad];
            if (x == 0.0f && y == 0.0f) {
                if (this.idle[pad] >= this.rest) {
                    continue;
                }
                if (++this.idle[pad] == this.rest) {
                    this.cutL[pad].clear();
                    this.cutR[pad].clear();
                    if (this.topL[pad] != null) {
                        this.topL[pad].clear();
                        this.topR[pad].clear();
                    }
                    continue;
                }
            } else {
                this.idle[pad] = 0;
            }
            x = this.cutL[pad].run(x);
            y = this.cutR[pad].run(y);
            if (this.topL[pad] != null) {
                x = this.topL[pad].run(x);
                y = this.topR[pad].run(y);
            }
            sumL += x;
            sumR += y;
            send += (x + y) * SEND[pad];
            air += (x + y) * AIR[pad];
        }
        sumL = sumL * level + bitesL;
        sumR = sumR * level + bitesR;
        send = send * level + (bitesL + bitesR) * 0.07f;
        this.room.process(send * 0.5f);
        float wet = 0.5f + 0.6f * body;
        // the overheads: what they add is only a difference between left and right (a side signal), so the kit
        // opens up on speakers and headphones and a phone's mono speaker plays exactly what it did
        float side = this.spread.process(this.airTop.run(this.airB.run(this.airA.run(air * level * 0.5f)))) * WIDTH;
        float inL = sumL + this.room.L * wet + side;
        float inR = sumR + this.room.R * wet - side;

        // glue: VCA bus compressor, side-chain high-passed, ratio rises with Body
        this.glue.ratio = Math.round((1.6f + 2.4f * body) * 50.0f) / 50.0f;
        float key = Math.max(Math.abs(this.sideL.run(inL)), Math.abs(this.sideR.run(inR)));
        float g = this.glue.gain(key) * this.glue.makeup(0.45f);
        // parallel compression: squashed hard, darker, blended under the dry hits
        float f = this.fat.gain(Math.max(Math.abs(inL), Math.abs(inR)));
        float blend = 0.42f * body * this.fat.makeup(0.8f) * f;
        float l = inL * g + this.darkL.run(inL) * blend;
        float r = inR * g + this.darkR.run(inR) * blend;
        this.L = this.consoleL.run(l);
        this.R = this.consoleR.run(r);
    }

    /** The end of the mix: a gentle bus compressor (side-chain ignores the lowest lows) and the true-peak limiter. */
    void master(float l, float r) {
        float mid = (l + r) * 0.5f;
        this.busLow += this.busSide * (mid - this.busLow);
        float key = Math.max(Math.abs(l - this.busLow), Math.abs(r - this.busLow));
        float g = this.bus.gain(key) * this.bus.makeup(0.5f);
        this.limiter.process(l * g, r * g);
        this.outL = this.limiter.L;
        this.outR = this.limiter.R;
    }

    void clear() {
        this.room.clear();
        this.spread.clear();
        this.airA.clear();
        this.airB.clear();
        this.airTop.clear();
    }

    /**
     * Smooth saturation that never kinks: x / sqrt(1 + (k x)^2). Near silence it is clean (the distortion falls
     * with the square of the level, unlike x / (1 + |x|)); loud, it rounds off towards 1 / k.
     */
    static float soft(float x, float k) {
        float kx = k * x;
        return x / (float) Math.sqrt(1.0f + kx * kx);
    }

    /**
     * Console channel colour: a gentle polynomial (a little 2nd, a little 3rd harmonic, rising with level, nothing
     * above the 3rd), run at 2× so it does not alias, and a DC blocker for the even part.
     */
    static final class Console {
        private float in;
        private float out;
        private final Twice twice = new Twice();

        private static float curve(float x) {
            float c = Math.max(-1.8f, Math.min(1.8f, x));
            return x + 0.018f * c * c - 0.055f * c * c * c;
        }

        /** At 2× ({@link Twice}): the 3rd harmonic of the hats stays above the band instead of folding back. */
        float run(float x) {
            this.twice.up(x);
            float y = this.twice.down(curve(this.twice.a), curve(this.twice.b));
            float dc = flush(y - this.in + 0.9995f * this.out);
            this.in = y;
            this.out = dc;
            return dc;
        }
    }

    /** Biquad, transposed direct form II (RBJ cookbook). */
    static final class Biquad {
        final float b0;
        final float b1;
        final float b2;
        final float a1;
        final float a2;
        private float z1;
        private float z2;

        Biquad(double b0, double b1, double b2, double a0, double a1, double a2) {
            this.b0 = (float) (b0 / a0);
            this.b1 = (float) (b1 / a0);
            this.b2 = (float) (b2 / a0);
            this.a1 = (float) (a1 / a0);
            this.a2 = (float) (a2 / a0);
        }

        static Biquad highPass(double hz, double q, int sr) {
            double w = 2.0 * Math.PI * Math.min(hz, sr * 0.45) / sr;
            double alpha = Math.sin(w) / (2.0 * q);
            double cos = Math.cos(w);
            return new Biquad((1.0 + cos) / 2.0, -(1.0 + cos), (1.0 + cos) / 2.0, 1.0 + alpha, -2.0 * cos, 1.0 - alpha);
        }

        static Biquad lowPass(double hz, double q, int sr) {
            double w = 2.0 * Math.PI * Math.min(hz, sr * 0.45) / sr;
            double alpha = Math.sin(w) / (2.0 * q);
            double cos = Math.cos(w);
            return new Biquad((1.0 - cos) / 2.0, 1.0 - cos, (1.0 - cos) / 2.0, 1.0 + alpha, -2.0 * cos, 1.0 - alpha);
        }

        static Biquad peak(double hz, double q, double db, int sr) {
            double g = Math.pow(10.0, db / 40.0);
            double w = 2.0 * Math.PI * Math.min(hz, sr * 0.45) / sr;
            double alpha = Math.sin(w) / (2.0 * q);
            double cos = Math.cos(w);
            return new Biquad(1.0 + alpha * g, -2.0 * cos, 1.0 - alpha * g, 1.0 + alpha / g, -2.0 * cos, 1.0 - alpha / g);
        }

        /** Shelf with slope 1: low (true) or high. */
        static Biquad shelf(boolean low, double hz, double db, int sr) {
            double g = Math.pow(10.0, db / 40.0);
            double w = 2.0 * Math.PI * Math.min(hz, sr * 0.45) / sr;
            double cos = Math.cos(w);
            double alpha = Math.sin(w) / 2.0 * Math.sqrt(2.0);
            double s = 2.0 * Math.sqrt(g) * alpha;
            if (low) {
                return new Biquad(g * ((g + 1) - (g - 1) * cos + s), 2 * g * ((g - 1) - (g + 1) * cos), g * ((g + 1) - (g - 1) * cos - s),
                        (g + 1) + (g - 1) * cos + s, -2 * ((g - 1) + (g + 1) * cos), (g + 1) + (g - 1) * cos - s);
            }
            return new Biquad(g * ((g + 1) + (g - 1) * cos + s), -2 * g * ((g - 1) + (g + 1) * cos), g * ((g + 1) + (g - 1) * cos - s),
                    (g + 1) - (g - 1) * cos + s, 2 * ((g - 1) - (g + 1) * cos), (g + 1) - (g - 1) * cos - s);
        }

        float run(float x) {
            float y = this.b0 * x + this.z1;
            this.z1 = flush(this.b1 * x - this.a1 * y + this.z2);
            this.z2 = flush(this.b2 * x - this.a2 * y);
            return y;
        }

        void clear() {
            this.z1 = 0.0f;
            this.z2 = 0.0f;
        }
    }

    /** Feed-forward compressor in the log domain: soft knee, separate attack and release, gain reduction in gr (dB). */
    static final class Comp {
        final float threshold;
        float ratio;
        final float knee;
        final float attack;
        final float release;
        private float y;
        /** Current gain reduction in dB (positive). */
        float gr;

        /** The level under which it does nothing at all (the knee's foot), linear. */
        private final float floor;

        Comp(int sr, float threshold, float ratio, float knee, float attack, float release) {
            this.floor = (float) Math.pow(10.0, (threshold - knee * 0.5) / 20.0);
            this.threshold = threshold;
            this.ratio = ratio;
            this.knee = knee;
            this.attack = Voice.coef(attack, sr);
            this.release = Voice.coef(release, sr);
        }

        /** Linear gain for this frame's detector level. */
        float gain(float level) {
            // under the knee and fully released: unity, without a log and an exp every frame
            if (level < this.floor && this.y == 0.0f) {
                this.gr = 0.0f;
                return 1.0f;
            }
            float db = level > 1.0e-6f ? 8.685889f * (float) Math.log(level) : -120.0f;
            float over = db - this.threshold;
            float slope = 1.0f / this.ratio - 1.0f;
            float want;
            if (2.0f * over < -this.knee) {
                want = 0.0f;
            } else if (2.0f * Math.abs(over) <= this.knee) {
                float k = over + this.knee * 0.5f;
                want = slope * k * k / (2.0f * this.knee);
            } else {
                want = slope * over;
            }
            this.y = want < this.y ? this.attack * this.y + (1.0f - this.attack) * want : this.release * this.y + (1.0f - this.release) * want;
            if (this.y > -1.0e-4f && want == 0.0f) {
                this.y = 0.0f; // a ten-thousandth of a dB: released
            }
            this.gr = -this.y;
            return (float) Math.exp(this.y * 0.11512925f);
        }

        private float madeFor = -1.0f;
        private float madeShare;
        private float made = 1.0f;

        /** Make-up gain: a share of what the compressor takes at 6 dB over the threshold. */
        float makeup(float share) {
            if (this.ratio != this.madeFor || share != this.madeShare) {
                this.madeFor = this.ratio;
                this.madeShare = share;
                this.made = (float) Math.exp(share * 6.0f * (1.0f - 1.0f / this.ratio) * 0.11512925f);
            }
            return this.made;
        }
    }

    /**
     * A small dark room: four-line feedback delay network (Householder mixing), damped above ~5 kHz, 0.4 s decay,
     * fed through a 220 Hz high-pass so the lows stay dry and tight.
     */
    /** How wide the overheads open the kit (the side they add, against the top they hear). */
    static final float WIDTH = 0.5f;

    /**
     * The overheads' spacing: three allpasses (2.9, 5.3 and 8.1 ms, as reflections from a kit's nearby surfaces) turn
     * the top of the kit into a signal unlike itself, so added in the sides it reads as width, not as an echo.
     */
    static final class Spread {
        private final float[][] lines = new float[3][];
        private final int[] at = new int[3];
        private static final float G = 0.55f;

        Spread(int sr) {
            double[] ms = {2.9, 5.3, 8.1};
            for (int k = 0; k < 3; k++) {
                this.lines[k] = new float[Math.max(2, (int) Math.round(ms[k] * sr / 1000.0))];
            }
        }

        float process(float x) {
            for (int k = 0; k < 3; k++) {
                float[] line = this.lines[k];
                int i = this.at[k];
                float d = line[i];
                float v = x + G * d;
                line[i] = Math.abs(v) < 1.0e-20f ? 0.0f : v;
                x = d - G * v;
                this.at[k] = i + 1 == line.length ? 0 : i + 1;
            }
            return x;
        }

        void clear() {
            for (float[] line : this.lines) {
                java.util.Arrays.fill(line, 0.0f);
            }
        }
    }

    static final class Room {
        private static final int[] LENGTHS = {683, 911, 1187, 1471};
        private final float[][] lines = new float[4][];
        private final int[] pos = new int[4];
        private final float[] feedback = new float[4];
        private final float[] damp = new float[4];
        private final float dampK;
        private final float lowK;
        private float low;
        private final float[] pre;
        private int prePos;
        float L;
        float R;

        Room(int sr) {
            for (int i = 0; i < 4; i++) {
                int length = Math.max(64, Math.round(LENGTHS[i] * sr / 48000.0f));
                this.lines[i] = new float[length];
                this.feedback[i] = (float) Math.pow(10.0, -3.0 * length / (0.4 * sr));
            }
            this.dampK = Master.lp(5200.0f, sr);
            this.lowK = Master.lp(220.0f, sr);
            this.pre = new float[Math.max(1, Math.round(sr * 0.007f))];
        }

        void process(float in) {
            this.low += this.lowK * (in - this.low);
            float x = this.pre[this.prePos];
            this.pre[this.prePos] = in - this.low;
            if (++this.prePos == this.pre.length) {
                this.prePos = 0;
            }
            float o0 = this.damp[0] += this.dampK * (this.lines[0][this.pos[0]] - this.damp[0]);
            float o1 = this.damp[1] += this.dampK * (this.lines[1][this.pos[1]] - this.damp[1]);
            float o2 = this.damp[2] += this.dampK * (this.lines[2][this.pos[2]] - this.damp[2]);
            float o3 = this.damp[3] += this.dampK * (this.lines[3][this.pos[3]] - this.damp[3]);
            float half = (o0 + o1 + o2 + o3) * 0.5f;
            write(0, x + this.feedback[0] * (o0 - half));
            write(1, -x + this.feedback[1] * (o1 - half));
            write(2, x + this.feedback[2] * (o2 - half));
            write(3, -x + this.feedback[3] * (o3 - half));
            this.L = (o0 - o2 * 0.7f + o1 * 0.3f) * 0.6f;
            this.R = (o1 - o3 * 0.7f + o2 * 0.3f) * 0.6f;
        }

        private void write(int i, float v) {
            float[] line = this.lines[i];
            line[this.pos[i]] = Math.abs(v) < 1.0e-20f ? 0.0f : v;
            if (++this.pos[i] == line.length) {
                this.pos[i] = 0;
            }
        }

        void clear() {
            for (float[] line : this.lines) {
                java.util.Arrays.fill(line, 0.0f);
            }
            java.util.Arrays.fill(this.damp, 0.0f);
            java.util.Arrays.fill(this.pre, 0.0f);
            this.low = 0.0f;
        }
    }

    /**
     * True-peak look-ahead limiter. The peak between samples is estimated with a cubic at three in-between points;
     * the needed gain is held for the look-ahead and averaged over it, so the gain is already down when the peak
     * comes out of the delay, with no clipping and no click; then it recovers in about 80 ms.
     */
    static final class Limiter {
        private final float[] left;
        private final float[] right;
        private final float[] need;
        private final float[] held;
        private int cursor;
        private int at;
        private double sum;
        private float least = 1.0f;
        private float limit = 1.0f;
        private int hold;
        private final float release;
        private float x0;
        private float x1;
        private float x2;
        private float y0;
        private float y1;
        private float y2;
        float L;
        float R;
        /** Gain reduction 0..1 for the meter. */
        float reduction;

        Limiter(int sr) {
            int length = Math.max(8, Math.round(sr * 0.0015f));
            this.left = new float[length];
            this.right = new float[length];
            this.need = new float[length + 1];
            this.held = new float[length + 1];
            java.util.Arrays.fill(this.need, 1.0f);
            java.util.Arrays.fill(this.held, 1.0f);
            this.sum = this.need.length;
            this.release = 1.0f - Voice.coef(0.08f, sr);
        }

        /** Largest of the sample and the cubic estimate at 1/4, 1/2 and 3/4 between the two previous samples. */
        private static float truePeak(float a, float b, float c, float d) {
            float peak = Math.abs(d);
            peak = Math.max(peak, Math.abs(Dsp.hermite(a, b, c, d, 0.25f)));
            peak = Math.max(peak, Math.abs(Dsp.hermite(a, b, c, d, 0.5f)));
            return Math.max(peak, Math.abs(Dsp.hermite(a, b, c, d, 0.75f)));
        }

        void process(float l, float r) {
            float level = Math.max(truePeak(this.x0, this.x1, this.x2, l), truePeak(this.y0, this.y1, this.y2, r));
            this.x0 = this.x1;
            this.x1 = this.x2;
            this.x2 = l;
            this.y0 = this.y1;
            this.y1 = this.y2;
            this.y2 = r;
            float allow = level > CEILING ? CEILING / level : 1.0f;
            float leaving = this.need[this.at];
            this.need[this.at] = allow;
            if (allow <= this.least) {
                this.least = allow;
            } else if (leaving <= this.least) {
                this.least = 1.0f;
                for (float v : this.need) {
                    if (v < this.least) {
                        this.least = v;
                    }
                }
            }
            this.sum += this.least - this.held[this.at];
            this.held[this.at] = this.least;
            if (++this.at == this.need.length) {
                this.at = 0;
            }
            float smooth = (float) Math.min(1.0, this.sum / this.need.length);
            if (smooth <= this.limit) {
                this.limit = smooth;
                this.hold = this.left.length;
            } else if (this.hold > 0) {
                this.hold--;
            } else {
                this.limit += this.release * (smooth - this.limit);
            }
            float outL = this.left[this.cursor] * this.limit;
            float outR = this.right[this.cursor] * this.limit;
            this.left[this.cursor] = l;
            this.right[this.cursor] = r;
            if (++this.cursor == this.left.length) {
                this.cursor = 0;
            }
            this.L = Math.max(-CEILING, Math.min(CEILING, outL));
            this.R = Math.max(-CEILING, Math.min(CEILING, outR));
            this.reduction = 1.0f - this.limit;
        }
    }
}
