package hr.sedam.music;

/**
 * The master bus: chord and bass balance, the drum bus on the {@link Desk} (drums and Bitey), the mix's voice, the
 * colour (Clean; Warm = a rounder top and the {@link Oven}; Dusty = {@link Press}, darker, crackle, and a wow on the
 * chords and bass only, never on the drums, whose hits it would blur), then the desk's bus compressor and true-peak
 * limiter. Amount sets how much of the colour. The tape stage runs at 2× ({@link Twice}).
 */
final class Master {
    float L;
    float R;
    float body;
    private float crackle;
    private float dcL;
    private float dcR;
    private float depth;
    float drum;
    int ix;
    float keys;
    float layer;
    private float lp2L;
    private float lp2R;
    private float lpL;
    private float lpR;
    private final float makeupK;
    private final float ms;
    final Oven oven;
    float peak;
    private float preBass;
    final Press press;
    final Pump pump;
    final Desk desk;
    /** The outboard reverb and delay, fed by the pads' and bites' sends; the bites' channels; the delay time. */
    final Rack rack;
    Strips.Bank biteSends;
    int echo;
    /** The chords' own EQ: room for the bass and kick under them, less mud, more definition. */
    private final Desk.Biquad[][] chordEq = new Desk.Biquad[2][];
    private float sat;
    float sliceL;
    float sliceR;
    private float vinyl;
    private float warmth;
    private float dust;
    private final float[] bufL = new float[256];
    private final float[] bufR = new float[256];
    private final Twice twiceL = new Twice();
    private final Twice twiceR = new Twice();
    private float filter = 1.0f;
    int rand = 908173;
    boolean started = false;

    Master(int sr) {
        this.oven = new Oven(sr);
        this.ms = sr * 0.001f;
        this.pump = new Pump(sr);
        this.press = new Press(sr);
        this.desk = new Desk(sr);
        this.rack = new Rack(sr);
        for (int c = 0; c < 2; c++) {
            this.chordEq[c] = new Desk.Biquad[]{Desk.Biquad.highPass(110.0, 0.7, sr), Desk.Biquad.peak(250.0, 1.0, -1.0, sr),
                    Desk.Biquad.peak(2500.0, 0.8, 3.0, sr)};
        }
        this.makeupK = lp(160.0f, sr);
    }

    static float lp(float hz, int sr) {
        return 1.0f - ((float) Math.exp((hz * (-6.283185307179586d)) / sr));
    }

    /** Smooth soft clip to +-1 (for the bass harmonics): clean when quiet, round when loud. */
    static float squash(float x) {
        return Desk.soft(x, 1.0f) * 0.86f;
    }

    /** Tape-style saturation: drive pushes the level in and rounds the peaks off smoothly, never kinking. */
    static float tape(float x, float drive) {
        float boosted = x * ((0.95f * drive) + 1.0f);
        float a = 1.0f + 0.31f * drive;
        float k = 1.01f * drive * boosted;
        return boosted / (float) Math.sqrt(a * a + k * k);
    }

    /** tape(x, drive) at 2×. */
    private static float tape2(Twice t, float x, float drive) {
        t.up(x);
        return t.down(tape(t.a, drive), tape(t.b, drive));
    }

    void mix(Beat beat, float chordL, float chordR, float bassL, float bassR, Drums drums, float wobble, float spin, float beatsPerFrame) {
        // the colours: Clean (the desk alone); Warm (the Oven: transformer warmth, tape, squeeze, spread, and a
        // rounder top); Dusty (an old tape and record: darker, a wobble on the chords and bass, hiss and crackle;
        // the always-on 12-bit machines already give the grain, so no bare bit-crusher on top)
        int colour = Math.max(0, Math.min(2, beat.mode));
        float amount = colour == 0 ? 0.0f : beat.amount * 0.01f;
        float warm = colour == 1 ? amount : 0.0f;
        float dusty = colour == 2 ? amount : 0.0f;
        float glide = this.started ? 0.0022f : 1.0f;
        this.started = true;
        this.body += ((beat.body * 0.01f) - this.body) * glide;
        this.keys += ((beat.keyVol * 0.0102f) - this.keys) * glide;
        this.drum += ((beat.drumVol * 0.0105f) - this.drum) * glide;
        this.layer += (amount - this.layer) * glide;
        this.depth += ((0.12f * dusty) - this.depth) * glide;
        this.filter += ((1.0f - 0.31f * warm - 0.55f * dusty) - this.filter) * glide;
        this.sat += ((1.04f * dusty) - this.sat) * glide;
        this.vinyl += (dusty - this.vinyl) * glide;
        this.warmth += (warm - this.warmth) * glide;
        this.dust += (dusty - this.dust) * glide;
        // the chords make room: under 110 Hz is the bass and the kick's, the boxy 250 Hz comes down a little, the definition
        // around 2.5 kHz comes up, so on a small speaker they do not melt into the low end
        for (Desk.Biquad stage : this.chordEq[0]) {
            chordL = stage.run(chordL);
        }
        for (Desk.Biquad stage : this.chordEq[1]) {
            chordR = stage.run(chordR);
        }
        float duck = this.keys * this.pump.process(beat, drums, beatsPerFrame);
        float bassMid = (bassL + bassR) * 0.5f;
        this.preBass += this.makeupK * (bassMid - this.preBass);
        float bassGain = (this.body * 0.168f) + 1.065f;
        float bassBody = this.body * ((this.preBass * 0.122f) + (squash(bassMid * 4.9f) * 0.177f));
        // (Body no longer lifts the chords' 120-400 Hz: that fought their own EQ and was the mud)
        // the bass in the middle, as on every record (a stereo piano's bass spread the low end and thinned on mono)
        float mixL = (chordL + (bassGain * bassMid) + bassBody) * duck;
        float mixR = (chordR + (bassGain * bassMid) + bassBody) * duck;
        // Dusty's wow: on the chords and bass only (a wobble on the drums smears every hit), read with a cubic
        this.bufL[this.ix] = mixL;
        this.bufR[this.ix] = mixR;
        float delay = this.depth * this.ms * ((0.88f * wobble) + 1.2f + (0.23f * spin));
        int whole = (int) delay;
        int at = (this.ix - whole) & 255;
        float frac = delay - whole;
        this.ix = (this.ix + 1) & 255;
        float wowL = Dsp.hermite(this.bufL[(at + 1) & 255], this.bufL[at], this.bufL[(at - 1) & 255], this.bufL[(at - 2) & 255], frac);
        float wowR = Dsp.hermite(this.bufR[(at + 1) & 255], this.bufR[at], this.bufR[(at - 1) & 255], this.bufR[(at - 2) & 255], frac);
        this.desk.drums(drums.padL, drums.padR, this.drum, this.sliceL, this.sliceR, this.body);
        // the sends to the rack (pads at the drums' level, bites as they are) and its returns, last, beside the bus
        Strips.Bank pads = drums.bank;
        Strips.Bank bites = this.biteSends;
        float revL = pads.revL * this.drum + (bites == null ? 0.0f : bites.revL);
        float revR = pads.revR * this.drum + (bites == null ? 0.0f : bites.revR);
        float dlyL = pads.dlyL * this.drum + (bites == null ? 0.0f : bites.dlyL);
        float dlyR = pads.dlyR * this.drum + (bites == null ? 0.0f : bites.dlyR);
        this.rack.process(beat.reverbMachine(), beat.delayMachine(), revL, revR, dlyL, dlyR, this.echo > 0 ? this.echo : 0.375f * this.desk.sr);
        this.desk.voice(wowL + this.desk.L + this.rack.L, wowR + this.desk.R + this.rack.R);
        this.press.process(this.desk.voiceL, this.desk.voiceR, this.dust * 0.8f);
        float pressL = this.press.L;
        float pressR = this.press.R;
        this.dcL += (pressL - this.dcL) * 0.00196f;
        this.dcR += (pressR - this.dcR) * 0.00196f;
        this.lpL += this.filter * ((pressL - (this.layer * this.dcL)) - this.lpL);
        this.lpR += this.filter * ((pressR - (this.layer * this.dcR)) - this.lpR);
        this.lp2L += this.filter * (this.lpL - this.lp2L);
        this.lp2R += this.filter * (this.lpR - this.lp2R);
        float outL = this.lp2L;
        float outR = this.lp2R;
        float level = Math.max(Math.abs(outL), Math.abs(outR));
        this.peak += (level - this.peak) * (level > this.peak ? 0.0037f : 1.72E-4f);
        if (this.vinyl > 0.001f) {
            this.rand = (this.rand * 1664525) + 1013904223;
            float noise = this.rand / 2.1474836E9f;
            this.crackle = (this.crackle * 0.79f) + ((this.rand & 4095) == 91 ? 0.034f * noise : 0.0f);
            float dust = ((noise * 0.0018f) + this.crackle) * this.vinyl * Math.min(1.0f, this.peak * 20.0f);
            outL += dust;
            outR += dust;
        }
        // a fixed trim into the colour's tape stage (it used to ride the gain with the peak, a fourth compressor
        // before Oven, the bus comp and the limiter, pumping on every kick)
        float limit = 1.0f / (this.layer * 0.25f + 1.0f);
        this.oven.run(this.warmth, tape2(this.twiceL, outL * limit * 0.95f, this.sat), tape2(this.twiceR, outR * limit * 0.95f, this.sat));
        this.desk.master(this.oven.L, this.oven.R);
        this.L = this.desk.outL;
        this.R = this.desk.outR;
    }
}
