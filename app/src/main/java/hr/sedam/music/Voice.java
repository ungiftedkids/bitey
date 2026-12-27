package hr.sedam.music;

import java.lang.reflect.Array;

/**
 * One chord or bass note. Its model ({@link Music#MODEL}): 0 Velvet EP and 9 Night Bus use the tine samples; 1 Lo-fi
 * Keys, 6 Grand and 7 Felt Piano the piano samples; the rest are synthesised: 2 Night Pad, 3 Glass FM, 4 Soft Pluck,
 * 5 Organ, 8 Strings, 10 Dub Stab, 11 Brass, and the instruments of 0.9.19: 12 Reed EP (FM reed with bark and
 * tremolo), 13 Celesta, 14 Vibes, 15 Marimba, 16 Kalimba (struck bars and tines: their own inharmonic partials, each
 * dying at its own rate), 17 Nylon and 18 Jazz Guitar (plucked strings: Karplus-Strong), 19 Choir (three formants
 * on detuned saws, vibrato), 20 Tape Flutes (breathy, with tape wow), 21 Poly Pad (PWM). Model -1 is the bass.
 */
final class Voice {
    static final int MASK = 4095;
    static final int SIZE = 4096;
    float L;
    float R;
    float age;
    float ageStep;
    float amp;
    float attack;
    float click;
    float cut;
    float dec;
    float decay;
    float declick;
    int delay;
    float detune;
    float drift;
    float fall;
    float fast;
    float gain;
    float inc;
    boolean isBass;
    float keyTuning;
    float lowL;
    float lowR;
    float mod;
    float octave;
    private final float[] pair = new float[2];
    float pan;
    int patch;
    float phase;
    double pos;
    float q;
    float r;
    boolean released;
    float resL;
    float resR;
    float[] saw;
    float[] saw2;
    float[] saw3;
    float slow;
    float speed;
    final int sr;
    float tail;
    short[] tape;
    float tune;
    float under;
    // the models of 0.9.19
    float lfo;
    float lfoInc;
    float lfo2;
    float lfo2Inc;
    float w2;
    float w3;
    float dc;
    float hiss;
    /** A level change while the voice sounds (the Bass slider), glided over ~10 ms so it never steps. */
    float scale = 1.0f;
    float scaleTo = 1.0f;
    float hissLp;
    int seed;
    final float[] line = new float[LINE];
    int lineAt;
    float lineLag;
    float lineLoss;
    float lineG;
    float string;
    int exciteLeft;
    int exciteLength;
    float excite;
    float exciteG;
    /** Where the string is plucked (0…1 of its length: near the bridge is brighter). */
    float pluckAt;
    /** Choir formants: three band-passes for each side (TPT state-variable), their coefficients and states. */
    final float[] fa1 = new float[3];
    final float[] fa2 = new float[3];
    final float[] fa3 = new float[3];
    final float[] fk = new float[3];
    final float[] ic1 = new float[6];
    final float[] ic2 = new float[6];
    static final int LINE = 4096;
    static final float[][] VOWEL = {{650.0f, 1080.0f, 2650.0f}, {400.0f, 840.0f, 2400.0f}};
    static final float[] FORMANT_Q = {5.0f, 7.0f, 9.0f};
    static final float[] FORMANT_GAIN = {1.0f, 0.55f, 0.28f};
    static final float[] SIN = new float[4096];
    static final float[][] SAW = (float[][]) Array.newInstance((Class<?>) Float.TYPE, 5, 4096);
    static final float[] HZ = new float[128];
    static final float[] RATIO = new float[25];

    static {
        for (int k = 0; k < 4096; k++) {
            SIN[k] = (float) Math.sin(((k * 3.141592653589793d) * 2.0d) / 4096.0d);
        }
        // Band-limited saws: bank b has 48 >> b harmonics, with a gentle cosine roll-off towards the top one.
        for (int b = 0; b < 5; b++) {
            int top = 48 >> b;
            for (int h = 1; h <= top; h++) {
                float weight = (float) (Math.cos(((h - 1) * 1.5707963267948966d) / top) / h);
                float[] table = SAW[b];
                for (int k = 0; k < 4096; k++) {
                    table[k] = table[k] + (SIN[(k * h) & 4095] * weight);
                }
            }
        }
        for (int note = 0; note < 128; note++) {
            HZ[note] = (float) (Math.pow(2.0d, (note - 69) / 12.0d) * 440.0d);
        }
        for (int step = 0; step < 25; step++) {
            RATIO[step] = (float) Math.pow(2.0d, (step - 12) / 12.0d);
        }
    }

    static float wave(float[] table, float phase) {
        float at = phase + 4096.0f;
        int index = (int) at;
        float a = table[index & 4095];
        return a + ((table[(index + 1) & 4095] - a) * (at - index));
    }

    static float sin(float phase) {
        return wave(SIN, phase);
    }

    static int bank(float hz, int sr) {
        int b = 0;
        while (b < 4 && (48 >> b) * hz > sr * 0.448f) {
            b++;
        }
        return b;
    }

    static float coef(float seconds, int sr) {
        return (float) Math.exp((-1.0f) / (seconds * sr));
    }

    Voice(int sr) {
        this.sr = sr;
    }

    void on(int note, int patch, int delay, float level, int velocity, int serial) {
        float release;
        this.resL += this.L;
        this.resR += this.R;
        this.R = 0.0f;
        this.L = 0.0f;
        float rise = 0.0025f;
        this.declick = coef(0.0025f, this.sr);
        this.patch = patch;
        this.delay = delay;
        this.released = false;
        this.under = 0.0f;
        this.phase = 0.0f;
        this.q = (serial * 137) & 511;
        this.r = (serial * 173) & 1023;
        this.octave = (note < 55 || note > 72) ? note > 72 ? 0.7f : 0.34f : 1.0f;
        this.keyTuning = ((((serial * 7919) & 255) - 127) * 3.9E-6f) + 1.0f;
        this.drift = ((serial * 4271) & 63) / 63.0f;
        this.inc = (HZ[note] * 4096.0f) / this.sr;
        this.saw = SAW[bank(HZ[note], this.sr)];
        this.saw2 = SAW[bank(HZ[note] * 2.02f, this.sr)];
        this.saw3 = SAW[bank(HZ[note] * 3.02f, this.sr)];
        this.tune = 1.002f;
        this.detune = 0.997f;
        this.mod = velocity * 0.01f;
        this.gain = this.mod * level;
        this.pan = patch < 0 ? 0.0f : Math.max(-0.235f, Math.min(0.235f, (note - 61) * 0.012f));
        this.lowR = 0.0f;
        this.lowL = 0.0f;
        this.cut = 0.76f;
        this.tape = null;
        float ring = 14.0f;
        float hz = HZ[note];
        this.lfo = (serial * 997) & 4095;
        this.lfo2 = (serial * 1361) & 4095;
        this.lfoInc = 0.0f;
        this.lfo2Inc = 0.0f;
        this.dc = 0.0f;
        this.hiss = 0.0f;
        this.hissLp = 0.0f;
        this.scale = 1.0f;
        this.scaleTo = 1.0f;
        this.seed = serial * 1103515245 + 12345;
        this.w2 = 1.0f;
        this.w3 = 1.0f;
        switch (patch) {
            case -1:
                this.gain *= 1.31f;
                this.cut = 0.134f;
                this.tune = 2.0011f;
                this.detune = 2.9967f;
                this.q = 80.0f;
                this.r = 94.0f;
                rise = 0.005f;
                release = 0.051f;
                ring = 3.35f;
                break;
            case 0:
            case 9:
                short[][] tines = Ivory.tines;
                if (tines != null) {
                    int zone = Math.max(0, Math.min(16, (note - 41) / 3));
                    this.tape = tines[zone];
                    this.speed = (24000.0f / this.sr) * RATIO[(note - ((zone * 3) + 42)) + 12] * this.keyTuning;
                    this.pos = 0.0d;
                }
                this.gain *= patch == 0 ? 1.54f : 1.28f;
                rise = patch == 0 ? 0.0015f : 0.013f;
                release = patch == 0 ? 0.172f : 0.26f;
                this.tune = 1.0032f;
                this.detune = 0.9964f;
                this.cut = patch == 0 ? 0.53f : 0.151f;
                break;
            case 1:
                this.tune = 1.0043f;
                this.detune = 0.9965f;
                this.cut = 0.21f;
                if (Ivory.notes != null) {
                    int zone = Math.max(0, Math.min(23, (note - 23) / 3));
                    this.tape = Ivory.notes[zone];
                    this.speed = (32000.0f / this.sr) * RATIO[(note - ((zone * 3) + 24)) + 12] * this.keyTuning;
                    this.pos = 0.0d;
                }
                release = 0.149f;
                ring = 3.8f;
                break;
            case 2:
                this.gain *= 0.92f;
                this.cut = 0.094f;
                this.tune = 1.0044f;
                this.detune = 0.995f;
                rise = 0.152f;
                release = 0.38f;
                break;
            case 3:
                this.gain *= 0.88f;
                this.tune = 3.003f;
                this.detune = 2.006f;
                rise = 0.0024f;
                release = 0.256f;
                ring = 1.9f;
                break;
            case 4:
                this.gain *= 1.45f;
                this.tune = 1.002f;
                this.detune = 2.014f;
                rise = 0.002f;
                release = 0.084f;
                ring = 0.39f;
                break;
            case 5:
                this.gain *= 0.88f;
                this.tune = 2.001f;
                this.detune = 3.004f;
                rise = 0.022f;
                release = 0.119f;
                ring = 24.0f;
                break;
            case 6:
            case 7:
                short[][] piano = Ivory.notes;
                if (piano == null) {
                    this.patch = 0;
                    this.tune = 2.003f;
                    this.detune = 5.014f;
                    rise = 0.004f;
                    release = 0.123f;
                    ring = 2.8f;
                    break;
                } else {
                    int zone = Math.max(0, Math.min(23, ((note - 24) + 1) / 3));
                    this.tape = piano[zone];
                    this.speed = (32000.0f / this.sr) * RATIO[(note - ((zone * 3) + 24)) + 12];
                    this.pos = 0.0d;
                    float pianoTail = patch == 6 ? 0.16f : 0.2f;
                    // Felt: the felt strip between hammer and strings: muffled, a soft start, shorter
                    this.cut = patch == 6 ? 0.83f : 0.075f;
                    if (patch == 7) {
                        rise = 0.009f;
                        this.gain *= 1.3f;
                    }
                    this.gain *= 3.7f;
                    ring = patch == 6 ? 60.0f : 5.0f;
                    release = pianoTail;
                    break;
                }
            case 8:
                this.gain *= 0.89f;
                this.tune = 1.007f;
                this.detune = 0.994f;
                this.cut = 0.33f;
                rise = 0.088f;
                ring = 17.0f;
                release = 0.345f;
                break;
            case 10:
                this.gain *= 1.06f;
                this.tune = 1.0053f;
                this.detune = 0.994f;
                // Dub Stab: a dark chord whose filter opens and closes slowly, ringing into the echo
                this.cut = 0.05f;
                release = 0.18f;
                ring = 1.2f;
                rise = 0.0015f;
                break;
            case 11:
                this.gain *= 0.84f;
                this.tune = 1.007f;
                this.detune = 0.992f;
                this.cut = 0.121f;
                rise = 0.046f;
                release = 0.215f;
                ring = 5.8f;
                break;
            case 12: // Reed EP: a reed under a felt hammer, FM with a bark when hit hard, the amp's tremolo
                this.gain *= 1.05f;
                this.cut = 0.42f;
                rise = 0.0015f;
                release = 0.1f;
                ring = 2.6f;
                this.lfoInc = lfo(5.6f);
                break;
            case 13: // Celesta: steel bars an octave up, a felt hammer, the 4th and 9.6th partials dying fast
                this.gain *= 0.95f;
                partials(hz * 2.0f, 4.0f, 9.6f);
                this.cut = 0.85f;
                rise = 0.001f;
                release = 0.35f;
                ring = 1.6f;
                break;
            case 14: // Vibes: aluminium bars (1 : 4 : 10), soft mallets, the motor's tremolo turning across the stereo
                partials(hz, 4.0f, 10.0f);
                this.cut = 0.7f;
                rise = 0.0022f;
                release = 0.55f;
                ring = 3.5f;
                this.lfoInc = lfo(5.2f);
                break;
            case 15: // Marimba: rosewood bars (1 : 4 : 9.9) over tubes, a thump; low notes ring longer
                this.gain *= 1.1f;
                partials(hz, 4.0f, 9.9f);
                this.cut = 0.55f;
                rise = 0.0008f;
                release = 0.12f;
                ring = Math.max(0.3f, Math.min(1.6f, 0.9f * (float) Math.sqrt(262.0f / hz)));
                break;
            case 16: // Kalimba: a thumb on a steel tine (1 : 5.9 : 15.4), a little buzz
                partials(hz, 5.9f, 15.4f);
                this.cut = 0.65f;
                rise = 0.0006f;
                release = 0.3f;
                ring = 0.9f;
                break;
            case 17: // Nylon Guitar: a plucked string (Karplus-Strong), a soft finger
            case 18: // Jazz Guitar: an archtop's darker, shorter string, a pick, a warm amp
                boolean nylon = patch == 17;
                java.util.Arrays.fill(this.line, 0.0f);
                this.lineAt = 0;
                this.string = 0.0f;
                float a = nylon ? 0.32f : 0.5f;
                this.lineG = 1.0f - a;
                this.lineLag = a / (1.0f - a);
                float t60 = (nylon ? 4.0f : 3.6f) * (float) Math.pow(110.0f / hz, 0.4f);
                this.lineLoss = (float) Math.pow(0.001f, 1.0f / (hz * t60));
                this.exciteLeft = Math.max(2, Math.round(this.sr / hz));
                this.exciteLength = this.exciteLeft;
                this.excite = 0.0f;
                this.exciteG = nylon ? 0.3f : 0.7f;
                this.pluckAt = nylon ? 0.3f : 0.16f;
                this.gain *= nylon ? 2.6f : 2.6f;
                this.cut = nylon ? 0.6f : 0.3f;
                rise = 0.0005f;
                release = nylon ? 0.09f : 0.07f;
                ring = 30.0f;
                break;
            case 19: // Choir: detuned saws through three formants ("ah" turning to "oo"), vibrato, breath
                this.gain *= 2.2f;
                this.tune = 1.004f;
                this.detune = 0.9962f;
                for (int b = 0; b < 3; b++) {
                    float f = Math.min(VOWEL[0][b], this.sr * 0.4f);
                    double g = Math.tan(Math.PI * f / this.sr);
                    float k = 1.0f / FORMANT_Q[b];
                    this.fa1[b] = (float) (1.0 / (1.0 + g * (g + k)));
                    this.fa2[b] = (float) (g * this.fa1[b]);
                    this.fa3[b] = (float) (g * this.fa2[b]);
                    this.fk[b] = k;
                }
                java.util.Arrays.fill(this.ic1, 0.0f);
                java.util.Arrays.fill(this.ic2, 0.0f);
                this.cut = 0.9f;
                rise = 0.28f;
                release = 0.55f;
                ring = 40.0f;
                this.lfoInc = lfo(5.0f);
                break;
            case 20: // Tape Flutes: a flute on tape: breath, a chiff, wow and flutter
                this.gain *= 0.6f;
                this.cut = 0.5f;
                rise = 0.06f;
                release = 0.2f;
                ring = 40.0f;
                this.lfoInc = lfo(0.55f);
                this.lfo2Inc = lfo(6.8f);
                break;
            case 21: // Poly Pad: pulse width swept slowly, a sub, the filter opening as it swells
                this.gain *= 0.9f;
                this.tune = 1.003f;
                this.cut = 0.11f;
                rise = 0.4f;
                release = 0.9f;
                ring = 40.0f;
                this.lfoInc = lfo(0.6f);
                break;
            default:
                rise = 0.004f;
                release = 0.123f;
                ring = 2.8f;
                break;
        }
        this.age = 0.0f;
        this.ageStep = 1.0f / (rise * this.sr);
        this.click = 1.0f;
        this.slow = 1.0f;
        this.fast = 1.0f;
        this.amp = 1.0f;
        this.decay = coef(ring, this.sr);
        this.tail = coef(release, this.sr);
        this.fall = coef(0.017f, this.sr);
        this.attack = coef(0.158f, this.sr);
        this.dec = coef(0.505f, this.sr);
    }

    /** An LFO's step in table units per frame. */
    private float lfo(float hz) {
        return hz * 4096.0f / this.sr;
    }

    /** Two partials over the fundamental (ratios of it), each left out above 0.45 of the sample rate. */
    private void partials(float hz, float second, float third) {
        this.tune = second;
        this.detune = third;
        this.w2 = hz * second < this.sr * 0.45f ? 1.0f : 0.0f;
        this.w3 = hz * third < this.sr * 0.45f ? 1.0f : 0.0f;
    }

    /** White noise in -1…1. */
    private float noise() {
        this.seed = this.seed * 1664525 + 1013904223;
        return (this.seed >> 8) * 1.1920929E-7f;
    }

    /** The plucked string: one frame of the loop, read a period back (less the loop filter's own lag). */
    private float pluck(float step) {
        float period = 4096.0f / step - this.lineLag;
        period = Math.max(2.0f, Math.min(LINE - 2.0f, period));
        float at = this.lineAt - period;
        if (at < 0.0f) {
            at += LINE;
        }
        int i0 = (int) at;
        float frac = at - i0;
        float y = this.line[i0 & (LINE - 1)];
        y += (this.line[(i0 + 1) & (LINE - 1)] - y) * frac;
        this.string += this.lineG * (y - this.string);
        float in = 0.0f;
        if (this.exciteLeft > 0) {
            // the string's shape when let go: a triangle with its corner where it was plucked (its harmonics fall as
            // 1/n², the body of the note), and a little of the finger or pick as noise
            this.exciteLeft--;
            // read from the point where the triangle crosses its mean, so the string starts from rest (no step, no click)
            float k = (this.exciteLength - this.exciteLeft) / (float) this.exciteLength + this.pluckAt * 0.5f;
            if (k >= 1.0f) {
                k -= 1.0f;
            }
            float shape = k < this.pluckAt ? k / this.pluckAt : (1.0f - k) / (1.0f - this.pluckAt);
            this.excite += this.exciteG * (noise() - this.excite);
            in = ((shape - 0.5f) * 1.6f + this.excite * 0.25f) * (0.5f + 0.5f * this.mod);
        }
        this.line[this.lineAt] = Desk.flush(this.string * this.lineLoss) + in;
        this.lineAt = (this.lineAt + 1) & (LINE - 1);
        return y;
    }

    /** One of the choir's formant band-passes (side 0 or 1), normalised to 1 at its centre. */
    private float formant(int band, int side, float x) {
        int i = side * 3 + band;
        float v3 = x - this.ic2[i];
        float v1 = this.fa1[band] * this.ic1[i] + this.fa2[band] * v3;
        float v2 = this.ic2[i] + this.fa2[band] * this.ic1[i] + this.fa3[band] * v3;
        this.ic1[i] = Desk.flush(2.0f * v1 - this.ic1[i]);
        this.ic2[i] = Desk.flush(2.0f * v2 - this.ic2[i]);
        return v1 * this.fk[band];
    }

    void off() {
        this.released = true;
        if (this.delay > 0) {
            this.amp = 0.0f;
        }
    }

    void render(float pitch, float spin, float body) {
        renderVoice(pitch, spin, body);
        if (this.resL != 0.0f || this.resR != 0.0f) {
            this.L += this.resL;
            this.R += this.resR;
            this.resL *= this.declick;
            this.resR *= this.declick;
            if (Math.abs(this.resL) + Math.abs(this.resR) < 1.0E-7f) {
                this.resR = 0.0f;
                this.resL = 0.0f;
            }
        }
    }

    private void renderVoice(float pitch, float spin, float body) {
        float left;
        float right;
        float mix;
        if (this.delay > 0) {
            this.delay--;
            this.R = 0.0f;
            this.L = 0.0f;
            return;
        }
        this.age = Math.min(1.0f, this.age + this.ageStep);
        this.amp *= this.released ? this.tail : this.decay;
        if (this.amp < 1.0e-3f && this.age >= 1.0f) {
            // 60 dB under its own peak (about 80 dB under full scale) it is gone: the voice is free again, so long
            // tails of pads and bells do not keep all 32 voices busy (a phone that falls behind crackles)
            this.amp = 0.0f;
        }
        this.fast *= this.attack;
        this.slow *= this.dec;
        this.click *= this.fall;
        this.scale += (this.scaleTo - this.scale) * 0.002f;
        float level = this.age * this.amp * this.gain * this.scale;
        float cutoff = this.cut;
        float step = this.inc * pitch;
        if (this.tape == null) {
            left = 0.0f;
            right = 0.0f;
        } else {
            int frame = (int) this.pos;
            int at = frame * 2;
            if (at + 3 >= this.tape.length) {
                this.amp = 0.0f;
                this.R = 0.0f;
                this.L = 0.0f;
                return;
            }
            if (this.tape.length - at < 12000) {
                level *= (this.tape.length - at) * 8.333333E-5f;
            }
            Dsp.sinc2(this.tape, frame, (float) (this.pos - frame), this.pair);
            float tapeLeft = this.pair[0] * 3.0517578E-5f;
            right = this.pair[1] * 3.0517578E-5f;
            this.pos += this.speed * pitch * (this.patch == 1 ? (0.0017f * spin) + 1.0f : 1.0f);
            if (this.patch == 6 || this.patch == 7) {
                float mono = (tapeLeft + right) * 0.5f;
                // the piano was recorded with a wide spaced pair: about half its width is kept, so it is open on
                // speakers and still whole on a phone's mono speaker (it had a left/right correlation of 0.12)
                float narrow = 0.45f + body * 0.2f;
                left = ((mono - tapeLeft) * narrow) + tapeLeft;
                right += narrow * (mono - right);
                if (this.patch == 7) {
                    cutoff += this.fast * 0.06f;
                    level *= (0.04f * spin) + 0.96f;
                    // the felt's thock: a soft, low knock as the hammer lands
                    this.hissLp += (noise() - this.hissLp) * 0.05f;
                    float thock = this.hissLp * this.click * 0.9f;
                    left += thock;
                    right += thock;
                } else {
                    // the grand's hammer: a short bright strike on top of the strings
                    float n = noise();
                    float strike = (n - this.hiss) * this.click * 0.012f * this.mod;
                    this.hiss = n;
                    left += strike;
                    right += strike;
                }
                if (this.isBass) {
                    this.phase += step;
                    if (this.phase >= 4096.0f) {
                        this.phase -= 4096.0f;
                    }
                    float bassNote = ((sin(this.phase) * 0.077f) + (sin(this.phase * 2.0f) * 0.053f) + (sin(this.phase * 3.0f) * 0.036f)) * body * ((this.slow * 0.72f) + 0.28f);
                    left += bassNote;
                    right += bassNote;
                }
            } else {
                left = tapeLeft;
            }
        }
        if (this.patch >= 12) {
            this.lfo += this.lfoInc;
            if (this.lfo >= 4096.0f) {
                this.lfo -= 4096.0f;
            }
            this.lfo2 += this.lfo2Inc;
            if (this.lfo2 >= 4096.0f) {
                this.lfo2 -= 4096.0f;
            }
            if (this.patch == 19) {
                // vibrato that grows in as the note is held
                step *= 1.0f + 0.0035f * sin(this.lfo) * Math.min(1.0f, this.age * 1.5f);
            } else if (this.patch == 20) {
                // tape: a slow wow and a quick flutter
                step *= 1.0f + 0.0022f * sin(this.lfo) + 0.0007f * sin(this.lfo2);
            }
        }
        if (this.patch != 6 && this.patch != 7) {
            this.phase += step;
            this.q += this.tune * step;
            this.r += this.detune * step;
            this.under += step * 0.5f;
            if (this.phase >= 4096.0f) {
                this.phase -= 4096.0f;
            }
            if (this.q >= 4096.0f) {
                this.q -= 4096.0f;
            }
            if (this.r >= 4096.0f) {
                this.r -= 4096.0f;
            }
            if (this.under >= 4096.0f) {
                this.under -= 4096.0f;
            }
            float ph = this.phase;
            switch (this.patch) {
                case -1:
                    left = ((0.93f - (0.178f * body)) * sin(ph)) + (((this.mod * 0.55f) + 0.45f) * ((((0.445f * body) + 0.185f + (this.fast * 0.103f)) * sin(this.q)) + (((0.275f * body) + 0.08f + (this.fast * 0.077f)) * sin(this.r)) + (body * ((sin(4.0f * ph) * 0.171f) + (sin(ph * 5.0f) * 0.075f)))));
                    right = left;
                    break;
                case 0:
                case 9:
                    float sine = this.tape == null ? 0.54f * sin(ph) : 0.0f;
                    float bell = (this.fast * 0.11f * this.mod * sin((ph * 3.0f) + (this.mod * 122.0f))) + (this.slow * 0.053f * sin(5.0f * ph));
                    float sub = this.octave * body * ((this.slow * 0.063f) + 0.126f) * sin(this.under);
                    float spread = (this.patch == 0 ? 0.118f : 0.068f) * spin;
                    if (this.patch != 0) {
                        float bright = (((1.0f - this.fast) * 0.29f) + 0.17f) * ((this.slow * 0.4f) + 0.6f);
                        float core = sine + sub + bell + (sin(ph) * 0.125f);
                        left = (left * 0.82f) + core + (((wave(this.saw, this.q) * 0.83f) + (wave(this.saw, this.r) * 0.23f)) * bright);
                        right = (right * 0.82f) + core + (bright * ((wave(this.saw, this.r) * 0.83f) + (wave(this.saw, this.q) * 0.23f)));
                        cutoff += 0.035f * spin;
                        break;
                    } else {
                        float beat = body * 0.08f;
                        left = (left + sine + sub + bell + (sin(this.q) * beat)) * (spread + 1.0f);
                        right = (right + sine + sub + bell + (beat * sin(this.r))) * (1.0f - spread);
                        break;
                    }
                case 1:
                    float fm = (((this.fast * 0.16f) + 0.3f) * sin((sin(2.0f * ph) * ((this.fast * 0.45f) + 0.14f) * 652.0f) + ph)) + (wave(this.saw, ph) * 0.133f) + (0.168f * body * this.octave * sin(this.under));
                    float mid = (left + right) * 0.5f * 0.38f;
                    float driveLeft = (left * 2.51f) + mid + fm + (wave(this.saw, this.q) * 0.18f);
                    float driveRight = (right * 2.51f) + mid + fm + (wave(this.saw, this.r) * 0.18f);
                    left = (1.28f * driveLeft) / ((Math.abs(driveLeft) * 0.53f) + 1.0f);
                    right = (1.28f * driveRight) / ((Math.abs(driveRight) * 0.53f) + 1.0f);
                    cutoff += (this.fast * 0.35f) + (0.034f * spin);
                    break;
                case 2:
                case 8:
                    float pad = (wave(this.saw, ph) * 0.39f) + (sin(ph) * 0.19f) + (0.193f * body * this.octave * sin(this.under));
                    float padQ = wave(this.saw, this.q);
                    float padR = wave(this.saw, this.r);
                    if (this.patch == 8) {
                        pad += wave(this.saw2, ph * 2.0f) * 0.14f;
                        cutoff += this.fast * 0.12f;
                    } else {
                        cutoff += (0.035f * spin) + ((1.0f - this.fast) * 0.061f);
                    }
                    right = pad + (padQ * 0.12f) + (padR * 0.52f);
                    left = (0.52f * padQ) + pad + (padR * 0.12f);
                    break;
                case 3:
                    float fmVoice = (sin(ph + (sin(this.q) * ((this.fast * 960.0f) + 143.0f + (this.slow * 164.0f)))) * 0.86f) + (0.266f * body * this.octave * sin(this.under));
                    left = fmVoice + (sin(this.r) * 0.22f);
                    right = fmVoice + (sin(this.r + 410.0f) * 0.22f);
                    break;
                case 4:
                    left = (sin(ph) * 0.73f) + (0.256f * body * this.octave * sin(this.under)) + (wave(this.saw, this.q) * 0.31f) + (this.fast * 0.23f * wave(this.saw2, this.r)) + (this.click * 0.37f * wave(this.saw3, ph * 3.0f));
                    cutoff = (this.fast * 0.57f) + 0.16f;
                    right = left;
                    break;
                case 12: {
                    float index = 0.45f + (1.5f * this.mod * this.fast) + (0.25f * this.slow);
                    float tone = sin(ph + (index * 651.9f * sin(ph)));
                    float bark = tone + (0.3f * this.mod * this.fast * tone * tone);
                    this.dc += (bark - this.dc) * 0.002f;
                    bark = Desk.soft(bark - this.dc, 0.5f);
                    float low = 0.15f * body * this.octave * sin(this.under);
                    float trem = 1.0f - 0.2f * (0.5f + 0.5f * sin(this.lfo));
                    float n = noise();
                    float air = (n - this.hiss) * this.click * 0.05f * this.mod;
                    this.hiss = n;
                    float wide = 0.07f * sin(this.lfo);
                    left = ((bark + low) * trem + air) * (1.0f + wide);
                    right = ((bark + low) * trem + air) * (1.0f - wide);
                    cutoff += this.fast * 0.25f;
                    break;
                }
                case 13: {
                    float n = noise();
                    float air = (n - this.hiss) * this.click * 0.035f;
                    this.hiss = n;
                    left = sin(ph * 2.0f) + (this.w2 * 0.22f * this.fast * sin(this.q)) + (this.w3 * 0.08f * this.click * sin(this.r)) + air;
                    right = left;
                    break;
                }
                case 14: {
                    float n = noise();
                    this.hissLp += (n - this.hissLp) * 0.3f;
                    float bars = sin(ph) + (this.w2 * 0.3f * this.slow * sin(this.q)) + (this.w3 * 0.08f * this.fast * sin(this.r)) + (this.hissLp * this.click * 0.03f);
                    float turn = sin(this.lfo);
                    float trem = 1.0f - 0.3f * (0.5f + 0.5f * turn);
                    left = bars * trem * (1.0f + 0.12f * turn);
                    right = bars * trem * (1.0f - 0.12f * turn);
                    break;
                }
                case 15: {
                    this.hissLp += (noise() - this.hissLp) * 0.08f;
                    left = sin(ph) + (this.w2 * 0.2f * this.fast * sin(this.q)) + (this.w3 * 0.06f * this.click * sin(this.r)) + (this.hissLp * this.click * 0.35f) + (0.12f * body * this.octave * sin(this.under));
                    right = left;
                    break;
                }
                case 16: {
                    float n = noise();
                    float air = (n - this.hiss) * this.click * 0.08f;
                    this.hiss = n;
                    float tine = sin(ph) + (this.w2 * 0.45f * this.fast * sin(this.q)) + (this.w3 * 0.14f * this.click * sin(this.r));
                    left = Desk.soft(tine * 1.2f, 0.45f) + air;
                    right = left;
                    break;
                }
                case 17:
                case 18: {
                    float s = pluck(step);
                    if (this.patch == 18) {
                        // the archtop's amp: warm, a little round
                        s = Desk.soft(s * 1.6f, 0.6f) * 0.8f;
                    }
                    left = s;
                    right = s;
                    break;
                }
                case 19: {
                    float voices = (wave(this.saw, ph) * 0.5f) + (wave(this.saw, this.q) * 0.35f) + (wave(this.saw, this.r) * 0.35f);
                    this.hissLp += (noise() - this.hissLp) * 0.4f;
                    float srcL = voices + this.hissLp * 0.05f;
                    float srcR = (wave(this.saw, ph) * 0.5f) + (wave(this.saw, this.r + 1365.0f) * 0.35f) + (wave(this.saw, this.q + 2730.0f) * 0.35f) + this.hissLp * 0.05f;
                    float outL = 0.0f;
                    float outR = 0.0f;
                    for (int b = 0; b < 3; b++) {
                        outL += formant(b, 0, srcL) * FORMANT_GAIN[b];
                        outR += formant(b, 1, srcR) * FORMANT_GAIN[b];
                    }
                    left = outL;
                    right = outR;
                    break;
                }
                case 20: {
                    float n = noise();
                    this.hissLp += (n - this.hissLp) * 0.25f;
                    float breath = (n - this.hissLp) * (0.03f + 0.05f * this.fast);
                    float chiff = this.hissLp * this.click * 0.4f;
                    float flute = sin(ph) + (0.12f * sin(ph * 2.0f)) + (0.04f * sin(ph * 3.0f));
                    left = flute + breath + chiff;
                    right = flute - breath + chiff;
                    break;
                }
                case 21: {
                    float width = (0.5f + 0.32f * sin(this.lfo)) * 4096.0f;
                    float pulseL = wave(this.saw, ph) - wave(this.saw, ph + width);
                    float pulseR = wave(this.saw, this.q) - wave(this.saw, this.q + 4096.0f - width);
                    float low = (0.3f + 0.15f * body) * this.octave * sin(this.under);
                    left = (pulseL * 0.42f) + low;
                    right = (pulseR * 0.42f) + low;
                    cutoff += 0.12f * (1.0f - this.slow);
                    break;
                }
                case 5:
                case 6:
                case 7:
                default:
                    float organ = (sin(ph) * 0.87f) + (0.245f * body * this.octave * sin(this.under)) + (sin(this.q) * 0.36f) + (sin(this.r) * 0.2f) + (sin(4.0f * ph) * 0.13f) + (sin(ph * 6.0f) * 0.065f);
                    float swirl = spin * 0.11f;
                    right = organ * (1.0f - swirl);
                    left = (swirl + 1.0f) * organ;
                    break;
                case 10:
                case 11:
                    float detunedA = wave(this.saw, this.q);
                    float detunedB = wave(this.saw, this.r);
                    float main = wave(this.saw, ph);
                    float pulse = main - wave(this.saw, ((((((this.drift * 0.14f) + 0.11f) + (0.062f * spin)) * 0.28f) + 0.44f) * 4096.0f) + ph);
                    float subTone = this.octave * body * ((sin(this.under) * 0.238f) + (wave(this.saw, this.under) * 0.056f));
                    if (this.patch == 10) {
                        mix = subTone + (main * 0.37f) + (pulse * 0.213f) + (this.fast * 0.1f * wave(this.saw2, ph * 2.0f));
                        cutoff += (this.fast * 0.3f * this.fast) + (this.slow * this.slow * 0.22f);
                    } else {
                        mix = subTone + (pulse * 0.255f) + (main * 0.34f) + (wave(this.saw2, ph * 2.0f) * 0.105f);
                        cutoff += ((1.0f - this.click) * 0.248f * this.fast) + (0.049f * spin);
                    }
                    float outLeft = (detunedA * 0.38f) + mix + (0.096f * detunedB);
                    right = mix + (detunedA * 0.096f) + (detunedB * 0.38f);
                    left = outLeft;
                    break;
            }
        }
        this.lowL += (left - this.lowL) * cutoff;
        this.lowR += cutoff * (right - this.lowR);
        this.L = this.lowL * level * (1.0f - this.pan);
        this.R = this.lowR * level * (this.pan + 1.0f);
    }
}
