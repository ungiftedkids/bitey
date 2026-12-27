package hr.sedam.music;

/**
 * The app's one tonal balance, the long-term spectrum of finished commercial records, octave by octave. The mix is
 * voiced to sit on it ({@link Desk#voice}); a sound loaded into Bitey is evened towards it here, gently, so a
 * whole loop (itself a full mix) does not bury the chords and drums in one range. Not tuned to any device.
 */
final class Balance {
    /** Octave edges (Hz) and the target level of each octave, relative to 60–120 Hz (dB per octave). */
    static final double[] EDGES = {30.0, 60.0, 120.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0};
    static final double[] TARGET = {-4.0, 0.0, -2.0, -4.5, -7.5, -10.5, -13.5, -16.5, -21.0};
    /** How far a loaded sound is moved towards the balance: 60 % of the way, at most 8 dB down or 2 dB up. */
    static final double STRENGTH = 0.6;
    static final double CUT = 8.0;
    static final double LIFT = 2.0;
    private static final int N = 4096;

    private Balance() {
    }

    /** Level of each octave (dB per octave) of interleaved stereo 48 kHz PCM. */
    static double[] octaves(short[] pcm) {
        int frames = pcm.length / 2;
        double[] power = new double[N / 2];
        double[] re = new double[N];
        double[] im = new double[N];
        int hop = N / 2;
        for (int at = 0; at + N <= frames; at += hop) {
            for (int i = 0; i < N; i++) {
                double window = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / N);
                re[i] = (pcm[(at + i) * 2] + pcm[(at + i) * 2 + 1]) * 0.5 / 32768.0 * window;
                im[i] = 0.0;
            }
            fft(re, im);
            for (int k = 0; k < N / 2; k++) {
                power[k] += re[k] * re[k] + im[k] * im[k];
            }
        }
        double[] level = new double[TARGET.length];
        for (int band = 0; band < TARGET.length; band++) {
            double sum = 0.0;
            for (int k = 1; k < N / 2; k++) {
                double f = k * (double) Sample.RATE / N;
                if (f >= EDGES[band] && f < EDGES[band + 1]) {
                    sum += power[k];
                }
            }
            level[band] = 10.0 * Math.log10(sum / (Math.log(EDGES[band + 1] / EDGES[band]) / Math.log(2.0)) + 1.0e-30);
        }
        return level;
    }

    /**
     * How far each octave is off the balance, after lining the levels up over the octaves from 60 Hz to 4 kHz that
     * the sound really has (a loop with no bass is not "too loud everywhere else"); an empty octave reads NaN.
     */
    static double[] deviation(double[] level) {
        boolean[] empty = new boolean[level.length];
        double offset = 0.0;
        for (int pass = 0; pass < 2; pass++) {
            double sum = 0.0;
            int count = 0;
            for (int band = 1; band <= 6; band++) {
                if (!empty[band]) {
                    sum += level[band] - TARGET[band];
                    count++;
                }
            }
            offset = count > 0 ? sum / count : 0.0;
            for (int band = 0; band < level.length; band++) {
                empty[band] = level[band] - offset - TARGET[band] < -12.0;
            }
        }
        double[] dev = new double[level.length];
        for (int band = 0; band < level.length; band++) {
            dev[band] = empty[band] ? Double.NaN : level[band] - offset - TARGET[band];
        }
        return dev;
    }

    /** The gain (dB) for each octave that evens a sound towards the balance; nothing for sounds too short to judge. */
    /**
     * Only the shape counts (the loudness is matched after): the gains of the octaves the sound has are moved to
     * average 0, then held within CUT and LIFT.
     */
    private static void centre(double[] gains, double[] dev) {
        double sum = 0.0;
        int n = 0;
        for (int band = 0; band < gains.length; band++) {
            if (!Double.isNaN(dev[band])) {
                sum += gains[band];
                n++;
            }
        }
        for (int band = 0; band < gains.length; band++) {
            gains[band] = Double.isNaN(dev[band]) ? 0.0 : Math.max(-CUT, Math.min(LIFT, gains[band] - (n > 0 ? sum / n : 0.0)));
        }
    }

    static double[] gains(short[] pcm) {
        double[] gains = new double[TARGET.length];
        if (pcm.length / 2 < N * 2) {
            return gains;
        }
        double[] dev = deviation(octaves(pcm));
        for (int band = 0; band < gains.length; band++) {
            // an octave the sound hardly has stays as it is: lifting it would only raise noise
            gains[band] = Double.isNaN(dev[band]) ? 0.0 : -STRENGTH * dev[band];
        }
        centre(gains, dev);
        // the bells overlap and the loudness is matched after, so a cut lands only part of the way: measure what
        // the gains really did and correct them twice, so the sound really moves STRENGTH of the way
        for (int pass = 0; pass < 2; pass++) {
            double[] now = deviation(octaves(even(pcm, gains)));
            for (int band = 0; band < gains.length; band++) {
                if (Double.isNaN(dev[band]) || Double.isNaN(now[band])) {
                    continue;
                }
                double wanted = -STRENGTH * dev[band];
                double done = now[band] - dev[band];
                gains[band] = gains[band] + wanted - done;
            }
            centre(gains, dev);
        }
        return gains;
    }

    /** {@code pcm} through one octave-wide bell per octave at {@code gains}, at the same loudness, peaks kept under full scale. */
    static short[] even(short[] pcm, double[] gains) {
        boolean any = false;
        for (double g : gains) {
            any |= Math.abs(g) > 0.05;
        }
        if (!any) {
            return pcm;
        }
        Desk.Biquad[][] bells = new Desk.Biquad[2][gains.length];
        for (int c = 0; c < 2; c++) {
            for (int band = 0; band < gains.length; band++) {
                bells[c][band] = Desk.Biquad.peak(Math.sqrt(EDGES[band] * EDGES[band + 1]), 1.41, gains[band], Sample.RATE);
            }
        }
        float[] out = new float[pcm.length];
        double before = 0.0;
        double after = 0.0;
        for (int i = 0; i < pcm.length; i++) {
            float x = pcm[i] / 32768.0f;
            before += x * x;
            for (Desk.Biquad bell : bells[i & 1]) {
                x = bell.run(x);
            }
            out[i] = x;
            after += x * x;
        }
        float gain = after > 0.0 ? (float) Math.min(4.0, Math.sqrt(before / after)) : 1.0f;
        float[] limit = Warm.limit(out, gain, 0.98f);
        short[] even = new short[pcm.length];
        for (int i = 0; i < pcm.length; i++) {
            even[i] = Sample.quant(out[i] * gain * limit[i / 2]);
        }
        return even;
    }

    /** In-place radix-2 FFT. */
    static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) {
                j ^= bit;
            }
            j |= bit;
            if (i < j) {
                double t = re[i];
                re[i] = re[j];
                re[j] = t;
                t = im[i];
                im[i] = im[j];
                im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double angle = -2.0 * Math.PI / len;
            for (int i = 0; i < n; i += len) {
                for (int k = 0; k < len / 2; k++) {
                    double c = Math.cos(angle * k);
                    double s = Math.sin(angle * k);
                    int b = i + k + len / 2;
                    double xr = re[b] * c - im[b] * s;
                    double xi = re[b] * s + im[b] * c;
                    re[b] = re[i + k] - xr;
                    im[b] = im[i + k] - xi;
                    re[i + k] += xr;
                    im[i + k] += xi;
                }
            }
        }
    }
}
