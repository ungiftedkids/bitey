package hr.sedam.music;

/** Interpolation, resampling, the octave-down filter and output dither. */
final class Dsp {
    /** Half-band low-pass (193 taps, Kaiser β 8.6) used to make the octave-down copies. */
    static final float[] DECIMATE;
    /** Kaiser window (β 8.6) sampled 512 times per tap over 48 taps, for {@link #resample}. */
    private static final float[] KERNEL = new float[24578];
    static final int PHASES = 512;
    static final int SINC = 16;
    /** 16-tap windowed sinc (Kaiser β 7.2, cutoff 0.46) for 1025 fractional positions, normalised to unity gain. */
    static final float[] SINC_TABLE;
    static final int SPHASES = 1024;
    static final int TAPS = 48;

    private Dsp() {
    }

    /** Cubic Hermite interpolation between b and c at position t (0..1); a and d are the neighbours. */
    static float hermite(float a, float b, float c, float d, float t) {
        return ((((((((d - a) * 0.5f) + ((b - c) * 1.5f)) * t) + (((a - (2.5f * b)) + (2.0f * c)) - (d * 0.5f))) * t) + ((c - a) * 0.5f)) * t) + b;
    }

    /** Hermite read of one channel of interleaved stereo at frame + frac, clamped at the ends. */
    static float read(short[] pcm, int frame, int channel, float frac) {
        int last = (pcm.length / 2) - 1;
        return hermite(pcm[(Math.max(0, frame - 1) * 2) + channel], pcm[(Math.min(last, frame) * 2) + channel], pcm[(Math.min(last, frame + 1) * 2) + channel], pcm[(Math.min(last, frame + 2) * 2) + channel], frac);
    }

    static {
        double norm = bessel(8.6d);
        for (int i = 0; i < KERNEL.length; i++) {
            double x = i / 512.0d;
            double w;
            if (x >= 48.0d) {
                w = 0.0d;
            } else {
                double r = x / 48.0d;
                w = bessel(Math.sqrt(1.0d - (r * r)) * 8.6d) / norm;
            }
            KERNEL[i] = (float) w;
        }
        double norm2 = bessel(8.6d);
        DECIMATE = new float[193];
        for (int n = -96; n <= 96; n++) {
            double x = 1.429424657383356d * n;
            double r = n / 97.0d;
            DECIMATE[n + 96] = (float) ((bessel(Math.sqrt(1.0d - (r * r)) * 8.6d) / norm2) * 0.455d * (n == 0 ? 1.0d : Math.sin(x) / x));
        }
        SINC_TABLE = new float[16400];
        double norm3 = bessel(7.2d);
        for (int phase = 0; phase <= 1024; phase++) {
            double frac = phase / 1024.0d;
            double[] taps = new double[16];
            double sum = 0.0d;
            for (int k = 0; k < 16; k++) {
                double t = (k - 7) - frac;
                double r = t / 8.0d;
                double x = 2.8902652413026098d * t;
                taps[k] = (Math.abs(x) < 1.0E-9d ? 1.0d : Math.sin(x) / x) * (Math.abs(r) >= 1.0d ? 0.0d : bessel(Math.sqrt(1.0d - (r * r)) * 7.2d) / norm3);
                sum += taps[k];
            }
            for (int k = 0; k < 16; k++) {
                SINC_TABLE[(phase * 16) + k] = (float) (taps[k] / sum);
            }
        }
    }

    /** Modified Bessel function of the first kind, order 0 (for Kaiser windows). */
    private static double bessel(double x) {
        double q = (x * x) / 4.0d;
        double term = 1.0d;
        double sum = 1.0d;
        for (int k = 1; k < 64; k++) {
            double kk = k;
            term *= q / (kk * kk);
            sum += term;
            if (term < 1.0E-12d * sum) {
                break;
            }
        }
        return sum;
    }

    /** Band-limited resampling of interleaved audio (windowed sinc, ±48 taps); result has at most max frames. */
    static float[] resample(float[] data, int frames, int channels, int from, int to, int max) {
        int length = (int) Math.min((long) max, (((long) frames) * ((long) to)) / ((long) from));
        float[] out = new float[length * channels];
        if (from == to) {
            System.arraycopy(data, 0, out, 0, length * channels);
            return out;
        }
        double ratio = Math.min(1.0d, (double) to / (double) from);
        double cutoff = 0.455d * ratio;
        double reach = 48.0d / ratio;
        double step = (double) from / (double) to;
        double scale = ratio * 512.0d;
        double gain = 2.0d * cutoff;
        int last = frames - 1;
        for (int i = 0; i < length; i++) {
            double pos = (double) i * step;
            int first = Math.max(0, (int) Math.ceil(pos - reach));
            int end = Math.min(last, (int) Math.floor(pos + reach));
            for (int c = 0; c < channels; c++) {
                double sum = 0.0d;
                for (int k = first; k <= end; k++) {
                    double dist = (double) k - pos;
                    double at = Math.abs(dist) * scale;
                    int index = (int) at;
                    if (index < 24576) {
                        double window = (double) KERNEL[index] + (double) (KERNEL[index + 1] - KERNEL[index]) * (at - (double) index);
                        double x = (Math.PI * 2) * cutoff * dist;
                        double sinc = Math.abs(x) < 1.0E-9d ? 1.0d : Math.sin(x) / x;
                        sum += (double) data[(k * channels) + c] * window * sinc;
                    }
                }
                out[(i * channels) + c] = (float) (sum * gain);
            }
        }
        return out;
    }

    /** Filters and drops every second frame: the same sound an octave lower when played at the same speed ratio. */
    static short[] octaveDown(short[] pcm) {
        int frames = pcm.length / 2;
        int length = (frames + 1) / 2;
        int half = DECIMATE.length / 2;
        short[] out = new short[length * 2];
        for (int i = 0; i < length; i++) {
            int at = i * 2;
            for (int c = 0; c < 2; c++) {
                float sum = 0.0f;
                for (int k = -half; k <= half; k++) {
                    int frame = at + k;
                    if (frame >= 0 && frame < frames) {
                        sum += DECIMATE[k + half] * pcm[(frame * 2) + c];
                    }
                }
                out[at + c] = (short) Math.max(-32768, Math.min(32767, Math.round(sum)));
            }
        }
        return out;
    }

    /**
     * Anti-denormal dust: white noise around -400 dB, far under anything a speaker or an ear can tell, added to the
     * inputs of the filters, rooms and delays. Without it their states die away into denormal floats when a part
     * goes quiet (the chords stop while the drums play on, or everything after Stop), which a processor computes many
     * times slower: the engine fell behind the speaker and the output turned into a loud roar that kept going.
     */
    static final class Dust {
        private int seed;

        Dust(int seed) {
            this.seed = seed;
        }

        float next() {
            this.seed = this.seed * 1664525 + 1013904223;
            return (this.seed >> 9) * 1.0e-27f;
        }
    }

    /** Triangular dither from a xorshift generator. */
    static final class Dither {
        int seed = 625341585;

        Dither() {
        }

        float next() {
            this.seed ^= this.seed << 13;
            this.seed ^= this.seed >>> 17;
            this.seed ^= this.seed << 5;
            return ((this.seed & 65535) / 65536.0f) - ((this.seed >>> 16) / 65536.0f);
        }
    }

    /** Float stereo to 16-bit with dither (silence stays silent). */
    static void quantize(float[] in, short[] out, int frames, Dither dither) {
        for (int i = 0; i < frames * 2; i++) {
            float x = Math.max(-0.998f, Math.min(0.998f, in[i])) * 32767.0f;
            if (x != 0.0f && dither != null) {
                x += dither.next();
            }
            out[i] = (short) Math.round(x);
        }
    }

    /** 16-tap sinc read of one channel at frame + frac. */
    static float sinc(short[] pcm, int frame, int channel, float frac) {
        float sum = 0.0f;
        if (frac == 0.0f) {
            return pcm[(frame * 2) + channel];
        }
        int table = ((int) ((frac * 1024.0f) + 0.5f)) * 16;
        int first = frame - 7;
        int last = (pcm.length / 2) - 1;
        if (first >= 0 && (first + 16) - 1 <= last) {
            int at = (first * 2) + channel;
            for (int k = 0; k < 16; k++) {
                sum += SINC_TABLE[table + k] * pcm[at];
                at += 2;
            }
        } else {
            for (int k = 0; k < 16; k++) {
                sum += SINC_TABLE[table + k] * pcm[(Math.max(0, Math.min(last, first + k)) * 2) + channel];
            }
        }
        return sum;
    }

    /** 16-tap sinc read of both channels at frame + frac into out[0], out[1]. */
    static void sinc2(short[] pcm, int frame, float frac, float[] out) {
        float right;
        float left = 0.0f;
        if (frac == 0.0f) {
            int at = frame * 2;
            out[0] = pcm[at];
            out[1] = pcm[at + 1];
            return;
        }
        int table = ((int) ((frac * 1024.0f) + 0.5f)) * 16;
        int first = frame - 7;
        int last = (pcm.length / 2) - 1;
        if (first >= 0 && (first + 16) - 1 <= last) {
            int at = first * 2;
            right = 0.0f;
            for (int k = 0; k < 16; k++) {
                float w = SINC_TABLE[table + k];
                left += pcm[at] * w;
                right += w * pcm[at + 1];
                at += 2;
            }
        } else {
            float sum = 0.0f;
            for (int k = 0; k < 16; k++) {
                int at = Math.max(0, Math.min(last, first + k)) * 2;
                float w = SINC_TABLE[table + k];
                left += pcm[at] * w;
                sum += w * pcm[at + 1];
            }
            right = sum;
        }
        out[0] = left;
        out[1] = right;
    }
}
