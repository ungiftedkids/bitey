package hr.sedam.music;

/**
 * Gets the snare (pad 2) ready on the worker, before the drum machine samples it. A snare whose shell tone rings
 * on (the stock snare holds its 191 Hz body for half a second, only 7 dB down at 120 ms) is heard as a second kick
 * or a tom: the crack and the wires are over long before the boom. So, only as far as the sound needs it, its body
 * (under ~600 Hz) is left whole for the hit (35 ms) and then closed, round, so it is 24 dB down by 120 ms; the
 * crack and the wires are not touched. The body is split off (zero phase) as x − low, so with nothing to close the
 * sound comes back bit for bit; a snare that already stops is returned as it is.
 */
final class Snare {
    static final int RATE = 48000;
    /** Where the body is held whole, and how soon it closes after that. */
    static final float HOLD = 0.035f;
    static final float CLOSE = 0.045f;

    private Snare() {
    }

    /** A snare sound, stereo 16-bit 48 kHz: the shaped copy, or the same array when it needs nothing. */
    static short[] shape(short[] pcm) {
        int frames = pcm.length / 2;
        if (frames < RATE / 10) {
            return pcm;
        }
        float[][] side = new float[2][frames];
        float[] mono = new float[frames];
        float peak = 0.0f;
        for (int i = 0; i < frames; i++) {
            side[0][i] = pcm[2 * i] / 32768.0f;
            side[1][i] = pcm[2 * i + 1] / 32768.0f;
            mono[i] = (side[0][i] + side[1][i]) * 0.5f;
            peak = Math.max(peak, Math.max(Math.abs(side[0][i]), Math.abs(side[1][i])));
        }
        if (peak < 1.0e-3f) {
            return pcm;
        }
        int start = 0;
        while (start < frames - 1 && Math.abs(mono[start]) < peak * 0.03f) {
            start++;
        }
        float need = ringNeeded(body(mono), start);
        if (need <= 0.0f) {
            return pcm;
        }
        short[] out = new short[pcm.length];
        int hold = start + Math.round(HOLD * RATE);
        for (int c = 0; c < 2; c++) {
            float[] low = body(side[c]);
            for (int i = 0; i < frames; i++) {
                float g = i <= hold ? 1.0f : (float) Math.exp(-need * (i - hold) / (CLOSE * RATE));
                out[2 * i + c] = Sample.quant(side[c][i] - low[i] * (1.0f - g));
            }
        }
        return out;
    }

    /**
     * The shell tone: under ~600 Hz, 24 dB per octave, with no phase shift (run forwards, then backwards; it is done
     * on the worker with the whole sound at hand), so x − low leaves exactly the crack and the wires.
     */
    static float[] body(float[] x) {
        Desk.Biquad a = Desk.Biquad.lowPass(600.0, 0.7071, RATE);
        Desk.Biquad b = Desk.Biquad.lowPass(600.0, 0.7071, RATE);
        float[] y = new float[x.length];
        for (int i = 0; i < x.length; i++) {
            y[i] = a.run(x[i]);
        }
        for (int i = x.length - 1; i >= 0; i--) {
            y[i] = b.run(y[i]);
        }
        return y;
    }

    /** RMS (dB) of 10 ms of a signal at a time after the onset. */
    static float level(float[] x, int start, float seconds) {
        int from = start + Math.round(seconds * RATE);
        int to = Math.min(x.length, from + RATE / 100);
        double sum = 0.0;
        for (int i = from; i < to; i++) {
            sum += x[i] * x[i];
        }
        return to > from ? (float) (10.0 * Math.log10(sum / (to - from) + 1e-20)) : -200.0f;
    }

    /** 0 when the body is 24 dB down by 120 ms, up to 1 when it has hardly moved; 0 for a snare with no body. */
    static float ringNeeded(float[] low, int start) {
        float loudest = -200.0f;
        for (float t = 0.0f; t < 0.03f; t += 0.005f) {
            loudest = Math.max(loudest, level(low, start, t));
        }
        float at = level(low, start, 0.12f) - loudest;
        return Math.max(0.0f, Math.min(1.0f, (at + 24.0f) / 14.0f));
    }
}
