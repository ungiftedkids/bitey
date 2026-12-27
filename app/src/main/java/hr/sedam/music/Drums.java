package hr.sedam.music;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Drum sample playback: up to 24 hits at once, each summed into its pad's channel (padL/padR, at its level and pan)
 * for the desk's channel strips. A new hit on a pad chokes the old one with a short fade (no click).
 * <p>
 * The steps play exactly on the grid, as on a drum machine (the swing moves every second sixteenth, nothing else
 * moves): what is programmed is what plays. A softer step is also darker, as on a sampler where velocity opens
 * the filter: Soft about 4 kHz, Normal and Accent open.
 */
final class Drums {
    private int cursor;
    /** Level of the last kick (0..1), for the pump on the chords. */
    float kick;
    float left;
    boolean playing;
    float right;
    /** This frame's sound of each pad, at its level, tone and pan. */
    final float[] padL = new float[8];
    final float[] padR = new float[8];
    /** The pads' channels (tone, pan, sends to the rack) and how long each has been quiet. */
    final Strips.Bank bank;
    private final int[] quiet = new int[8];
    /** Per-frame fade of a choked hit: -60 dB in about 10 ms. */
    private final float choke;
    final int sr;
    private final Hit[] hits = new Hit[24];
    private final float[] pair = new float[2];
    /** Pads tapped on the screen, one bit each; the audio thread plays and clears them. */
    final AtomicInteger pads = new AtomicInteger();
    volatile int step = -1;
    /** The sample browser's preview and the pad whose channel it plays in. */
    final Listen listen;
    volatile int listenPad;
    int next = 0;
    int strikes = 0;

    private static final class Hit {
        float amp;
        boolean fade;
        int pad;
        double pos;
        boolean preview;
        float rate;
        Sample sample;
        /** Its tone (1 = open, lower = darker) and filter state. */
        float tone;
        float lpL;
        float lpR;

        private Hit() {
        }
    }

    Drums(int sr) {
        this.sr = sr;
        this.choke = Voice.coef(0.0015f, sr);
        this.bank = new Strips.Bank(sr);
        this.listen = new Listen(sr);
        for (int i = 0; i < this.hits.length; i++) {
            this.hits[i] = new Hit();
        }
    }

    void audition(int pad) {
        int bits;
        do {
            bits = this.pads.get();
        } while (!this.pads.compareAndSet(bits, (1 << pad) | bits));
    }

    /** Starts a hit; a new hit fades out the one already playing on that pad (closed and open hat choke each other). */
    void hit(Beat beat, int pad, int velocity, boolean preview) {
        Sample sample = beat.sound(pad);
        if (sample == null) {
            return;
        }
        Hit[] all = this.hits;
        int slot = this.cursor;
        this.cursor = slot + 1;
        Hit hit = all[slot];
        if (this.cursor == this.hits.length) {
            this.cursor = 0;
        }
        hit.pad = pad;
        hit.sample = sample;
        hit.pos = 0.0d;
        hit.rate = (48000.0f / this.sr) * Voice.RATIO[beat.pitch[pad] + 12];
        hit.fade = false;
        hit.preview = preview;
        hit.lpL = 0.0f;
        hit.lpR = 0.0f;
        // a softer hit is darker: about 4 kHz for a ghost note, open from a normal hit up
        float level = velocity;
        float hz = 4000.0f * (float) Math.exp((level - 47.0f) * 0.045f);
        hit.tone = hz >= 0.45f * this.sr ? 1.0f : 1.0f - (float) Math.exp(-6.283185307179586 * hz / this.sr);
        choke(hit);
        hit.amp = (0.535f * level) / 112.0f;
        if (pad != 0 || preview || beat.gain[0] <= 0) {
            return;
        }
        this.kick = Math.min(1.0f, level / 94.0f);
    }

    /** The hit starts: the one already playing on its pad fades out (closed and open hat choke each other). */
    private void choke(Hit hit) {
        int pad = hit.pad;
        for (Hit old : this.hits) {
            if (old != hit && old.sample != null && (old.pad == pad || ((pad == 2 || pad == 3) && (old.pad == 2 || old.pad == 3)))) {
                old.fade = true;
            }
        }
    }

    /** Whether any hit is still playing (or about to). */
    boolean active() {
        if (this.listen.active()) {
            return true;
        }
        for (Hit hit : this.hits) {
            if (hit.sample != null) {
                return true;
            }
        }
        return false;
    }

    void sync(Music music, boolean restart) {
        Beat beat = music.beat;
        if (restart || !music.run) {
            this.next = 0;
            this.step = -1;
            this.kick = 0.0f;
            if (restart) {
                for (Hit hit : this.hits) {
                    if (hit.sample != null && !hit.preview) {
                        hit.fade = true;
                    }
                }
            }
        }
        for (Hit hit : this.hits) {
            if (hit.sample != null && ((!hit.preview && (beat.drumOff() || beat.muted(hit.pad))) || hit.sample != beat.sound(hit.pad))) {
                hit.fade = true;
            }
        }
    }

    void triggerPads(Beat beat) {
        this.listen.take();
        int bits = this.pads.getAndSet(0);
        if (bits != 0) {
            for (int pad = 0; pad < 8; pad++) {
                if (((1 << pad) & bits) != 0) {
                    hit(beat, pad, 110, true);
                }
            }
        }
    }

    /** Fires the next 16th step once the song position has reached it. */
    void clock(Beat beat, double position, int bar) {
        if (this.next >= 16 || position + 1.0E-7d < beat.tick(this.next)) {
            return;
        }
        int step = this.next;
        this.next = step + 1;
        int page = Beat.page(beat.pages, bar);
        this.step = (page * 16) + step;
        if (beat.drumOff()) {
            return;
        }
        for (int pad = 0; pad < 8; pad++) {
            int velocity = beat.steps[(page * 128) + (pad * 16) + step];
            if (velocity > 0 && !beat.muted(pad)) {
                hit(beat, pad, velocity, false);
                this.strikes++;
            }
        }
    }

    /** One frame: every playing hit into its pad's channel (decay, tone, pan, sends); left/right is the plain sum. */
    void render(Beat beat) {
        this.playing = false;
        float[] padL = this.padL;
        float[] padR = this.padR;
        for (int pad = 0; pad < 8; pad++) {
            padL[pad] = 0.0f;
            padR[pad] = 0.0f;
        }
        Strips strips = beat.strips;
        for (Hit hit : this.hits) {
            Sample sample = hit.sample;
            if (sample == null) {
                continue;
            }
            int frames = sample.clean.length / 2;
            if (((int) hit.pos) * 2 + 3 >= sample.clean.length || hit.amp < 8.0E-5f) {
                hit.sample = null;
                continue;
            }
            this.playing = true;
            float shape = Strips.decay(strips.decay[hit.pad], hit.pos, frames, Sample.RATE);
            if (shape == 0.0f) {
                hit.sample = null;
                continue;
            }
            short[] pcm = sample.clean;
            double pos = hit.pos;
            if (hit.rate > 1.414f) {
                pcm = sample.cleanHalf;
                pos = hit.pos * 0.5d;
            }
            int frame = (int) pos;
            Dsp.sinc2(pcm, frame, (float) (pos - (double) frame), this.pair);
            float gain = shape * hit.amp * (float) beat.gain[hit.pad] / 3276800.0f;
            float l = this.pair[0] * gain;
            float r = this.pair[1] * gain;
            if (hit.tone < 1.0f) {
                l = hit.lpL += hit.tone * (l - hit.lpL);
                r = hit.lpR += hit.tone * (r - hit.lpR);
            }
            padL[hit.pad] += l;
            padR[hit.pad] += r;
            hit.pos = hit.pos + (double) hit.rate;
            if (hit.fade) {
                hit.amp *= this.choke;
            }
        }
        // the browser's preview, as a hit at 110 on its pad (level, pitch, decay, and then the pad's channel)
        int at = this.listenPad;
        this.listen.render((0.535f * 110.0f / 112.0f) * (float) beat.gain[at] / 3276800.0f,
                (48000.0f / this.sr) * Voice.RATIO[beat.pitch[at] + 12], strips.decay[at]);
        if (this.listen.l != 0.0f || this.listen.r != 0.0f) {
            this.playing = true;
            padL[at] += this.listen.l;
            padR[at] += this.listen.r;
        }
        Strips.Bank bank = this.bank;
        bank.begin();
        float sumLeft = 0.0f;
        float sumRight = 0.0f;
        for (int pad = 0; pad < 8; pad++) {
            if (padL[pad] == 0.0f && padR[pad] == 0.0f) {
                if (this.quiet[pad] > 4800) {
                    continue;
                }
                this.quiet[pad]++;
            } else {
                this.quiet[pad] = 0;
            }
            bank.run(pad, strips, padL[pad], padR[pad]);
            padL[pad] = bank.l;
            padR[pad] = bank.r;
            sumLeft += bank.l;
            sumRight += bank.r;
        }
        this.left = sumLeft;
        this.right = sumRight;
    }
}
