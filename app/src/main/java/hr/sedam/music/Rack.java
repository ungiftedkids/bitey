package hr.sedam.music;

/**
 * The outboard rack: one reverb and one delay for the whole song, fed by every channel's send (each drum pad, each
 * bite; the chords have a rack of their own in {@link Space}) and returned at the end, as on a real console. Time-based effects last, on a
 * return, never through a channel's drive or compressor; their return is filtered so they add space, not mud.
 * <p>
 * Three reverbs and three delays, chosen in the Master dialog (Reverb · Delay); until the player picks one, each
 * follows the Master colour (Clean = plate + digital, Warm = hall + bucket brigade, Dusty = spring + tape):
 * <ul>
 *   <li>Clean: a <b>plate</b> (EMT 140: no early echoes, a whip-like dense onset, smooth bright decay; built as
 *       Dattorro's plate network, after Griesinger) and a clean <b>digital</b> ping-pong delay (a studio rack
 *       delay of the 80s).</li>
 *   <li>Warm: a dark <b>hall</b> (Lexicon 224: bigger, darker, its delays slowly modulated against ringing, 12-bit
 *       floating converters at about 20 kHz) and a <b>bucket-brigade</b> delay (Memory Man: dark, filtered before
 *       and after the chip, softly compressed, a slow wobble).</li>
 *   <li>Dusty: a <b>spring</b> (two springs: each echo a chirp, highs arriving after lows, the drip) and a
 *       <b>tape echo</b> (Space Echo: two playback heads, wow and flutter, the tape saturating and the repeats
 *       losing highs and lows each time round).</li>
 * </ul>
 * The delay is a dotted eighth of the song's tempo; a tempo change glides like tape. Switching a machine
 * crossfades it (about 20 ms); the rack starts on its machines, rests after 12 s of silence on its sends.
 */
final class Rack {
    final int sr;
    final Reverb[] reverbs;
    final Delay[] delays;
    static final String[] REVERBS = {"Plate", "Hall", "Spring"};
    static final String[] DELAYS = {"Digital", "Bucket", "Tape"};
    private final float[] revLevel = new float[3];
    private final float[] dlyLevel = new float[3];
    private final float glide;
    private final Desk.Biquad[] rHp = new Desk.Biquad[2];
    private final Desk.Biquad[] rLp = new Desk.Biquad[2];
    private final Desk.Biquad[] dHp = new Desk.Biquad[2];
    float L;
    float R;
    /** Frames since a send last had any sound; after 12 s every tail is gone and the rack rests. */
    private int idle;
    /**
     * Frames since the reverb's or the delay's own send had sound: after 12 s its tail is gone and that half rests
     * on its own (a delay left at 0 used to run all the time beside a reverb in use).
     */
    private int revIdle;
    private int dlyIdle;
    /** False before the first frame (the rack starts on its machines, no crossfade). */
    private boolean started;
    private final Dsp.Dust dust = new Dsp.Dust(65537);

    Rack(int sr) {
        this.sr = sr;
        // it starts at rest: nothing is computed until a send brings sound
        this.idle = 12 * sr;
        this.revIdle = 12 * sr;
        this.dlyIdle = 12 * sr;
        this.reverbs = new Reverb[]{new Plate(sr, false), new Plate(sr, true), new Spring(sr)};
        this.delays = new Delay[]{new Digital(sr), new Bucket(sr), new TapeEcho(sr)};
        this.glide = 1.0f - (float) Math.exp(-1.0 / (0.02 * sr));
        for (int c = 0; c < 2; c++) {
            // a reverb's lows only blur (the snare's 200 Hz body in a hall is mud): its return starts at 500 Hz
            this.rHp[c] = Desk.Biquad.highPass(500.0, 0.7, sr);
            this.rLp[c] = Desk.Biquad.lowPass(8000.0, 0.7, sr);
            this.dHp[c] = Desk.Biquad.highPass(200.0, 0.7, sr);
        }
    }

    /** One frame: the reverb and delay sends in, the two returns summed in L, R. */
    void process(int reverb, int delay, float revL, float revR, float dlyL, float dlyR, float delayFrames) {
        if (Math.abs(revL) + Math.abs(revR) + Math.abs(dlyL) + Math.abs(dlyR) < 1.0e-15f) {
            if (this.idle >= 12 * this.sr) {
                return;
            }
            if (++this.idle == 12 * this.sr) {
                clear();
                this.L = 0.0f;
                this.R = 0.0f;
                return;
            }
        } else {
            this.idle = 0;
        }
        int limit = 12 * this.sr;
        if (Math.abs(revL) + Math.abs(revR) >= 1.0e-15f) {
            this.revIdle = 0;
        } else if (this.revIdle < limit && ++this.revIdle == limit) {
            for (int k = 0; k < 3; k++) {
                this.reverbs[k].clear();
            }
            for (int c = 0; c < 2; c++) {
                this.rHp[c].clear();
                this.rLp[c].clear();
            }
        }
        if (Math.abs(dlyL) + Math.abs(dlyR) >= 1.0e-15f) {
            this.dlyIdle = 0;
        } else if (this.dlyIdle < limit && ++this.dlyIdle == limit) {
            for (int k = 0; k < 3; k++) {
                this.delays[k].clear();
            }
            for (int c = 0; c < 2; c++) {
                this.dHp[c].clear();
            }
        }
        boolean revOn = this.revIdle < limit;
        boolean dlyOn = this.dlyIdle < limit;
        // dust (Dsp.Dust) so the tails never sink into slow denormal floats while they ring out
        float dust = this.dust.next();
        revL += dust;
        revR -= dust;
        dlyL -= dust;
        dlyR += dust;
        float outRL = 0.0f;
        float outRR = 0.0f;
        float outDL = 0.0f;
        float outDR = 0.0f;
        if (!this.started) {
            this.started = true;
            this.revLevel[reverb] = 1.0f;
            this.dlyLevel[delay] = 1.0f;
        }
        for (int k = 0; k < 3; k++) {
            float g = glide(this.revLevel, k, k == reverb);
            if (g < 0.0f) {
                this.reverbs[k].clear();
            } else if (g > 0.0f && revOn) {
                Reverb machine = this.reverbs[k];
                machine.process(revL * g, revR * g);
                outRL += machine.L;
                outRR += machine.R;
            }
            g = glide(this.dlyLevel, k, k == delay);
            if (g < 0.0f) {
                this.delays[k].clear();
            } else if (g > 0.0f && dlyOn) {
                Delay machine = this.delays[k];
                machine.process(dlyL * g, dlyR * g, delayFrames);
                outDL += machine.L;
                outDR += machine.R;
            }
        }
        this.L = (revOn ? this.rLp[0].run(this.rHp[0].run(outRL)) : 0.0f) + (dlyOn ? this.dHp[0].run(outDL) : 0.0f);
        this.R = (revOn ? this.rLp[1].run(this.rHp[1].run(outRR)) : 0.0f) + (dlyOn ? this.dHp[1].run(outDR) : 0.0f);
    }

    /** A machine's level glides to on or off; 0 = off, -1 = it has just gone off (clear its tail). */
    private float glide(float[] level, int k, boolean on) {
        if (!on && level[k] == 0.0f) {
            return 0.0f;
        }
        level[k] += this.glide * ((on ? 1.0f : 0.0f) - level[k]);
        if (!on && level[k] < 1.0e-4f) {
            level[k] = 0.0f;
            return -1.0f;
        }
        return level[k];
    }

    void clear() {
        for (int k = 0; k < 3; k++) {
            this.reverbs[k].clear();
            this.delays[k].clear();
        }
        for (int c = 0; c < 2; c++) {
            this.rHp[c].clear();
            this.rLp[c].clear();
            this.dHp[c].clear();
        }
    }

    /** A delay line with a cubic read at a fractional distance back. */
    static final class Line {
        final float[] buf;
        int at;

        Line(int length) {
            this.buf = new float[Math.max(4, length)];
        }

        void put(float x) {
            this.buf[this.at] = Math.abs(x) < 1.0e-20f ? 0.0f : x;
            if (++this.at == this.buf.length) {
                this.at = 0;
            }
        }

        /** The sample {@code back} frames ago (1 = the last one put). */
        float get(int back) {
            int i = this.at - back;
            if (i < 0) {
                i += this.buf.length;
            }
            return this.buf[i];
        }

        float read(float back) {
            back = Math.max(2.0f, Math.min(this.buf.length - 3.0f, back));
            int whole = (int) back;
            float frac = back - whole;
            return Dsp.hermite(get(whole - 1), get(whole), get(whole + 1), get(whole + 2), frac);
        }

        void clear() {
            java.util.Arrays.fill(this.buf, 0.0f);
        }
    }

    /** A Schroeder allpass on a line: g is its feedback; {@code mod} reads the line a little shorter or longer. */
    static final class Allpass {
        final Line line;
        final int length;
        final float g;

        Allpass(int length, float g) {
            this.line = new Line(length + 40);
            this.length = length;
            this.g = g;
        }

        float run(float x, float mod) {
            float delayed = mod == 0.0f ? this.line.get(this.length) : this.line.read(this.length + mod);
            float v = x - this.g * delayed;
            this.line.put(v);
            return delayed + this.g * v;
        }

        /** Tap inside the line (for the plate's outputs). */
        float tap(int back) {
            return this.line.get(Math.min(back, this.length));
        }

        void clear() {
            this.line.clear();
        }
    }

    abstract static class Reverb {
        float L;
        float R;

        abstract void process(float l, float r);

        abstract void clear();
    }

    abstract static class Delay {
        float L;
        float R;

        abstract void process(float l, float r, float frames);

        abstract void clear();
    }

    /**
     * Dattorro's plate (J. Dattorro, "Effect Design, Part 1", 1997, after Griesinger's design): band-limit, four
     * input diffusers, then a figure-eight tank of two modulated allpasses, delays, damping and decay, read at
     * fourteen taps. As the EMT 140 plate: bright and smooth; as the Lexicon 224 hall ({@code hall}): 1.45× larger,
     * darker, decaying longer, its modulation deeper, its input through a 12-bit floating converter at ~20 kHz.
     */
    static final class Plate extends Reverb {
        private final boolean hall;
        private final float scale;
        private final Line pre;
        private final int preFrames;
        private final Allpass[] diffuse;
        private final Allpass apL;
        private final Allpass apR;
        private final Line d1L;
        private final Allpass ap2L;
        private final Line d2L;
        private final Line d1R;
        private final Allpass ap2R;
        private final Line d2R;
        private final int n1L;
        private final int n2L;
        private final int n1R;
        private final int n2R;
        private final float bandwidth;
        private final float damping;
        private final float decay;
        private float band;
        private float dampL;
        private float dampR;
        private float lfo;
        private final float lfoStep;
        private final float excursion;
        private float env;
        private final int[] tL;
        private final int[] tR;

        Plate(int sr, boolean hall) {
            this.hall = hall;
            this.scale = (hall ? 1.45f : 1.0f) * sr / 29761.0f;
            this.preFrames = Math.round((hall ? 0.022f : 0.008f) * sr);
            this.pre = new Line(this.preFrames + 4);
            this.diffuse = new Allpass[]{new Allpass(n(142), 0.75f), new Allpass(n(107), 0.75f), new Allpass(n(379), 0.625f), new Allpass(n(277), 0.625f)};
            this.apL = new Allpass(n(672), -0.7f);
            this.n1L = n(4453);
            this.d1L = new Line(this.n1L + 2);
            this.ap2L = new Allpass(n(1800), 0.5f);
            this.n2L = n(3720);
            this.d2L = new Line(this.n2L + 2);
            this.apR = new Allpass(n(908), -0.7f);
            this.n1R = n(4217);
            this.d1R = new Line(this.n1R + 2);
            this.ap2R = new Allpass(n(2656), 0.5f);
            this.n2R = n(3163);
            this.d2R = new Line(this.n2R + 2);
            this.bandwidth = hall ? 0.62f : 0.9995f;
            this.damping = hall ? 0.42f : 0.18f;
            this.decay = hall ? 0.68f : 0.62f;
            this.lfoStep = (float) (2.0 * Math.PI * (hall ? 0.6 : 1.0) / sr);
            this.excursion = (hall ? 16.0f : 8.0f) * sr / 29761.0f;
            this.tL = new int[]{n(266), n(2974), n(1913), n(1996), n(1990), n(187), n(1066)};
            this.tR = new int[]{n(353), n(3627), n(1228), n(2673), n(2111), n(335), n(121)};
        }

        private int n(int samples) {
            return Math.max(2, Math.round(samples * this.scale));
        }

        @Override
        void process(float l, float r) {
            float x = (l + r) * 0.5f;
            if (this.hall) {
                // the 224's converters: 12 bits that shift with the level (gain ranging), so the grain rides on
                // the sound instead of hissing under it
                float a = Math.abs(x);
                this.env += (a > this.env ? 0.01f : 0.0005f) * (a - this.env);
                float step = Math.max(1.0e-5f, this.env) * (1.0f / 2048.0f);
                x = Math.round(x / step) * step;
            }
            this.pre.put(x);
            x = this.pre.get(this.preFrames);
            this.band += this.bandwidth * (x - this.band);
            x = this.band;
            for (Allpass ap : this.diffuse) {
                x = ap.run(x, 0.0f);
            }
            this.lfo += this.lfoStep;
            if (this.lfo > 6.283185307179586) {
                this.lfo -= 6.283185307179586;
            }
            float mod = this.excursion * Voice.sin(this.lfo * 651.8986f);
            float fromR = this.d2R.get(this.n2R) * this.decay;
            float fromL = this.d2L.get(this.n2L) * this.decay;
            // left half
            float a = this.apL.run(x + fromR, mod);
            this.d1L.put(a);
            float b = this.d1L.get(this.n1L);
            this.dampL += (1.0f - this.damping) * (b - this.dampL);
            float c = this.ap2L.run(this.dampL * this.decay, 0.0f);
            this.d2L.put(c);
            // right half
            float a2 = this.apR.run(x + fromL, -mod);
            this.d1R.put(a2);
            float b2 = this.d1R.get(this.n1R);
            this.dampR += (1.0f - this.damping) * (b2 - this.dampR);
            float c2 = this.ap2R.run(this.dampR * this.decay, 0.0f);
            this.d2R.put(c2);
            float yL = this.d1R.get(this.tL[0]) + this.d1R.get(this.tL[1]) - this.ap2R.tap(this.tL[2]) + this.d2R.get(this.tL[3])
                    - this.d1L.get(this.tL[4]) - this.ap2L.tap(this.tL[5]) - this.d2L.get(this.tL[6]);
            float yR = this.d1L.get(this.tR[0]) + this.d1L.get(this.tR[1]) - this.ap2L.tap(this.tR[2]) + this.d2L.get(this.tR[3])
                    - this.d1R.get(this.tR[4]) - this.ap2R.tap(this.tR[5]) - this.d2R.get(this.tR[6]);
            this.L = yL * 0.6f;
            this.R = yR * 0.6f;
        }

        @Override
        void clear() {
            this.pre.clear();
            for (Allpass ap : this.diffuse) {
                ap.clear();
            }
            this.apL.clear();
            this.apR.clear();
            this.ap2L.clear();
            this.ap2R.clear();
            this.d1L.clear();
            this.d2L.clear();
            this.d1R.clear();
            this.d2R.clear();
            this.band = 0.0f;
            this.dampL = 0.0f;
            this.dampR = 0.0f;
            this.env = 0.0f;
        }
    }

    /**
     * Two springs. In a spring, highs travel slower than lows, so every echo is a chirp: here a chain of 64
     * stretched first-order allpasses in each spring's loop (after Parker, "Efficient dispersion generation
     * structures for spring reverb emulation", 2011; stretched 6 frames, so the delay grows from 2 ms at the lows
     * to about 32 ms at 4 kHz), the spring's length as a delay, its band (the transducers: nothing much under
     * 150 Hz or over 4.5 kHz), and the loop's loss. The two springs differ in length.
     */
    static final class Spring extends Reverb {
        private static final int STAGES = 64;
        private static final int STRETCH = 6;
        private final float[][] apX = new float[2][STAGES * STRETCH];
        private final float[][] apY = new float[2][STAGES * STRETCH];
        private final int[] apAt = new int[2];
        private final float a = 0.6f;
        private final Line[] loop = new Line[2];
        private final int[] length = new int[2];
        private final Desk.Biquad[] lp = new Desk.Biquad[2];
        private final Desk.Biquad[] hp = new Desk.Biquad[2];
        private final float[] back = new float[2];
        private final float feedback = 0.8f;

        Spring(int sr) {
            this.length[0] = Math.round(0.0331f * sr);
            this.length[1] = Math.round(0.0419f * sr);
            for (int s = 0; s < 2; s++) {
                this.loop[s] = new Line(this.length[s] + 2);
                this.lp[s] = Desk.Biquad.lowPass(4500.0, 0.8, sr);
                this.hp[s] = Desk.Biquad.highPass(150.0, 0.7, sr);
            }
        }

        /** The chirp: STAGES allpasses (a + z^-K) / (1 + a z^-K), each K = STRETCH frames long. */
        private float chirp(int s, float x) {
            float[] xs = this.apX[s];
            float[] ys = this.apY[s];
            int at = this.apAt[s];
            for (int k = 0; k < STAGES; k++) {
                int i = k * STRETCH + at;
                float y = this.a * (x - ys[i]) + xs[i];
                xs[i] = x;
                ys[i] = Math.abs(y) < 1.0e-20f ? 0.0f : y;
                x = y;
            }
            this.apAt[s] = at + 1 == STRETCH ? 0 : at + 1;
            return x;
        }

        @Override
        void process(float l, float r) {
            float[] in = {l, r};
            for (int s = 0; s < 2; s++) {
                float x = in[s] * 0.6f + in[1 - s] * 0.4f + this.back[s] * this.feedback;
                float y = this.hp[s].run(this.lp[s].run(chirp(s, x)));
                this.loop[s].put(y);
                this.back[s] = this.loop[s].get(this.length[s]);
            }
            this.L = this.back[0] * 0.7f;
            this.R = this.back[1] * 0.7f;
        }

        @Override
        void clear() {
            for (int s = 0; s < 2; s++) {
                java.util.Arrays.fill(this.apX[s], 0.0f);
                java.util.Arrays.fill(this.apY[s], 0.0f);
                this.loop[s].clear();
                this.lp[s].clear();
                this.hp[s].clear();
                this.back[s] = 0.0f;
            }
        }
    }

    /** A delay time that follows the tempo by gliding, as a tape machine's motor would. */
    static float follow(float now, float target, int sr) {
        if (now <= 0.0f) {
            return target;
        }
        return now + (target - now) * (8.0f / sr);
    }

    /** A clean 80s rack delay: ping-pong, the repeats softly darker (12 kHz). */
    static final class Digital extends Delay {
        private final Line l;
        private final Line r;
        private final int sr;
        private float time;
        private float dampL;
        private float dampR;
        private final float k;

        Digital(int sr) {
            this.sr = sr;
            this.l = new Line(Math.round(1.3f * sr));
            this.r = new Line(Math.round(1.3f * sr));
            this.k = Master.lp(12000.0f, sr);
        }

        @Override
        void process(float inL, float inR, float frames) {
            this.time = follow(this.time, frames, this.sr);
            float outL = this.l.read(this.time);
            float outR = this.r.read(this.time);
            this.dampL += this.k * (outL - this.dampL);
            this.dampR += this.k * (outR - this.dampR);
            this.l.put((inL + inR) * 0.5f + this.dampR * 0.38f);
            this.r.put(this.dampL * 0.38f);
            this.L = outL;
            this.R = outR;
        }

        @Override
        void clear() {
            this.l.clear();
            this.r.clear();
            this.dampL = 0.0f;
            this.dampR = 0.0f;
        }
    }

    /**
     * A bucket-brigade delay (as the Memory Man): the chip has little bandwidth, so the signal is filtered before
     * (anti-alias) and after (reconstruction), about 2.6 kHz; its compander squeezes softly; the clock wobbles
     * slowly. The repeats come back on both sides, the second a little later (wide).
     */
    static final class Bucket extends Delay {
        private final Line line;
        private final int sr;
        private float time;
        private final Desk.Biquad in1;
        private final Desk.Biquad in2;
        private final Desk.Biquad out1;
        private final Desk.Biquad out2;
        private final Desk.Biquad side1;
        private final Desk.Biquad side2;
        private float lfo;
        private final float step;
        private final float depth;
        private final float spread;
        private float last;

        Bucket(int sr) {
            this.sr = sr;
            this.line = new Line(Math.round(1.4f * sr));
            this.in1 = Desk.Biquad.lowPass(2600.0, 0.6, sr);
            this.in2 = Desk.Biquad.lowPass(2600.0, 0.9, sr);
            this.out1 = Desk.Biquad.lowPass(2600.0, 0.6, sr);
            this.out2 = Desk.Biquad.lowPass(2600.0, 0.9, sr);
            this.side1 = Desk.Biquad.lowPass(2600.0, 0.6, sr);
            this.side2 = Desk.Biquad.lowPass(2600.0, 0.9, sr);
            this.step = (float) (2.0 * Math.PI * 0.55 / sr);
            this.depth = 0.0004f * sr;
            this.spread = 0.011f * sr;
        }

        @Override
        void process(float inL, float inR, float frames) {
            this.time = follow(this.time, frames, this.sr);
            this.lfo += this.step;
            if (this.lfo > 6.283185307179586) {
                this.lfo -= 6.283185307179586;
            }
            float wobble = this.depth * Voice.sin(this.lfo * 651.8986f);
            float x = this.in2.run(this.in1.run((inL + inR) * 0.5f + this.last * 0.46f));
            this.line.put(Desk.soft(x, 0.9f));
            float a = this.out2.run(this.out1.run(this.line.read(this.time + wobble)));
            float b = this.side2.run(this.side1.run(this.line.read(this.time + this.spread - wobble)));
            this.last = a;
            this.L = a;
            this.R = b * 0.85f;
        }

        @Override
        void clear() {
            this.line.clear();
            this.in1.clear();
            this.in2.clear();
            this.out1.clear();
            this.out2.clear();
            this.side1.clear();
            this.side2.clear();
            this.last = 0.0f;
        }
    }

    /**
     * A tape echo (as the Space Echo): one tape loop, two playback heads (half the time and the whole time), the
     * repeats fed back from both through the record head. Each pass the tape takes off lows and highs (150 Hz –
     * 3.2 kHz) and saturates; the motor's wow (0.6 Hz) and the capstan's flutter (7 Hz) move the pitch a little.
     * The saturator works inside a loop already band-limited to 3.2 kHz, so it cannot alias.
     */
    static final class TapeEcho extends Delay {
        private final Line line;
        private final int sr;
        private float time;
        private final Desk.Biquad hp;
        private final Desk.Biquad lp;
        private float wow;
        private float flutter;
        private final float wowStep;
        private final float flutterStep;
        private float fed;

        TapeEcho(int sr) {
            this.sr = sr;
            this.line = new Line(Math.round(1.4f * sr));
            this.hp = Desk.Biquad.highPass(150.0, 0.7, sr);
            this.lp = Desk.Biquad.lowPass(3200.0, 0.7, sr);
            this.wowStep = (float) (2.0 * Math.PI * 0.6 / sr);
            this.flutterStep = (float) (2.0 * Math.PI * 7.0 / sr);
        }

        @Override
        void process(float inL, float inR, float frames) {
            this.time = follow(this.time, frames, this.sr);
            this.wow += this.wowStep;
            this.flutter += this.flutterStep;
            if (this.wow > 6.283185307179586) {
                this.wow -= 6.283185307179586;
            }
            if (this.flutter > 6.283185307179586) {
                this.flutter -= 6.283185307179586;
            }
            float move = this.sr * (0.0005f * Voice.sin(this.wow * 651.8986f) + 0.00006f * Voice.sin(this.flutter * 651.8986f));
            float head1 = this.line.read(this.time * 0.5f + move * 0.5f);
            float head2 = this.line.read(this.time + move);
            this.fed = this.lp.run(this.hp.run(head1 * 0.22f + head2 * 0.36f));
            this.line.put(Desk.soft((inL + inR) * 0.5f + this.fed, 1.3f));
            this.L = head1 * 0.55f + head2 * 0.75f;
            this.R = head1 * 0.75f + head2 * 0.55f;
        }

        @Override
        void clear() {
            this.line.clear();
            this.hp.clear();
            this.lp.clear();
            this.fed = 0.0f;
        }
    }
}
