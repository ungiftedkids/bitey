package hr.sedam.music;

/**
 * The app's own sound: every source goes through an old 12-bit sampler, always, with no button. Drums and Bitey
 * are converted once, on the worker, the way a sound was sampled into the machine: the level is set hot, an input
 * filter, sampled at the machine's rate (whatever the filter lets through above half that rate folds down, the
 * grit), rounded to 12 bits with no dither, then played back as held steps (zero-order hold, with its soft top and
 * the faint images above it) through the output filter. Done with band-limited math, so nothing aliases that the
 * machine itself would not. Drums use a boom-bap drum machine (26.04 kHz, gentle input filter: a little crunch on
 * hats), Bitey a warm rack sampler (32 kHz, steep input filter: clean and round). Chords play live, so they get
 * {@link Live}: the sampler's steep filter and its 12-bit step, light enough for the audio thread.
 */
final class Machine {
    static final int RATE = Sample.RATE;

    /** One machine: its rate, bits, input filter (cut-off, 2 or 4 poles) and output filter. */
    static final class Model {
        final double rate;
        final int bits;
        final double input;
        final int poles;
        final double output;

        Model(double rate, int bits, double input, int poles, double output) {
            this.rate = rate;
            this.bits = bits;
            this.input = input;
            this.poles = poles;
            this.output = output;
        }
    }

    /** Boom-bap drum machine: 26.04 kHz, 12 bits, a gentle input filter (some of the top folds down). */
    static final Model DRUMS = new Model(26040.0, 12, 13000.0, 4, 15000.0);
    /** Warm rack sampler: 32 kHz, 12 bits, a steep input filter below half the rate. */
    static final Model SAMPLER = new Model(32000.0, 12, 13500.0, 4, 15000.0);

    /** Half-width of the band-limited kernels, in seconds (24 frames at 48 kHz). */
    private static final double SPAN = 0.0005;
    /** Kernel tables: steps per 48 kHz frame. */
    private static final int FINE = 64;

    private Machine() {
    }

    /** A drum sound sampled into the drum machine; the same length, a new {@link Sample}. */
    static Sample drum(Sample source) {
        if (source == null) {
            return null;
        }
        return Sample.of(source.name, convert(source.clean, DRUMS), source.cut);
    }

    /**
     * Stereo 16-bit PCM through a machine: same length. The level going in is set so the loudest peak sits just
     * under full scale (as a careful engineer would), and set back after, so the result is as loud as the source.
     */
    static short[] convert(short[] pcm, Model model) {
        int frames = pcm.length / 2;
        if (frames < 2) {
            return pcm.clone();
        }
        // input filter, at 48 kHz
        float[][] x = new float[2][frames];
        for (int c = 0; c < 2; c++) {
            Desk.Biquad[] filter = lowPass(model.input, model.poles);
            for (int i = 0; i < frames; i++) {
                float v = pcm[i * 2 + c] / 32768.0f;
                for (Desk.Biquad f : filter) {
                    v = f.run(v);
                }
                x[c][i] = v;
            }
        }
        double full = 1 << (model.bits - 1);
        double period = RATE / model.rate;
        int steps = (int) Math.floor((frames - 1) / period) + 1;
        // sampled at the machine's rate; the level is set by the loudest sample the converter really sees, so it
        // is never driven past full scale
        Kernel in = Kernel.sinc(0.46 * RATE);
        float[][] q = new float[2][steps];
        in.read(x, period, q);
        float top = 0.0f;
        for (float[] channel : q) {
            for (float v : channel) {
                top = Math.max(top, Math.abs(v));
            }
        }
        if (top < 2.5e-4f) {
            return pcm.clone();
        }
        double hot = 0.97 / top;
        // rounded to the machine's bits, no dither
        for (float[] channel : q) {
            for (int k = 0; k < steps; k++) {
                channel[k] = (float) (Math.max(-full, Math.min(full - 1.0, Math.rint(channel[k] * hot * full))) / full / hot);
            }
        }
        // played back as held steps, band-limited to 48 kHz, through the output filter
        float[][] y = new float[2][frames];
        Kernel.held(0.42 * RATE, period).play(q, period, y);
        float[] out = new float[pcm.length];
        for (int c = 0; c < 2; c++) {
            Desk.Biquad smooth = Desk.Biquad.lowPass(model.output, 0.7071, RATE);
            for (int i = 0; i < frames; i++) {
                out[i * 2 + c] = smooth.run(y[c][i]);
            }
        }
        // as loud to the ear as the source (the level below ~8 kHz is matched: what the machine takes off above it
        // is meant to go), and the few peaks a bright sound gains (its top shifted and folded) limited smoothly
        float[] source = new float[pcm.length];
        for (int i = 0; i < pcm.length; i++) {
            source[i] = pcm[i] / 32768.0f;
        }
        double before = audible(source);
        double after = audible(out);
        float gain = after > 0.0 ? (float) Math.max(0.9, Math.min(1.4, Math.sqrt(before / after))) : 1.0f;
        float[] limit = Warm.limit(out, gain, 0.95f);
        short[] result = new short[pcm.length];
        for (int i = 0; i < pcm.length; i++) {
            result[i] = Sample.quant(out[i] * gain * limit[i / 2]);
        }
        return result;
    }

    /** Energy of interleaved stereo below ~8 kHz (a 2-pole low-pass), where the ear judges loudness. */
    static double audible(float[] stereo) {
        Desk.Biquad band = Desk.Biquad.lowPass(8000.0, 0.7071, RATE);
        double sum = 0.0;
        for (int i = 0; i + 1 < stereo.length; i += 2) {
            float v = band.run((stereo[i] + stereo[i + 1]) * 0.5f);
            sum += v * v;
        }
        return sum;
    }

    /** Butterworth low-pass of 2 or 4 poles at 48 kHz. */
    static Desk.Biquad[] lowPass(double hz, int poles) {
        if (poles >= 4) {
            return new Desk.Biquad[]{Desk.Biquad.lowPass(hz, 0.5412, RATE), Desk.Biquad.lowPass(hz, 1.3066, RATE)};
        }
        return new Desk.Biquad[]{Desk.Biquad.lowPass(hz, 0.7071, RATE)};
    }

    /**
     * A band-limited kernel as a table: either a windowed sinc (to read a 48 kHz signal at any time) or a held
     * step of one machine period seen through that sinc (to play machine steps back at 48 kHz).
     */
    static final class Kernel {
        /** Kernel values from -reach to +reach frames (48 kHz), FINE per frame. */
        final double[] table;
        final double reach;

        private Kernel(double[] table, double reach) {
            this.table = table;
            this.reach = reach;
        }

        /** Windowed sinc (Blackman) with its cut-off at {@code hz}, per 48 kHz frame; sums to 1 over frames. */
        static double sincAt(double t, double hz) {
            double half = SPAN * RATE;
            if (Math.abs(t) >= half) {
                return 0.0;
            }
            double w = 0.42 + 0.5 * Math.cos(Math.PI * t / half) + 0.08 * Math.cos(2.0 * Math.PI * t / half);
            double f = 2.0 * hz / RATE;
            double s = t == 0.0 ? f : Math.sin(Math.PI * f * t) / (Math.PI * t);
            return s * w;
        }

        static Kernel sinc(double hz) {
            double half = SPAN * RATE;
            int n = (int) Math.ceil(2.0 * half * FINE) + 1;
            double[] table = new double[n];
            for (int j = 0; j < n; j++) {
                table[j] = sincAt(j / (double) FINE - half, hz);
            }
            normalise(table);
            return new Kernel(table, half);
        }

        /**
         * One held step (centred, {@code period} frames wide) through the sinc: the area of the sinc over the
         * step, so a run of equal steps sums to that value.
         */
        static Kernel held(double hz, double period) {
            double half = SPAN * RATE;
            double reach = half + period * 0.5;
            int n = (int) Math.ceil(2.0 * reach * FINE) + 1;
            double[] area = new double[n + 1];
            double sum = 0.0;
            for (int j = 0; j < n; j++) {
                double t = j / (double) FINE - reach;
                area[j] = sum;
                sum += sincAt(t, hz) / FINE;
            }
            area[n] = sum;
            double[] table = new double[n];
            int width = (int) Math.round(period * FINE);
            for (int j = 0; j < n; j++) {
                int a = j - width / 2;
                int b = a + width;
                table[j] = (area(area, b) - area(area, a)) / sum;
            }
            return new Kernel(table, reach);
        }

        private static double area(double[] area, int j) {
            return area[Math.max(0, Math.min(area.length - 1, j))];
        }

        private static void normalise(double[] table) {
            double sum = 0.0;
            for (double v : table) {
                sum += v;
            }
            sum /= FINE;
            for (int j = 0; j < table.length; j++) {
                table[j] /= sum;
            }
        }

        /** Kernel value at {@code t} frames from its centre, linearly between table steps. */
        double value(double t) {
            double p = (t + this.reach) * FINE;
            if (p <= 0.0 || p >= this.table.length - 1) {
                return 0.0;
            }
            int j = (int) p;
            double f = p - j;
            return this.table[j] + (this.table[j + 1] - this.table[j]) * f;
        }

        /** Both channels of the 48 kHz signal {@code x} read every {@code period} frames into {@code q}. */
        void read(float[][] x, double period, float[][] q) {
            int frames = x[0].length;
            for (int k = 0; k < q[0].length; k++) {
                double t = k * period;
                int from = Math.max(0, (int) Math.ceil(t - this.reach));
                int to = Math.min(frames - 1, (int) Math.floor(t + this.reach));
                double left = 0.0;
                double right = 0.0;
                for (int i = from; i <= to; i++) {
                    double w = value(i - t);
                    left += x[0][i] * w;
                    right += x[1][i] * w;
                }
                q[0][k] = (float) left;
                q[1][k] = (float) right;
            }
        }

        /** Both channels of machine steps {@code q} (one every {@code period} frames) held, heard at 48 kHz. */
        void play(float[][] q, double period, float[][] y) {
            int steps = q[0].length;
            for (int i = 0; i < y[0].length; i++) {
                int from = Math.max(0, (int) Math.ceil((i - this.reach) / period));
                int to = Math.min(steps - 1, (int) Math.floor((i + this.reach) / period));
                double left = 0.0;
                double right = 0.0;
                for (int k = from; k <= to; k++) {
                    double w = value(i - k * period);
                    left += q[0][k] * w;
                    right += q[1][k] * w;
                }
                y[0][i] = (float) left;
                y[1][i] = (float) right;
            }
        }
    }

    /**
     * The sampler for live chords, on the audio thread: its steep input filter and a 12-bit step that rides the
     * level the way a sound sampled hot would (the step follows the recent peak, so a fading chord gets grainy
     * only as it gets quiet), for one stereo bus.
     */
    static final class Live {
        private final Desk.Biquad[] left;
        private final Desk.Biquad[] right;
        private final float release;
        private float level;
        float L;
        float R;

        Live(int sr) {
            this.left = new Desk.Biquad[]{Desk.Biquad.lowPass(14000.0, 0.5412, sr), Desk.Biquad.lowPass(14000.0, 1.3066, sr)};
            this.right = new Desk.Biquad[]{Desk.Biquad.lowPass(14000.0, 0.5412, sr), Desk.Biquad.lowPass(14000.0, 1.3066, sr)};
            this.release = (float) Math.exp(-1.0 / (1.5 * sr));
        }

        void process(float l, float r) {
            l = this.left[1].run(this.left[0].run(l));
            r = this.right[1].run(this.right[0].run(r));
            float peak = Math.max(Math.abs(l), Math.abs(r));
            this.level = Math.max(peak, this.level * this.release);
            float step = Math.max(this.level, 0.02f) / 2048.0f;
            this.L = Math.round(l / step) * step;
            this.R = Math.round(r / step) * step;
        }
    }
}
