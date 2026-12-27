package hr.sedam.music;

/**
 * Drums' Warm converter: one amount (0–100) makes the whole kit mellow and warm, each pad by how it sounds.
 * It measures how bright a sound is and how much low end it has, then rounds only the click at the very start
 * of a hit (the punch stays), softens the top a little (more on hats and shakers, the air stays), adds a little
 * low warmth to thin sounds, takes a touch of presence out, saturates it smoothly like tape (with some even harmonics) and matches the
 * loudness to the original, so Warm never makes a pad quieter. Runs on the worker; the result is an ordinary {@link Sample}.
 */
final class Warm {
    static final int RATE = Sample.RATE;

    /**
     * A kit warmed at one amount: for each pad the source sound, the sound sampled into the drum machine
     * ({@link Machine}, always heard) and its warm version (heard when Warm is on).
     */
    static final class Kit {
        final Sample[] from;
        final Sample[] machine;
        final Sample[] to;
        final int amount;

        Kit(Sample[] from, Sample[] machine, Sample[] to, int amount) {
            this.from = from;
            this.machine = machine;
            this.to = to;
            this.amount = amount;
        }
    }

    /**
     * Samples every pad into the drum machine and warms it; pads already done from the same source are kept from
     * {@code old} (the machine's sound always, the warm one when the amount is the same).
     */
    static Kit kit(Sample[] sources, Kit old, int amount) {
        Sample[] machine = new Sample[sources.length];
        Sample[] to = new Sample[sources.length];
        for (int pad = 0; pad < sources.length; pad++) {
            Sample source = sources[pad];
            if (source == null) {
                continue;
            }
            boolean same = old != null && pad < old.from.length && old.from[pad] == source;
            machine[pad] = same ? old.machine[pad] : Machine.drum(pad == 0 ? Sample.of(source.name, Kick.shape(source.clean), source.cut)
                    : pad == 1 ? Sample.of(source.name, Snare.shape(source.clean), source.cut) : source);
            to[pad] = same && old.amount == amount ? old.to[pad] : apply(machine[pad], amount);
        }
        return new Kit(sources.clone(), machine, to, amount);
    }

    /** How bright a sound is (0–1: share of energy above ~4 kHz) and how much of it is low end (below ~150 Hz). */
    static float[] measure(short[] pcm) {
        float high = 0.0f;
        float low = 0.0f;
        double total = 0.0;
        double highSum = 0.0;
        double lowSum = 0.0;
        float previous = 0.0f;
        float kHigh = (float) Math.exp(-2.0 * Math.PI * 4000.0 / RATE);
        float kLow = 1.0f - (float) Math.exp(-2.0 * Math.PI * 150.0 / RATE);
        for (int i = 0; i < pcm.length; i += 2) {
            float x = (pcm[i] + pcm[i + 1]) * 0.5f / 32768.0f;
            high = kHigh * (high + x - previous);
            previous = x;
            low += kLow * (x - low);
            total += x * x;
            highSum += high * high;
            lowSum += low * low;
        }
        if (total <= 0.0) {
            return new float[]{0.0f, 0.0f};
        }
        return new float[]{(float) Math.min(1.0, highSum / total), (float) Math.min(1.0, lowSum / total)};
    }

    static Sample apply(Sample source, int amount) {
        float a = Math.max(0, Math.min(100, amount)) / 100.0f;
        if (a <= 0.0f) {
            return source;
        }
        short[] pcm = source.clean;
        int frames = pcm.length / 2;
        float[] feel = measure(pcm);
        float bright = Math.min(1.0f, feel[0] * 3.0f);
        float lows = Math.min(1.0f, feel[1] * 2.0f);

        // the click: only the first millisecond or two of a hit, where a very fast envelope runs ahead of a
        // fast one, is rounded; the hit itself (the punch) is left alone
        float round = 0.65f * a * bright;
        float floor = (float) Math.pow(10.0, -4.5 * a / 20.0);
        float[] attack = new float[frames];
        float edge = 0.0f;
        float hit = 0.0f;
        float edgeUp = coefficient(0.00005);
        float edgeDown = coefficient(0.004);
        float hitUp = coefficient(0.0015);
        float hitDown = coefficient(0.03);
        for (int i = 0; i < frames; i++) {
            float level = Math.max(Math.abs(pcm[i * 2]), Math.abs(pcm[i * 2 + 1])) / 32768.0f;
            edge += (level - edge) * (level > edge ? edgeUp : edgeDown);
            hit += (level - hit) * (level > hit ? hitUp : hitDown);
            float gain = 1.0f;
            if (edge > hit && edge > 1.0e-5f) {
                gain = Math.max(floor, (float) Math.pow(hit / edge, round));
            }
            attack[i] = gain;
        }

        // tone: a softer top that keeps its air (the drum machine already rounds the very top), a little warmth
        // low on thin sounds, a touch less bite in the presence
        double top = 16000.0 * Math.pow((12000.0 + 3000.0 * (1.0f - bright)) / 16000.0, a);
        Desk.Biquad[] lowPass = {Desk.Biquad.lowPass(top, 0.6, RATE), Desk.Biquad.lowPass(top, 0.6, RATE)};
        double shelf = -a * (1.0 + 2.0 * bright);
        Desk.Biquad[] air = {Desk.Biquad.shelf(false, 7000.0, shelf, RATE), Desk.Biquad.shelf(false, 7000.0, shelf, RATE)};
        double warmth = 1.5 * a * (1.0f - 0.6f * bright) * (1.0f - 0.5f * lows);
        Desk.Biquad[] body = {Desk.Biquad.peak(160.0, 0.8, warmth, RATE), Desk.Biquad.peak(160.0, 0.8, warmth, RATE)};
        Desk.Biquad[] presence = {Desk.Biquad.peak(3000.0, 0.8, -0.6 * a, RATE), Desk.Biquad.peak(3000.0, 0.8, -0.6 * a, RATE)};

        // tape: smooth saturation with a small bias for even harmonics, then a DC blocker
        float drive = 1.0f + 0.5f * a;
        float bias = 0.08f * a;
        float k = 0.55f;
        float offset = Desk.soft(bias, k);
        float dcPole = 1.0f - (float) (2.0 * Math.PI * 10.0 / RATE);
        float[] dcIn = new float[2];
        float[] dcOut = new float[2];

        float[] out = new float[pcm.length];
        double before = 0.0;
        double after = 0.0;
        float peak = 0.0f;
        for (int i = 0; i < frames; i++) {
            for (int c = 0; c < 2; c++) {
                float x = pcm[i * 2 + c] / 32768.0f;
                before += x * x;
                float y = x * attack[i];
                y = presence[c].run(body[c].run(air[c].run(lowPass[c].run(y))));
                y = (Desk.soft(drive * y + bias, k) - offset) / drive;
                float dc = y - dcIn[c] + dcPole * dcOut[c];
                dcIn[c] = y;
                dcOut[c] = dc;
                out[i * 2 + c] = dc;
                after += dc * dc;
                peak = Math.max(peak, Math.abs(dc));
            }
        }
        if (after <= 0.0 || peak <= 0.0f) {
            return source;
        }
        // same loudness as the source; the few peaks that would then pass 0.95 are limited smoothly
        float gain = Math.min(4.0f, (float) Math.sqrt(before / after));
        float[] limit = limit(out, gain, 0.95f);
        short[] warm = new short[pcm.length];
        for (int i = 0; i < pcm.length; i++) {
            warm[i] = Sample.quant(out[i] * gain * limit[i / 2]);
        }
        return Sample.of(source.name, warm, source.cut);
    }

    /**
     * Per-frame gains that keep interleaved stereo {@code out} times {@code gain} under {@code ceiling}: the few
     * peaks above it are limited smoothly (a 1 ms look-ahead and a 25 ms recovery), the way tape takes the edge
     * off a hat.
     */
    static float[] limit(float[] out, float gain, float ceiling) {
        int frames = out.length / 2;
        float[] limit = new float[frames];
        float recover = coefficient(0.025);
        float lead = coefficient(0.001);
        float held = 1.0f;
        for (int i = 0; i < frames; i++) {
            float level = Math.max(Math.abs(out[i * 2]), Math.abs(out[i * 2 + 1])) * gain;
            float need = level > ceiling ? ceiling / level : 1.0f;
            held = Math.min(need, held + (1.0f - held) * recover);
            limit[i] = held;
        }
        held = 1.0f;
        for (int i = frames - 1; i >= 0; i--) {
            held = Math.min(limit[i], held + (1.0f - held) * lead);
            limit[i] = held;
        }
        return limit;
    }

    /** One-pole smoothing coefficient for a time constant in seconds. */
    static float coefficient(double seconds) {
        return 1.0f - (float) Math.exp(-1.0 / (seconds * RATE));
    }
}
