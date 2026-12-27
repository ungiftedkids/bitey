package hr.sedam.music;

/** Renders the whole app's audio, one block at a time, on the audio thread. */
final class Engine {
    double bar;
    final Bites.Player bites;
    double clock;
    final Drums drums;
    private float flutter;
    volatile float fraction;
    private int index;
    private Music last;
    private int marker;
    final Master master;
    int measure;
    volatile float meterL;
    volatile float meterR;
    volatile float peak;
    private Plan plan;
    volatile float reduction;
    private int serial;
    private float slow;
    final Space space;
    /** The sampler the live chords and bass play through ({@link Machine.Live}): the app's own sound. */
    private final Machine.Live keys;
    private final Machine.Live low;
    private float spin;
    final int sr;
    private double tick;
    final Voice[] pool = new Voice[32];
    volatile Music input = new Music().ready();
    volatile int step = -1;
    volatile int slot = -1;
    private int current = -1;
    private double releaseAt = -1.0d;
    final Dsp.Dither dither = new Dsp.Dither();
    private final Dsp.Dust dust = new Dsp.Dust(19937);
    /** Frames the engine has been stopped and silent (see render: at rest it computes nothing). */
    private int quietFrames;
    private float[] scratch = new float[0];

    Engine(int sr) {
        this.sr = sr;
        this.space = new Space(this.sr);
        this.keys = new Machine.Live(this.sr);
        this.low = new Machine.Live(this.sr);
        this.drums = new Drums(this.sr);
        this.bites = new Bites.Player(this.sr);
        this.master = new Master(this.sr);
        for (int i = 0; i < this.pool.length; i++) {
            this.pool[i] = new Voice(this.sr);
        }
    }

    /** The loudest chord voice (its level or its resonator), for the rest check. */
    float voiceLevel() {
        float most = 0.0f;
        for (Voice voice : this.pool) {
            most = Math.max(most, Math.max(voice.amp, Math.max(Math.abs(voice.resL), Math.abs(voice.resR))));
        }
        return most;
    }

    void release() {
        for (Voice voice : this.pool) {
            if (voice.amp > 1.0E-4f && !voice.released) {
                voice.off();
            }
        }
        this.current = -1;
        this.releaseAt = -1.0d;
    }

    /** A silent voice, or else the quietest one. */
    Voice free() {
        Voice quietest = this.pool[0];
        for (Voice voice : this.pool) {
            if (voice.amp < 1.4E-4f) {
                return voice;
            }
            if (voice.amp < quietest.amp) {
                quietest = voice;
            }
        }
        return quietest;
    }

    /** Plays one chord hit; the first note of a low hit is the bass. */
    void fire(Plan.Hit hit) {
        release();
        this.current = hit.slot;
        this.releaseAt = hit.end;
        float level = hit.notes.length <= 2 ? 0.185f : hit.notes.length >= 6 ? 0.111f : 0.128f;
        for (int n = 0; n < hit.notes.length; n++) {
            boolean bass = n == 0 && hit.low;
            int model = Music.model(this.last.patch);
            int patch = (!bass || model == 6 || model == 7) ? model : -1;
            int delay = Math.round(hit.offset[n] * (this.sr / (this.last.bpm * 8.0f)));
            if (this.last.style == 0 && !bass) {
                delay = delay + (((7 & ((this.serial * 13) + (n * 5))) * this.sr) / 2000);
            }
            Voice voice = free();
            voice.isBass = bass;
            voice.on(hit.notes[n], patch, delay, bass ? 0.138f : level, hit.velocity[n], ++this.serial);
        }
    }

    /**
     * Live chords in time: while the song plays, a chord pressed or let go on the keys lands on the grid (16ths,
     * swung like the drums; 8ths above 100 bpm). Pressed a little after a grid line (up to 45% of a step, at most
     * 90 ms, which is about what a phone's touch and speaker take) it plays at once, as if on the line; pressed
     * earlier it waits for the next line. A quick tap still sounds for a whole step. No setting: it just happens.
     */
    private final Music[] waiting = new Music[2];
    private final double[] due = new double[2];
    private int waits;
    /** Song time in ticks since Play (for the grid); and how late the last live chord came after its line. */
    private double song;
    private double late;

    /**
     * The song (bounced parts) played before the loop: Play song starts the tape at a part; the loop waits
     * ({@code waiting for the tape}) and starts from its top on the very frame the tape's last part ends, while
     * that part's tail still rings over it. A jump to another part fades the old place out over 3 ms.
     */
    private boolean tapeOn;
    private boolean loopWait;
    /** The loop of the snapshot has no steps: once the song has played to its end, nothing rolls on. */
    private boolean emptyLoop;
    private double tapeAt;
    private int tapeFrom;
    private double fadeAt;
    private int fadeFrom;
    private int fadeLeft;
    private final float[] tapeLR = new float[2];
    private static final int FADE = 144;
    /** For the screen: where the tape is (-1: not playing), where the loop is (0–1, -1: not playing), and which start. */
    volatile double tapeShown = -1.0;
    volatile float loopShown = -1.0f;
    volatile int cueShown = -1;
    volatile boolean tapePlaying;

    /** Picks up a new Music snapshot from the UI: at once, or, for a live chord while the song plays, on the grid. */
    void sync() {
        Music now = this.input;
        Music tail = this.waits > 0 ? this.waiting[this.waits - 1] : this.last;
        if (now == tail) {
            return;
        }
        if (tail != null && this.last != null && !this.loopWait && this.last.run && tail.run && now.run && now.bpm == tail.bpm
                && now.division == tail.division && now.pages == tail.pages
                && (now.live != tail.live || now.trigger != tail.trigger)) {
            double next = gridAfter(this.song);
            double before = gridBefore(this.song);
            double window = Math.min(0.45 * step(now), now.bpm * 8.0 * 0.09);
            if (this.waits == 0) {
                if (this.song - before <= window) {
                    this.late = this.song - before;
                    apply(now);
                    return;
                }
                this.waiting[0] = now;
                this.due[0] = next;
                this.waits = 1;
                return;
            }
            Music pending = this.waiting[this.waits - 1];
            if (now.live >= 0 || pending.live < 0) {
                // a new chord replaces what waits last (the latest key wins), on the same line
                this.waiting[this.waits - 1] = now;
                return;
            }
            // let go before its chord has sounded: the chord still plays one step, then stops on the line after
            if (this.waits < 2) {
                this.waiting[1] = now;
                this.due[1] = Math.max(next, gridAfter(this.due[0] + 1.0));
                this.waits = 2;
                return;
            }
            this.waiting[1] = now;
            return;
        }
        while (this.waits > 0) {
            take();
        }
        this.late = 0.0;
        apply(now);
    }

    /** The next waiting live change, now. */
    private void take() {
        Music next = this.waiting[0];
        this.waiting[0] = this.waiting[1];
        this.due[0] = this.due[1];
        this.waiting[1] = null;
        this.waits--;
        this.late = 0.0;
        apply(next);
    }

    /** One grid step in ticks: a 16th, or an 8th when 16ths come faster than 150 ms (above 100 bpm). */
    private static double step(Music music) {
        return music.bpm > 100 ? 240.0 : 120.0;
    }

    /** Start of grid line k (of 16 or 8) in the bar, in ticks; 16ths swing like the drums. */
    private double line(int k, Music music) {
        return step(music) > 120.0 ? k * 240.0 : music.beat.tick(k);
    }

    /** Song time of the last grid line at or before {@code at}. */
    private double gridBefore(double at) {
        Music music = this.last;
        double inBar = this.bar + (at - this.song);
        inBar -= Math.floor(inBar / 1920.0) * 1920.0;
        int lines = step(music) > 120.0 ? 8 : 16;
        double best = 0.0;
        for (int k = 0; k < lines; k++) {
            double t = line(k, music);
            if (t <= inBar + 1.0E-6) {
                best = t;
            }
        }
        return at - (inBar - best);
    }

    /** Song time of the first grid line at or after {@code at}. */
    private double gridAfter(double at) {
        Music music = this.last;
        double inBar = this.bar + (at - this.song);
        inBar -= Math.floor(inBar / 1920.0) * 1920.0;
        int lines = step(music) > 120.0 ? 8 : 16;
        double best = 1920.0;
        for (int k = lines - 1; k >= 0; k--) {
            double t = line(k, music);
            if (t >= inBar - 1.0E-6) {
                best = t;
            }
        }
        return at + (best - inBar);
    }

    /** At a start or stop: the tape starts at the chosen part (the loop waits for it), or stops softly. */
    private void cueTape(Music now) {
        if (this.tapeOn) {
            this.fadeAt = this.tapeAt;
            this.fadeFrom = this.tapeFrom;
            this.fadeLeft = FADE;
        }
        this.tapeOn = false;
        this.loopWait = false;
        Tape tape = now.tape;
        if (now.run && now.part >= 0 && tape != null && !tape.isEmpty()) {
            this.tapeFrom = Math.min(now.part, tape.parts.length - 1);
            this.tapeAt = tape.starts[this.tapeFrom];
            this.tapeOn = true;
            this.loopWait = true;
        }
        this.cueShown = now.cue;
    }

    /** Takes a Music snapshot and decides what has to restart. */
    private void apply(Music now) {
        Music before = this.last;
        this.last = now;
        this.plan = now.plan;
        this.emptyLoop = !now.hasNotes();
        boolean restart = before == null || before.run != now.run || before.division != now.division || before.cue != now.cue;
        if (restart) {
            this.bar = 0.0d;
            this.clock = 0.0d;
            this.measure = 0;
            this.song = 0.0d;
            this.master.pump.clear();
            if (before == null || before.run != now.run || before.cue != now.cue) {
                cueTape(now);
            }
        } else if (now.pages != before.pages) {
            this.clock = ((double) (this.measure * 1920) + this.bar) % (double) now.chordTicks();
            if (now.sequence()) {
                this.tick = this.clock;
                release();
            }
            this.marker = 0;
        }
        this.drums.sync(now, restart);
        this.bites.sync(now, restart);
        boolean reset = restart || (!now.sequence() && (now.live != before.live || now.trigger != before.trigger || now.style != before.style || now.key != before.key || now.oct != before.oct || now.mode != before.mode));
        if (reset) {
            release();
            this.tick = 0.0d;
            this.marker = 0;
            this.index = 0;
            if (now.run && now.live >= 0 && now.style >= 2) {
                // an arpeggio or pulse played live runs in step with the bar, from the line it came on
                this.tick = this.bar;
                while (this.index < this.plan.hits.length && this.plan.hits[this.index].start < this.bar - this.late - 1.0E-6) {
                    this.index++;
                }
            }
            return;
        }
        if (!before.sequence() && now.sequence()) {
            release();
            this.tick = this.clock;
        }
        boolean sound = !(now.mode == before.mode && now.key == before.key && now.oct == before.oct && now.patch == before.patch && now.style == before.style && (now.bass == 0) == (before.bass == 0));
        if (!sound && before.bass > 0 && before.bass != now.bass) {
            for (Voice voice : this.pool) {
                if (voice.amp > 1.4E-4f && voice.isBass) {
                    voice.scaleTo *= (float) now.bass / (float) before.bass;
                }
            }
        }
        if (now.sequence() || sound) {
            this.index = 0;
            this.marker = 0;
            while (this.index < this.plan.hits.length && (double) this.plan.hits[this.index].start < this.tick) {
                this.index++;
            }
            Plan.Hit previous = this.index == 0 ? null : this.plan.hits[this.index - 1];
            if (previous == null || (double) previous.end <= this.tick) {
                release();
            } else if (sound || this.current != previous.slot || (this.current >= 0 && before.seq[this.current] != now.seq[this.current])) {
                fire(previous);
            } else {
                this.releaseAt = previous.end;
            }
        }
    }

    static void quantize(float[] in, short[] out, int frames, Dsp.Dither dither) {
        Dsp.quantize(in, out, frames, dither);
    }

    void render(short[] out, int frames) {
        if (this.scratch.length < frames * 2) {
            this.scratch = new float[frames * 2];
        }
        render(this.scratch, frames);
        Dsp.quantize(this.scratch, out, frames, this.dither);
    }

    /** Renders frames of interleaved stereo: clock, chord voices, space, drums, bites, master. */
    void render(float[] out, int frames) {
        sync();
        Music music = this.last;
        double ticksPerFrame = (music.bpm * 8.0d) / this.sr;
        // the song has played to its end and the loop after it has no steps: it stops here, also with the
        // screen off (the screen's Stop follows when it is drawn), so the engine can rest instead of rolling silence
        boolean over = music.run && music.part >= 0 && this.emptyLoop && !this.tapeOn && !this.loopWait && this.cueShown == music.cue;
        boolean run = music.run && !over;
        this.drums.triggerPads(music.beat);
        this.bites.preview(music);
        // at rest: stopped, nothing ringing, and the output has been under -100 dB for half a second. Then nothing
        // is computed (it used to keep running every room and tail for 30 s after Stop); a tap wakes it at once
        boolean idle = !run && music.live < 0 && this.waits == 0 && !this.tapeOn && this.fadeLeft == 0
                && !this.drums.active() && !this.bites.active() && voiceLevel() < 1.4E-4f;
        if (!idle) {
            this.quietFrames = 0;
        } else if (this.quietFrames >= this.sr / 2) {
            java.util.Arrays.fill(out, 0, frames * 2, 0.0f);
            this.meterL *= 0.967f;
            this.meterR *= 0.967f;
            this.peak *= 0.941f;
            this.tapeShown = -1.0;
            this.tapePlaying = false;
            this.loopShown = -1.0f;
            this.step = -1;
            this.slot = -1;
            this.fraction = 0.0f;
            return;
        }
        float beatsPerFrame = music.bpm / (this.sr * 60.0f);
        int chordTicks = music.chordTicks();
        int echo = (int) ((this.sr * 45.0d) / music.bpm);
        float peakLeft = 0.0f;
        float peakRight = 0.0f;
        Tape tape = music.tape;
        double tapeStep = (double) Tape.RATE / this.sr;
        for (int i = 0; i < frames; i++) {
            if (this.waits > 0 && this.song + 1.0E-7d >= this.due[0]) {
                take();
                music = this.last;
            }
            float tapeL = 0.0f;
            float tapeR = 0.0f;
            if (this.fadeLeft > 0) {
                tape.read(this.fadeAt, this.fadeFrom, this.tapeLR);
                float g = this.fadeLeft / (float) FADE;
                tapeL += this.tapeLR[0] * g;
                tapeR += this.tapeLR[1] * g;
                this.fadeAt += tapeStep;
                this.fadeLeft--;
            }
            // the loop starts on the first frame at or past the song's end (the last tail may ring on over it)
            if (this.loopWait && this.tapeAt + 1.0E-9d >= tape.length()) {
                this.loopWait = false;
            }
            if (this.tapeOn) {
                tape.read(this.tapeAt, this.tapeFrom, this.tapeLR);
                tapeL += this.tapeLR[0];
                tapeR += this.tapeLR[1];
                this.tapeAt += tapeStep;
                if (this.tapeAt >= tape.end) {
                    this.tapeOn = false;
                }
            }
            boolean rolling = run && !this.loopWait;
            if (rolling) {
                if (this.bar + 1.0E-7d >= 1920.0d) {
                    this.bar -= 1920.0d;
                    this.measure = (this.measure + 1) % 48;
                    this.drums.next = 0;
                }
                if (this.clock + 1.0E-7d >= (double) chordTicks) {
                    this.clock -= (double) chordTicks;
                }
                this.drums.clock(music.beat, this.bar, this.measure);
                this.bites.clock(music, this.measure, this.drums.step);
                this.bar += ticksPerFrame;
                this.clock += ticksPerFrame;
                this.song += ticksPerFrame;
            }
            // while the loop waits for the tape its chords do not move yet (a chord played live still sounds)
            if (rolling || !run || music.live >= 0) {
                if (this.tick + 1.0E-7d >= this.plan.ticks && this.plan.loop) {
                    this.tick -= this.plan.ticks;
                    this.marker = 0;
                    this.index = 0;
                    release();
                }
                if (this.releaseAt >= 0.0d && this.tick + 1.0E-7d >= this.releaseAt) {
                    release();
                }
                if (this.index < this.plan.hits.length && this.tick + 1.0E-7d >= this.plan.hits[this.index].start) {
                    fire(this.plan.hits[this.index++]);
                }
                this.tick += ticksPerFrame;
                if (!this.plan.loop && this.tick > this.plan.ticks) {
                    this.tick = this.plan.ticks;
                }
            }
            this.slow += 1200.128f / this.sr;
            this.spin += 17072.129f / this.sr;
            this.flutter += 3424.256f / this.sr;
            if (this.slow >= 4096.0f) {
                this.slow -= 4096.0f;
            }
            if (this.spin >= 4096.0f) {
                this.spin -= 4096.0f;
            }
            if (this.flutter >= 4096.0f) {
                this.flutter -= 4096.0f;
            }
            float slowSin = Voice.sin(this.slow);
            float spinSin = Voice.sin(this.spin);
            float pitch = 2.3E-4f * slowSin + 1.0f;
            float chordLeft = 0.0f;
            float chordRight = 0.0f;
            float bassLeft = 0.0f;
            float bassRight = 0.0f;
            for (Voice voice : this.pool) {
                if (voice.amp >= 1.4E-4f || voice.resL != 0.0f || voice.resR != 0.0f) {
                    voice.render(pitch, spinSin, this.master.body);
                    if (voice.isBass) {
                        bassLeft += voice.L;
                        bassRight += voice.R;
                    } else {
                        chordLeft += voice.L;
                        chordRight += voice.R;
                    }
                }
            }
            float dust = this.dust.next();
            this.keys.process(chordLeft, chordRight);
            this.low.process(bassLeft, bassRight);
            bassLeft = this.low.L;
            bassRight = this.low.R;
            this.space.process(this.keys.L + dust, this.keys.R - dust, slowSin, Voice.sin(this.slow + 1327.0f), echo, music);
            this.drums.render(music.beat);
            // dust into the hats' channel too: the drum bus's room and overheads never sink into denormals
            this.drums.padL[2] += dust;
            this.drums.padR[2] -= dust;
            this.bites.render(music);
            this.master.biteSends = this.bites.bank;
            this.master.echo = echo;
            this.master.sliceL = this.bites.l;
            this.master.sliceR = this.bites.r;
            this.master.mix(music.beat, this.space.L, this.space.R, bassLeft, bassRight, this.drums, Voice.sin(this.flutter), spinSin, beatsPerFrame);
            float left = this.master.L;
            float right = this.master.R;
            if (tapeL != 0.0f || tapeR != 0.0f) {
                // the tape is already mastered: it joins after the master, rounded off softly where both are loud
                left = Tape.soft(left + tapeL);
                right = Tape.soft(right + tapeR);
            }
            out[i * 2] = Math.max(-1.0f, Math.min(1.0f, left));
            out[(i * 2) + 1] = Math.max(-1.0f, Math.min(1.0f, right));
            peakLeft = Math.max(peakLeft, Math.abs(left));
            peakRight = Math.max(peakRight, Math.abs(right));
        }
        if (run && this.marker > 0 && this.clock < this.plan.markers[this.marker]) {
            this.marker = 0;
        }
        while (this.marker + 2 < this.plan.markers.length && this.clock >= this.plan.markers[this.marker + 1]) {
            this.marker++;
        }
        this.tapeShown = this.tapeOn ? this.tapeAt : -1.0;
        this.tapePlaying = this.tapeOn || this.loopWait;
        this.loopShown = run && !this.loopWait ? (float) (((this.measure * 1920.0d + this.bar) % Math.max(1, music.total())) / Math.max(1, music.total())) : -1.0f;
        this.step = run ? music.keyIndex(this.marker) : -1;
        this.slot = music.sequence() ? this.current : -1;
        this.fraction = run ? (float) ((this.clock - this.plan.markers[this.marker]) / (this.plan.markers[this.marker + 1] - this.plan.markers[this.marker])) : 0.0f;
        float loudest = Math.max(peakLeft, peakRight);
        if (idle && loudest < 1.0E-5f) {
            this.quietFrames += frames;
        } else {
            this.quietFrames = 0;
        }
        this.meterL = Math.max(peakLeft, this.meterL * 0.967f);
        this.meterR = Math.max(peakRight, this.meterR * 0.967f);
        this.reduction = this.master.pump.reduction;
        this.peak = Math.max(loudest, this.peak * 0.941f);
    }
}
