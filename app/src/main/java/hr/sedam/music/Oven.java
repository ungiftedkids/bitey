package hr.sedam.music;

/**
 * The Oven (Pekara in 0.8), the heart of the Warm colour: per-channel transformer colour (warmth), tape saturation, a
 * bus compressor (squeeze) and stereo widening (spread), all at Warm's amount. The limiter is the desk's. The iron
 * runs at 2× ({@link Twice}).
 */
final class Oven {
    float L;
    float R;
    final Channel a;
    final float air;
    final float atk;
    final Channel b;
    final float bass;
    float blend;
    float comp;
    float detector;
    float gr;
    final float mid;
    float power;
    final float rel;
    float sideBass;
    final float sm;
    float tape;
    float tone;
    float width;
    final float widthK;
    float gain = 1.0f;

    private static class Channel {
        float dc;
        float high;
        float low;
        float mid;
        float out;
        private final Twice twice = new Twice();
        private final Twice clean = new Twice();

        private Channel() {
        }

        /** Transformer iron: smooth saturation (no kink at zero, so quiet sounds stay clean). */
        static float iron(float x) {
            return Desk.soft(x, 0.95f);
        }

        static final float BIAS = iron(0.048f);

        float color(float x, float lowK, float midK, float highK, float tone, float tape) {
            this.low += lowK * (x - this.low);
            this.mid += midK * (x - this.mid);
            this.high += highK * (x - this.high);
            float shaped = x + (tone * (((this.low * 0.39f) - (this.mid * 0.16f)) + ((x - this.high) * 0.19f)));
            float driven = ((0.86f * tape) + 1.0f) * shaped;
            // the iron at 2× (it used to be a crude half-sample average, which let most of the aliasing through), and
            // the clean side of the blend through the same trip so the two stay in phase; the rounder top is the
            // Master's Warm filter
            this.twice.up(driven);
            float smooth = this.twice.down(iron(this.twice.a + 0.048f) - BIAS, iron(this.twice.b + 0.048f) - BIAS);
            shaped = this.clean.dry(shaped);
            this.dc += (smooth - this.dc) * 0.0023f;
            this.out = shaped + (tape * (((smooth - this.dc) * (0.98f - (0.25f * tape))) - shaped));
            return this.out;
        }
    }

    Oven(int sr) {
        this.a = new Channel();
        this.b = new Channel();
        this.bass = Master.lp(135.0f, sr);
        this.mid = Master.lp(430.0f, sr);
        this.air = Master.lp(5600.0f, sr);
        this.widthK = Master.lp(180.0f, sr);
        this.atk = 1.0f - Voice.coef(0.012f, sr);
        this.rel = 1.0f - Voice.coef(0.16f, sr);
        this.sm = 1.0f - Voice.coef(0.006f, sr);
    }

    /** One frame; target 0–1 is how much Oven (Warm's amount), all four stages together. */
    void run(float target, float inL, float inR) {
        float over = 0.0f;
        this.blend += this.sm * (target - this.blend);
        if (this.blend < 1.0E-5f && target == 0.0f) {
            // bypassed, still through the same trip, so switching Warm on or off never jumps in phase
            this.L = this.a.clean.dry(inL);
            this.R = this.b.clean.dry(inR);
            this.gain = 1.0f;
            this.gr = 0.0f;
            return;
        }
        this.tone = this.blend;
        this.tape = this.blend;
        this.comp = this.blend;
        this.width = this.blend;
        float colL = this.a.color(inL, this.bass, this.mid, this.air, this.tone, this.tape);
        float colR = this.b.color(inR, this.bass, this.mid, this.air, this.tone, this.tape);
        float mid = (colL + colR) * 0.5f;
        float side = (colL - colR) * 0.5f;
        this.detector += this.bass * (mid - this.detector);
        float tight = mid - (this.detector * 0.51f);
        float energy = (tight * tight) + (side * side);
        this.power += (energy - this.power) * (energy > this.power ? 0.004f : 4.5E-4f);
        float excess = ((float) Math.sqrt(Math.max(0.0f, this.power))) - (0.245f - (this.comp * 0.15f));
        if (excess >= -0.04f) {
            if (excess > 0.04f) {
                over = excess;
            } else {
                float knee = excess + 0.04f;
                over = (knee * knee) / 0.16f;
            }
        }
        float want = 1.0f / (((this.comp * 4.85f) * over) + 1.0f);
        this.gain += (want - this.gain) * (want < this.gain ? this.atk : this.rel);
        this.gr = this.comp * (1.0f - this.gain);
        float makeup = ((this.comp * 0.395f) + 1.0f) * (1.0f - (this.comp * (1.0f - this.gain)));
        this.sideBass += this.widthK * (side - this.sideBass);
        float wide = side + (this.width * ((0.43f * side) - (this.sideBass * 1.08f)));
        float outL = (mid + wide) * makeup;
        float outR = makeup * (mid - wide);
        this.L = outL;
        this.R = outR;
    }
}
