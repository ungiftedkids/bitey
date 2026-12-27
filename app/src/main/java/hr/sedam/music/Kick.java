package hr.sedam.music;

/**
 * Gets the kick ready for any speaker, on the worker, before the drum machine samples it. A kick that is almost
 * only sub (a pure 50 Hz boom, as the stock kick is) is felt on big speakers and simply gone on a phone or a small
 * box, and its long boom covers the bass. So, only as far as the sound needs it:
 * <ul>
 *   <li>knock: harmonics of its own low end (160 Hz to 3 kHz; its own 2nd harmonic is left as it was) through its
 *       body, after its own click, so the hit and its pitch are heard where 50 Hz is not;</li>
 *   <li>click: the beater on the head, a short bright tick (2.5 to 7 kHz, under a millisecond), when the kick has
 *       none, so it is heard on small speakers and cuts through the bass, as a miked kick has from the beater;</li>
 *   <li>tail: a boom that is not 22 dB down by 150 ms is closed faster from 100 ms on, round, so it ends before
 *       the next note and leaves the bass clean;</li>
 *   <li>the peak stays where it was.</li>
 * </ul>
 * A kick that already knocks and stops is left as it is.
 */
final class Kick {
    static final int RATE = 48000;

    private Kick() {
    }

    /** A kick sound, stereo 16-bit 48 kHz: the shaped copy, or the same array when it needs nothing. */
    static short[] shape(short[] pcm) {
        int frames = pcm.length / 2;
        if (frames < RATE / 50) {
            return pcm;
        }
        float[] mono = new float[frames];
        float peak = 0.0f;
        for (int i = 0; i < frames; i++) {
            mono[i] = (pcm[2 * i] + pcm[2 * i + 1]) / 65536.0f;
            peak = Math.max(peak, Math.max(Math.abs(pcm[2 * i]), Math.abs(pcm[2 * i + 1])) / 32768.0f);
        }
        if (peak < 1.0e-3f) {
            return pcm;
        }
        int start = 0;
        while (start < frames - 1 && Math.abs(mono[start]) < peak * 0.03f) {
            start++;
        }
        float knock = knockNeeded(mono, start);
        float tail = tailNeeded(mono, start, peak);
        float[] click = click(mono, start);
        if (knock <= 0.0f && tail <= 0.0f && click == null) {
            return pcm;
        }

        // the low end the harmonics are made from, and the band they are kept in
        Desk.Biquad lowA = Desk.Biquad.lowPass(160.0, 0.7, RATE);
        Desk.Biquad lowB = Desk.Biquad.lowPass(160.0, 0.7, RATE);
        Desk.Biquad bandA = Desk.Biquad.highPass(160.0, 0.7, RATE);
        Desk.Biquad bandB = Desk.Biquad.highPass(160.0, 0.7, RATE);
        Desk.Biquad topA = Desk.Biquad.lowPass(3000.0, 0.7, RATE);
        Desk.Biquad seeA = Desk.Biquad.highPass(250.0, 0.5412, RATE);
        Desk.Biquad seeB = Desk.Biquad.highPass(250.0, 1.3066, RATE);
        Desk.Biquad seeC = Desk.Biquad.highPass(250.0, 0.5412, RATE);
        Desk.Biquad seeD = Desk.Biquad.highPass(250.0, 1.3066, RATE);
        float drive = 3.0f / peak;
        float bias = 0.25f;
        float rest = Desk.soft(bias, 1.0f);
        float slope = 1.0f / (float) Math.pow(1.0 + bias * bias, 1.5);
        float attack = 0.005f * RATE;
        float hold = 0.1f * RATE;
        float close = 0.15f * RATE;

        // the harmonics of the body
        float[] knocks = new float[frames];
        double made = 0.0;
        double had2 = 0.0;
        double all = 0.0;
        int from = start + RATE * 15 / 1000;
        int window = Math.min(frames, start + RATE * 150 / 1000);
        for (int i = 0; i < frames && knock > 0.0f; i++) {
            float low = lowB.run(lowA.run(mono[i]));
            // a smooth, slightly uneven curve: 2nd and 3rd harmonics, nothing harsh
            float x = low * drive;
            float bent = (Desk.soft(x + bias, 1.0f) - rest) / drive - low * slope;
            bent = topA.run(bandB.run(bandA.run(bent)));
            int t = i - start;
            // in after the kick's own click (5 ms), full through the body
            knocks[i] = bent * (t < 0 ? 0.0f : 1.0f - (float) Math.exp(-t / attack));
            float heard = seeB.run(seeA.run(knocks[i]));
            float had = seeD.run(seeC.run(mono[i]));
            if (i >= from && i < window) {
                made += heard * heard;
                had2 += had * had;
                all += mono[i] * mono[i];
            }
        }
        // as loud as it takes for the body to have about -12 dB over 250 Hz (what it was missing)
        double want = Math.max(0.0, 0.063 * all - had2);
        float gain = made > 0.0 ? knock * (float) Math.sqrt(want / made) : 0.0f;

        float[] out = new float[pcm.length];
        float newPeak = 0.0f;
        for (int i = 0; i < frames; i++) {
            float h = knocks[i] * gain + (click == null ? 0.0f : click[i]);
            float g = 1.0f;
            int t = i - start;
            if (tail > 0.0f && t > hold) {
                g = (float) Math.exp(-tail * (t - hold) / close);
            }
            float l = (pcm[2 * i] / 32768.0f + h) * g;
            float r = (pcm[2 * i + 1] / 32768.0f + h) * g;
            out[2 * i] = l;
            out[2 * i + 1] = r;
            newPeak = Math.max(newPeak, Math.max(Math.abs(l), Math.abs(r)));
        }
        float trim = newPeak > peak ? peak / newPeak : 1.0f;
        short[] shaped = new short[pcm.length];
        for (int i = 0; i < out.length; i++) {
            shaped[i] = Sample.quant(out[i] * trim);
        }
        return shaped;
    }

    /**
     * The beater's click, when the kick has too little of its own: its first 20 ms should have about -16 dB of
     * 2.5 to 7 kHz (a miked kick's beater); a short burst, gone in about 3 ms, is added to reach it. Null when the
     * kick already clicks.
     */
    static float[] click(float[] mono, int start) {
        int span = RATE / 50;
        int end = Math.min(mono.length, start + span);
        Desk.Biquad hpA = Desk.Biquad.highPass(2500.0, 0.5412, RATE);
        Desk.Biquad hpB = Desk.Biquad.highPass(2500.0, 1.3066, RATE);
        Desk.Biquad lp = Desk.Biquad.lowPass(7000.0, 0.7, RATE);
        double all = 0.0;
        double had = 0.0;
        for (int i = start; i < end; i++) {
            float b = lp.run(hpB.run(hpA.run(mono[i])));
            all += mono[i] * mono[i];
            had += b * b;
        }
        // a kick with a beater of its own (over -22 dB) is left as it is
        double want = 0.025 * all - had;
        if (all <= 0.0 || had >= 0.006 * all) {
            return null;
        }
        // a burst of noise (always the same: the kick is the same every time), a fast decay, in the band
        float[] click = new float[mono.length];
        Desk.Biquad a = Desk.Biquad.highPass(2500.0, 0.5412, RATE);
        Desk.Biquad b = Desk.Biquad.highPass(2500.0, 1.3066, RATE);
        Desk.Biquad c = Desk.Biquad.lowPass(7000.0, 0.7, RATE);
        int seed = 0x2545F491;
        double made = 0.0;
        for (int i = start; i < Math.min(mono.length, start + RATE / 100); i++) {
            seed = seed * 1103515245 + 12345;
            float noise = ((seed >> 9) & 0xFFFF) / 32768.0f - 1.0f;
            float t = (i - start) / (float) RATE;
            float x = c.run(b.run(a.run(noise * (float) Math.exp(-t / 0.0007f))));
            click[i] = x;
            if (i < end) {
                made += x * x;
            }
        }
        if (made <= 0.0) {
            return null;
        }
        float gain = (float) Math.sqrt(want / made);
        for (int i = 0; i < click.length; i++) {
            click[i] *= gain;
        }
        return click;
    }

    /**
     * How much knock to add: none when the body (15 to 150 ms, after the click) already has its share of 250 Hz to
     * 5 kHz, what a small speaker plays (about -12 dB of the whole), up to full when it has almost none.
     */
    static float knockNeeded(float[] mono, int start) {
        int end = Math.min(mono.length, start + RATE * 150 / 1000);
        Desk.Biquad hp = Desk.Biquad.highPass(250.0, 0.5412, RATE);
        Desk.Biquad hp2 = Desk.Biquad.highPass(250.0, 1.3066, RATE);
        Desk.Biquad lp = Desk.Biquad.lowPass(5000.0, 0.7, RATE);
        double all = 0.0;
        double mid = 0.0;
        for (int i = start; i < end; i++) {
            float m = lp.run(hp2.run(hp.run(mono[i])));
            if (i < start + RATE * 15 / 1000) {
                continue;
            }
            all += mono[i] * mono[i];
            mid += m * m;
        }
        if (all <= 0.0) {
            return 0.0f;
        }
        double db = 10.0 * Math.log10(mid / all + 1e-12);
        return (float) Math.max(0.0, Math.min(1.0, (-12.0 - db) / 8.0));
    }

    /** How much to close the tail: none when the boom is 22 dB down by 150 ms, more the longer it rings. */
    static float tailNeeded(float[] mono, int start, float peak) {
        int window = RATE / 100;
        int at = start + (int) (0.15f * RATE);
        if (at + window > mono.length) {
            return 0.0f;
        }
        float level = 0.0f;
        for (int i = at; i < at + window; i++) {
            level = Math.max(level, Math.abs(mono[i]));
        }
        double db = 20.0 * Math.log10(level / peak + 1e-9);
        return (float) Math.max(0.0, Math.min(1.0, (db + 22.0) / 8.0));
    }
}
