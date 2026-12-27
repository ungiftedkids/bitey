package hr.sedam.music;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bitey: a sample cut into 8 bites on its hits (see {@link Chop}) and a pattern of up to 64 steps.
 * A step holds 0 (rest) or {@code bite + 1}: a trigger, as on the drum pads. Each bite has its own channel, as a
 * pad has: level, pitch, and the {@link Strips} (pan, decay, tone, reverb and delay sends).
 * With "in time" on and a tempo found, the bites play stretched to the song's tempo
 * (see {@link Stretch}), so a loop stays a loop at any bpm.
 */
final class Bites {
    static final int BITES = Chop.BITES;
    /** Marker of the saved state; 7 was Sedam 0.8. Steps saved with a flavour (reversed, half, stutter) play plain. */
    static final int VERSION = 8;
    static final int[] CENTRE = {50, 50, 50, 50, 50, 50, 50, 50};
    static final int[] DRY = new int[8];

    int[] cells = new int[64];
    int gain = 70;
    /** Each bite's level (80 = as cut, up to 100 = +2 dB) and pitch in semitones, and its channel settings. */
    int[] level = {80, 80, 80, 80, 80, 80, 80, 80};
    int[] pitch = new int[8];
    Strips strips = new Strips(CENTRE, DRY);
    boolean mute;
    int pages = 1;
    int used = 1;
    /** In time: bites play stretched to the song's tempo (when the sample has one). */
    boolean sync = true;
    /** The sample's tempo as chosen when it was loaded (half/double nearest the song), ×100; 0 = not yet. */
    int found;
    Sample sample;
    /** The bites as recorded, with the sample's analysis; null until analysed. */
    Cut chop;
    /** The bites stretched to the song's tempo; null without a tempo. */
    Cut fit;

    Bites() {
    }

    Bites(Bites bites) {
        this.sample = bites.sample;
        this.chop = bites.chop;
        this.fit = bites.fit;
        this.cells = bites.cells.clone();
        this.pages = bites.pages;
        this.used = bites.used;
        this.gain = bites.gain;
        this.mute = bites.mute;
        this.sync = bites.sync;
        this.found = bites.found;
        this.level = bites.level.clone();
        this.pitch = bites.pitch.clone();
        this.strips = new Strips(bites.strips);
    }

    static int bite(int cell) {
        return (cell - 1) % BITES;
    }

    static int cell(int bite) {
        return bite + 1;
    }

    /** The bites that play now: stretched when in time and there is a tempo, else as recorded. */
    Cut play() {
        Cut chop = this.chop;
        if (chop == null || chop.sample != this.sample) {
            return null;
        }
        Cut fit = this.fit;
        return this.sync && fit != null && fit.sample == this.sample ? fit : chop;
    }

    boolean hasTempo() {
        return this.chop != null && this.chop.sample == this.sample && this.chop.map.bpm > 0.0f;
    }

    void toggle(int page) {
        this.pages = Beat.switchPage(this.pages, this.used, this.cells, 16, page);
        this.used |= this.pages;
    }

    boolean notes() {
        if (this.mute || this.gain == 0) {
            return false;
        }
        for (int i = 0; i < 64; i++) {
            if (this.cells[i] != 0 && (this.pages & (1 << (i / 16))) != 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * The home pattern: every bite on the step where it starts, so the sample plays back as recorded
     * (as many pages as it is long, at most 4). Without a tempo the bites go on eighths of one bar.
     */
    void layout() {
        Arrays.fill(this.cells, 0);
        int bars = 1;
        Cut chop = this.chop;
        if (chop != null && chop.map.bpm > 0.0f) {
            int at = 0;
            for (int i = 0; i < BITES; i++) {
                if (chop.cuts[i + 1] <= chop.cuts[i]) {
                    continue;
                }
                if (at < 64) {
                    this.cells[at] = i + 1;
                }
                at += chop.map.sixteenths[i];
            }
            bars = Math.max(1, Math.min(4, (at + 15) / 16));
        } else {
            for (int i = 0; i < BITES; i++) {
                this.cells[i * 2] = i + 1;
            }
        }
        this.pages = (1 << bars) - 1;
        this.used |= this.pages;
    }

    int[] save(int[] state, Beat beat) {
        int[] out = Arrays.copyOf(state, 700);
        System.arraycopy(this.cells, 0, out, 625, 64);
        out[689] = this.pages;
        out[690] = this.used;
        out[691] = this.gain;
        out[692] = this.mute ? 1 : 0;
        out[693] = this.sync ? 0 : 1;
        out[694] = this.found;
        out[695] = 0;
        out[696] = beat.stages;
        out[697] = beat.heat;
        out[698] = beat.bypass ? 1 : 0;
        out[699] = VERSION;
        return out;
    }

    void read(int[] state, Beat beat) {
        if (state.length < 700 || (state[699] != 7 && state[699] != VERSION)) {
            return;
        }
        System.arraycopy(state, 625, this.cells, 0, 64);
        this.pages = Math.max(1, state[689] & 15);
        this.used = state[690];
        this.gain = state[691];
        this.mute = state[692] != 0;
        beat.stages = state[696];
        beat.heat = state[697];
        beat.bypass = state[698] != 0;
        if (state[699] == VERSION) {
            this.sync = state[693] == 0;
            this.found = Math.max(0, state[694]);
        }
        // a step is a trigger: one saved reversed, half or stuttered (0.9.10 and before) plays plain
        for (int i = 0; i < 64; i++) {
            int c = this.cells[i];
            this.cells[i] = c >= 1 && c <= BITES * 4 ? bite(c) + 1 : 0;
        }
    }

    /** The bites' channels, saved after the pads' (see Music.save). */
    void saveChannels(int[] out, int at) {
        System.arraycopy(this.level, 0, out, at, 8);
        System.arraycopy(this.pitch, 0, out, at + 8, 8);
        this.strips.save(out, at + 16);
    }

    void readChannels(int[] in, int at) {
        for (int i = 0; i < 8; i++) {
            this.level[i] = Math.max(0, Math.min(100, in[at + i]));
            this.pitch[i] = Math.max(-12, Math.min(12, in[at + 8 + i]));
        }
        this.strips.read(in, at + 16);
    }

    /**
     * Bites ready to play: the PCM (evened towards the app's balance, {@link Balance}, sampled into the rack
     * sampler, {@link Machine}, and each bite shaped into a
     * one-shot by {@link Chop#shape}), where each bite starts (BITES + 1 frames), and what it was made from.
     */
    static final class Cut {
        final Sample sample;
        /** The sample's analysis, its tempo set to the half/double nearest the song when it was loaded. */
        final Chop.Map map;
        final short[] pcm;
        final int[] cuts;
        /** Song tempo the bites are stretched to; 0 = as recorded. */
        final int bpm;

        Cut(Sample sample, Chop.Map map, short[] pcm, int[] cuts, int bpm) {
            this.sample = sample;
            this.map = map;
            this.pcm = pcm;
            this.cuts = cuts;
            this.bpm = bpm;
        }

        /** Finds the hits and the tempo, follows the tempo to the half/double nearest {@code near}, cuts 8 bites. */
        static Cut analyse(Sample sample, float near) {
            Chop.Map map = Chop.analyse(sample.clean);
            if (near > 0.0f) {
                Chop.follow(map, near, sample.frames());
            }
            short[] even = Balance.even(sample.clean, Balance.gains(sample.clean));
            return new Cut(sample, map, Chop.shape(Machine.convert(even, Machine.SAMPLER), map), map.cuts.clone(), 0);
        }

        /** The bites stretched to {@code bpm}, each its whole number of sixteenths long; null without a tempo. */
        Cut fit(int bpm) {
            if (this.map.bpm <= 0.0f || bpm <= 0) {
                return null;
            }
            int[] cuts = this.map.cuts.clone();
            short[] stretched = Stretch.fit(this.sample.clean, cuts, this.map.sixteenths, bpm, this.map.onsets);
            short[] pcm = Machine.convert(Balance.even(stretched, Balance.gains(this.sample.clean)), Machine.SAMPLER);
            return new Cut(this.sample, this.map, Chop.shape(pcm, cuts, Chop.rises(this.sample.clean, this.map.cuts, this.map.onsets)), cuts, bpm);
        }

        int frames() {
            return this.pcm.length / 2;
        }
    }

    /** One playing bite. */
    static class Head {
        float amp;
        int from;
        float l;
        boolean manual;
        double offset;
        private final float[] pair = new float[2];
        /** The PCM it plays from; null when silent. */
        short[] pcm;
        float r;
        int slice;
        /** Where the whole bite starts and its length, for the playhead. */
        int start;
        int span;
        float speed;
        int to;

        void fire(Bites bites, int cell, int sr, boolean manual) {
            this.manual = manual;
            this.offset = 0.0d;
            this.amp = 1.0f;
            this.pcm = null;
            Cut cut = bites.play();
            if (cut == null || cell <= 0) {
                return;
            }
            int slice = bite(cell);
            this.slice = slice;
            this.from = cut.cuts[slice];
            this.to = cut.cuts[slice + 1];
            if (this.to - this.from < 8) {
                return;
            }
            this.start = this.from;
            this.span = this.to - this.from;
            this.speed = Voice.RATIO[Math.max(-12, Math.min(12, bites.pitch[slice])) + 12] * Sample.RATE / sr;
            this.pcm = cut.pcm;
        }

        void render(float gain, int decay, boolean fading, float choke) {
            this.r = 0.0f;
            this.l = 0.0f;
            short[] pcm = this.pcm;
            if (pcm == null) {
                return;
            }
            double end = (this.to - this.from) - 1;
            float shape = Strips.decay(decay, this.offset, end, Sample.RATE);
            if (this.offset >= end || this.amp < 4.0E-4f || shape == 0.0f) {
                this.pcm = null;
                return;
            }
            float level = shape * this.amp * gain * (float) Math.min(1.0d, Math.min((this.offset + 1.0d) / 8.0d, (end - this.offset) / 115.0d)) / 32768.0f;
            if (fading) {
                this.amp *= choke;
            }
            double pos = this.from + this.offset;
            int frame = (int) pos;
            Dsp.sinc2(pcm, frame, (float) (pos - frame), this.pair);
            this.l = this.pair[0] * level;
            this.r = this.pair[1] * level;
            this.offset += this.speed;
        }

        /** How far into the whole bite it is, 0–1. */
        float where() {
            double pos = this.from + this.offset;
            return (float) Math.max(0.0d, Math.min(1.0d, (pos - this.start) / this.span));
        }
    }

    /**
     * Plays the pattern on the drum clock, and bites tapped on the screen, like pads: every bite has its own
     * voice, so different bites ring over each other; a bite played again chokes its last one with a short fade
     * (no click). Taps land in a bit set, so fast taps with several fingers are never lost. Each bite then goes
     * through its channel (tone, pan, sends to the rack), as a drum pad does.
     */
    static final class Player {
        float l;
        Sample loaded;
        /** The newest bite playing plus how far into it (e.g. 2.5 = halfway through bite 3), for the playhead. */
        volatile float playPos;
        float r;
        boolean sounding;
        final int sr;
        float vol;
        /** Cells tapped on the screen (bit cell - 1); the audio thread plays and clears them. */
        final AtomicLong taps = new AtomicLong();
        final Head[] voices = new Head[BITES];
        /** Voices let go, fading out (2 ms); a bite played again hands its last voice here, never cut dead. */
        final Head[] fading = new Head[2 * BITES];
        private Head newest;
        private final float choke;
        volatile int step = -1;
        /** Bites sounding now, one bit each, for the faces. */
        volatile int lit;
        int last = -1;
        /** The bites' channels, and each bite's sound this frame. */
        final Strips.Bank bank;
        private final float[] biteL = new float[BITES];
        private final float[] biteR = new float[BITES];
        private final int[] quiet = new int[BITES];
        /** The filter sweep from the waveform (-1 low-pass … 0 open … 1 high-pass), as set and as heard (gliding). */
        volatile float sweep;
        private float swept;
        private final Sweep filter;
        private final Sweep revFilter;
        private final Sweep dlyFilter;
        private final Dsp.Dust dust = new Dsp.Dust(40503);
        /** The sample browser's preview of a sound for Bitey (evened and through the sampler, as it will sound). */
        final Listen listen;

        Player(int sr) {
            this.sr = sr;
            for (int i = 0; i < BITES; i++) {
                this.voices[i] = new Head();
            }
            for (int i = 0; i < this.fading.length; i++) {
                this.fading[i] = new Head();
            }
            this.choke = Voice.coef(0.002f, sr);
            this.bank = new Strips.Bank(sr);
            this.filter = new Sweep(sr);
            this.revFilter = new Sweep(sr);
            this.dlyFilter = new Sweep(sr);
            this.listen = new Listen(sr);
        }

        /** From the screen: play this cell on the next block. */
        void tap(int cell) {
            if (cell <= 0 || cell > BITES) {
                return;
            }
            long bit = 1L << (cell - 1);
            long now;
            do {
                now = this.taps.get();
            } while (!this.taps.compareAndSet(now, now | bit));
        }

        void trigger(Music music, int cell, boolean manual) {
            int bite = bite(cell);
            let(bite);
            Head head = this.voices[bite];
            head.fire(music.bites, cell, this.sr, manual);
            if (head.pcm != null) {
                this.newest = head;
            }
        }

        /**
         * Lets a voice go: it fades out as a choked one, in a free fading slot (or the quietest one's, which is
         * nearly silent by then).
         */
        private void let(int bite) {
            Head old = this.voices[bite];
            if (old.pcm == null) {
                return;
            }
            int slot = 0;
            for (int i = 0; i < this.fading.length; i++) {
                Head gone = this.fading[i];
                if (gone.pcm == null) {
                    slot = i;
                    break;
                }
                if (gone.amp < this.fading[slot].amp) {
                    slot = i;
                }
            }
            Head free = this.fading[slot];
            free.pcm = null;
            this.fading[slot] = old;
            this.voices[bite] = free;
        }

        /** Whether any bite is still sounding (or fading). */
        boolean active() {
            if (this.listen.active()) {
                return true;
            }
            for (Head head : this.voices) {
                if (head.pcm != null) {
                    return true;
                }
            }
            for (Head head : this.fading) {
                if (head.pcm != null) {
                    return true;
                }
            }
            return false;
        }

        void sync(Music music, boolean restart) {
            if (restart || !music.run) {
                this.step = -1;
                this.last = -1;
            }
            boolean all = restart || music.bites.sample != this.loaded;
            if (all) {
                this.loaded = music.bites.sample;
            }
            for (int bite = 0; bite < BITES; bite++) {
                if (all || (!this.voices[bite].manual && music.bites.mute)) {
                    let(bite);
                }
            }
        }

        void preview(Music music) {
            this.listen.take();
            long bits = this.taps.getAndSet(0L);
            while (bits != 0L) {
                int cell = Long.numberOfTrailingZeros(bits) + 1;
                bits &= bits - 1;
                trigger(music, cell, true);
            }
        }

        void clock(Music music, int bar, int drumStep) {
            if (drumStep < 0 || this.last == drumStep) {
                return;
            }
            this.last = drumStep;
            Bites bites = music.bites;
            this.step = (Beat.page(bites.pages, bar) * 16) + (drumStep % 16);
            int cell = bites.cells[this.step];
            if (bites.mute || cell <= 0) {
                return;
            }
            trigger(music, cell, false);
        }

        void render(Music music) {
            Bites bites = music.bites;
            this.vol += ((bites.gain * 0.0063f) - this.vol) * 0.004f;
            float[] biteL = this.biteL;
            float[] biteR = this.biteR;
            for (int bite = 0; bite < BITES; bite++) {
                biteL[bite] = 0.0f;
                biteR[bite] = 0.0f;
            }
            Strips strips = bites.strips;
            int on = 0;
            boolean any = false;
            for (int bite = 0; bite < BITES; bite++) {
                Head voice = this.voices[bite];
                if (voice.pcm != null) {
                    voice.render(this.vol * bites.level[bite] * 0.0125f, strips.decay[bite], false, this.choke);
                    biteL[bite] += voice.l;
                    biteR[bite] += voice.r;
                    if (voice.pcm != null) {
                        on |= 1 << bite;
                    }
                }
            }
            for (Head gone : this.fading) {
                if (gone.pcm != null) {
                    int bite = gone.slice;
                    gone.render(this.vol * bites.level[bite] * 0.0125f, strips.decay[bite], true, this.choke);
                    biteL[bite] += gone.l;
                    biteR[bite] += gone.r;
                    any = true;
                }
            }
            Strips.Bank bank = this.bank;
            bank.begin();
            float sumL = 0.0f;
            float sumR = 0.0f;
            for (int bite = 0; bite < BITES; bite++) {
                if (biteL[bite] == 0.0f && biteR[bite] == 0.0f) {
                    if (this.quiet[bite] > 4800) {
                        continue;
                    }
                    this.quiet[bite]++;
                } else {
                    this.quiet[bite] = 0;
                }
                bank.run(bite, strips, biteL[bite], biteR[bite]);
                sumL += bank.l;
                sumR += bank.r;
            }
            // the browser's preview: at Bitey's volume and a bite's usual level, before the filter like the bites
            this.listen.render(this.vol * 80.0f * 0.0125f / 32768.0f, 48000.0f / this.sr, -1);
            sumL += this.listen.l;
            sumR += this.listen.r;
            float target = this.sweep;
            this.swept += (target - this.swept) * (target == 0.0f ? 2.0e-4f : 1.2e-3f);
            if (Math.abs(this.swept) < 2.0e-4f && target == 0.0f) {
                this.swept = 0.0f;
            }
            // the filter sweep (a ladder low-pass or a biting high-pass, see Sweep); open and untouched, it is not there
            float dust = this.dust.next();
            this.filter.process(sumL + dust, sumR - dust, this.swept);
            sumL = this.filter.L;
            sumR = this.filter.R;
            // the sends to the reverb and delay go through the same filter (a closed filter closes their echoes too)
            this.revFilter.follow(this.filter, bank.revL, bank.revR);
            this.dlyFilter.follow(this.filter, bank.dlyL, bank.dlyR);
            bank.revL = this.revFilter.L;
            bank.revR = this.revFilter.R;
            bank.dlyL = this.dlyFilter.L;
            bank.dlyR = this.dlyFilter.R;
            this.l = sumL;
            this.r = sumR;
            this.sounding = any || on != 0;
            this.lit = on;
            Head head = this.newest;
            if (head != null && head.pcm != null) {
                this.playPos = head.slice + head.where();
            }
        }
    }
}
