package hr.sedam.music;

/**
 * The tape machine inside Dusty (the "303" colour of 0.8): a level-dependent compressor, tape saturation (at 2×,
 * {@link Twice}), hiss and crackle. Its wow is gone: it ran on the whole mix and smeared the drums; Dusty's one wow is
 * now on the chords and bass only ({@link Master}).
 */
final class Press {
    float L;
    float R;
    private final Channel a;
    private float amount;
    private final float attack;
    private final Channel b;
    private float compression;
    private float crackle;
    private float env;
    private final float fastRel;
    float gr;
    private final float hp;
    private final float ms;
    private float noiseL;
    private float noiseR;
    private float power;
    private final float rel;
    private final float rmsK;
    private final float treble;
    private float wear;
    private int seed = 21851;
    private float gain = 1.0f;

    Press(int sr) {
        this.a = new Channel();
        this.b = new Channel();
        this.ms = sr * 0.001f;
        this.hp = Master.lp(25.0f, sr);
        this.treble = Master.lp(9600.0f, sr);
        this.attack = Master.lp(32.0f, sr);
        this.rel = Master.lp(1.05f, sr);
        this.fastRel = Master.lp(4.5f, sr);
        this.rmsK = Master.lp(12.0f, sr);
    }

    private static class Channel {
        float dc;
        float low;
        float post;
        float postDc;

        private Channel() {
        }

        static final float BIAS = Desk.soft(0.097f, 0.95f);

        /** Biased smooth saturation (even and odd harmonics, no kink at zero). */
        static float shaper(float x) {
            return Desk.soft(x + 0.097f, 0.95f) - BIAS;
        }

        private final Twice twice = new Twice();
        /** The dry side of the blend, through the same trip as the shaper (same phase). */
        final Twice clean = new Twice();
        private float last;

        float color(float x, float dcK, float lowK, float drive) {
            this.dc += (x - this.dc) * dcK;
            this.low += ((x - this.dc) - this.low) * lowK;
            float shaped = (this.low + (((x - this.dc) - this.low) * 0.19f)) * drive;
            this.twice.up(shaped);
            float full = this.twice.down(shaper(this.twice.a), shaper(this.twice.b));
            // the same gentle top rounding as before (it used to be the crude half-sample "oversampling")
            float smooth = (this.last + full) * 0.5f;
            this.last = full;
            this.post += lowK * (smooth - this.post);
            this.postDc += dcK * (this.post - this.postDc);
            return this.post - this.postDc;
        }
    }

    private float random() {
        this.seed = (this.seed * 1664525) + 1013904223;
        return this.seed / 2.1474836E9f;
    }

    /** One frame; target 0–1 is how much tape machine (part of Dusty), with a gentle squeeze and a little hiss. */
    void process(float inL, float inR, float target) {
        float glide = 0.125f / this.ms;
        this.amount += (target - this.amount) * glide;
        this.compression += (0.55f - this.compression) * glide;
        this.wear += (0.14f - this.wear) * glide;
        if (this.amount < 5.0E-5f && target == 0.0f) {
            // bypassed, still through the same trip, so switching Dusty on or off never jumps in phase
            this.L = this.a.clean.dry(inL);
            this.R = this.b.clean.dry(inR);
            this.gr = 0.0f;
            return;
        }
        float noise = random();
        float tapeL = inL;
        float tapeR = inR;
        float level = Math.max(Math.abs(tapeL), Math.abs(tapeR));
        this.power += this.rmsK * ((((tapeL * tapeL) + (tapeR * tapeR)) * 0.5f) - this.power);
        this.env += (level - this.env) * (level > this.env ? this.attack : this.fastRel);
        float detect = (this.env * 0.54f) + (((float) Math.sqrt(Math.max(0.0f, this.power))) * 0.67f);
        float depth = this.compression * this.amount;
        float over = detect - (0.34f - (0.257f * depth));
        if (over < -0.034f) {
            over = 0.0f;
        } else if (over <= 0.034f) {
            float knee = over + 0.034f;
            over = (knee * knee) / 0.136f;
        }
        float want = 1.0f / (((over * depth) * ((5.8f * depth) + 2.0f)) + 1.0f);
        this.gain += (want - this.gain) * (want < this.gain ? this.attack : this.rel + ((this.fastRel - this.rel) * this.gain * this.gain));
        this.gr = 1.0f - this.gain;
        float drive = ((0.85f * depth) + 1.34f) * this.gain;
        float trim = (depth * 0.13f) + 0.89f;
        float colL = this.a.color(tapeL, this.hp, this.treble, drive) * trim;
        float colR = this.b.color(tapeR, this.hp, this.treble, drive) * trim;
        float noise2 = random();
        this.noiseL += (noise - this.noiseL) * 0.42f;
        this.noiseR += (noise2 - this.noiseR) * 0.42f;
        this.crackle = (this.crackle * 0.73f) + (Math.abs(noise2) > 0.9994f ? 0.069f * noise : 0.0f);
        float dust = this.wear * this.wear * Math.min(1.0f, this.env * 46.0f);
        inL = this.a.clean.dry(inL);
        inR = this.b.clean.dry(inR);
        this.L = inL + (this.amount * ((colL - inL) + (((this.noiseL * 0.016f) + this.crackle) * dust)));
        this.R = inR + (this.amount * ((colR - inR) + (dust * ((this.noiseR * 0.016f) + (this.crackle * 0.83f)))));
    }
}
