package hr.sedam.music;

import java.util.concurrent.atomic.AtomicReference;

/**
 * The sample browser's preview: one sound at a time, handed over from the screen and played on the audio thread
 * (Drums puts it into the pad's own channel, Bitey into its bus before the filter), so a sound is heard the way it
 * will sound once it is used. A new sound takes over at once while the one before fades out (about 10 ms, as a
 * choked hit), so nothing is cut dead; a stop fades it the same way.
 */
final class Listen {
    private static final Object STOP = new Object();
    private final AtomicReference<Object> next = new AtomicReference<>();
    private final float[] pair = new float[2];
    private final float choke;
    private One now = new One();
    private One old = new One();
    float l;
    float r;

    /** One sound playing. */
    private static final class One {
        Sample sample;
        double pos;
        float amp;
        boolean fade;
    }

    Listen(int sr) {
        this.choke = Voice.coef(0.0015f, sr);
    }

    /** From the screen. */
    void play(Sample sample) {
        this.next.set(sample);
    }

    /** From the screen. */
    void stop() {
        this.next.set(STOP);
    }

    /** Audio thread, once a block: takes what the screen handed over. */
    void take() {
        Object got = this.next.getAndSet(null);
        if (got == null) {
            return;
        }
        if (this.now.sample != null) {
            // the one playing fades out beside the new one
            One gone = this.old;
            this.old = this.now;
            this.now = gone;
            this.old.fade = true;
        }
        this.now.sample = null;
        if (got != STOP) {
            this.now.sample = (Sample) got;
            this.now.pos = 0.0d;
            this.now.amp = 1.0f;
            this.now.fade = false;
        }
    }

    /** Whether it is playing, or about to. */
    boolean active() {
        return this.now.sample != null || this.old.sample != null || this.next.get() != null;
    }

    /** One frame: {@code gain} per PCM unit, {@code rate} in source frames per frame, {@code decay} 0–100 (-1 = whole). */
    void render(float gain, float rate, int decay) {
        this.l = 0.0f;
        this.r = 0.0f;
        play(this.old, gain, rate, decay);
        play(this.now, gain, rate, decay);
    }

    private void play(One one, float gain, float rate, int decay) {
        Sample sample = one.sample;
        if (sample == null) {
            return;
        }
        short[] pcm = sample.clean;
        if (((int) one.pos) * 2 + 3 >= pcm.length || one.amp < 8.0E-5f) {
            one.sample = null;
            return;
        }
        float shape = decay < 0 ? 1.0f : Strips.decay(decay, one.pos, pcm.length / 2, Sample.RATE);
        if (shape == 0.0f) {
            one.sample = null;
            return;
        }
        double pos = one.pos;
        if (rate > 1.414f) {
            pcm = sample.cleanHalf;
            pos *= 0.5d;
        }
        int frame = (int) pos;
        Dsp.sinc2(pcm, frame, (float) (pos - frame), this.pair);
        // a soft start (0.2 ms), so a file that starts mid-wave does not click
        float g = shape * one.amp * gain * (float) Math.min(1.0d, (one.pos + 1.0d) / 10.0d);
        this.l += this.pair[0] * g;
        this.r += this.pair[1] * g;
        one.pos += rate;
        if (one.fade) {
            one.amp *= this.choke;
        }
    }
}
