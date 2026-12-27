package hr.sedam.music;

/**
 * Effects on the chords (the Keys effects dialog: Chorus on/off, their own Reverb and Delay, Tone, Bass), built the
 * way a mix is patched:
 * <ul>
 *   <li>Insert chain (the chords themselves): tone filter, a gentle drive, chorus (in the side), the "body" edge and
 *       width, then a slow level rider. Every saturator here runs at 2× ({@link Twice}) so it adds no aliasing.</li>
 *   <li>Send / return (time-based effects last, never through a drive or compressor): the chords' own {@link Rack}
 *       (Plate, Hall or Spring; Digital, Bucket or Tape at a dotted 8th), never the Master's, which is for Drums and
 *       Bitey. Its return is filtered 600 Hz–7 kHz (the "Abbey Road" reverb EQ: lower, the tails' 250–500 Hz were
 *       as loud as the dry chords) so the tails add space, not mud under the chords or fizz over them.</li>
 * </ul>
 * Modulated delays read with cubic (Hermite) interpolation.
 */
final class Space {
    float L;
    float R;
    float amount;
    float dcL;
    float dcR;
    float edgeL;
    float edgeR;
    float env;
    float hpL;
    float hpR;
    final float[] l;
    float lpL;
    float lpR;
    final float ms;
    int p;
    final float[] r;
    float tapLP;
    float chorus;
    float rev;
    float dly;
    float cut = 0.34f;
    float drive = 1.0f;
    private final Twice[] twice = {new Twice(), new Twice(), new Twice(), new Twice(), new Twice(), new Twice(), new Twice(), new Twice()};
    private final Desk.Biquad[] returns = new Desk.Biquad[4];
    /** The chords' own reverb and delay (the Master's rack is the drums' and Bitey's). */
    final Rack rack;
    /** Level of the return. */
    static final float RETURN = 1.9f;
    /** Sends at 100 %: the reverb and the delay, set so 46 % sounds as the old Room and Echo did. */
    static final float REV_SEND = 0.9f;
    static final float DLY_SEND = 0.87f;
    /** The spring's return is 6 dB under the plate's and hall's on chords; it is lifted this much. */
    static final float SPRING = 1.6f;

    Space(int sr) {
        this.ms = sr * 0.001f;
        this.l = new float[sr];
        this.r = new float[sr];
        this.rack = new Rack(sr);
        this.returns[0] = Desk.Biquad.highPass(600.0, 0.7, sr);
        this.returns[1] = Desk.Biquad.highPass(600.0, 0.7, sr);
        this.returns[2] = Desk.Biquad.lowPass(7000.0, 0.7, sr);
        this.returns[3] = Desk.Biquad.lowPass(7000.0, 0.7, sr);
    }

    /** soft(x) at 2×: the saturation's harmonics stay above the band instead of folding back. */
    private float soft2(int which, float x) {
        Twice t = this.twice[which];
        t.up(x);
        return t.down(soft(t.a), soft(t.b));
    }

    float tap(float[] ring, float back) {
        float at = this.p - back;
        if (at < 0.0f) {
            at += ring.length;
        }
        int index = (int) at;
        if (index >= ring.length) {
            index = 0;
        }
        int n = ring.length;
        int before = index == 0 ? n - 1 : index - 1;
        int next = index + 1 < n ? index + 1 : index + 1 - n;
        int after = next + 1 < n ? next + 1 : next + 1 - n;
        return Dsp.hermite(ring[before], ring[index], ring[next], ring[after], at - index);
    }

    /**
     * Smooth saturation (no kink at zero, so a quiet chord stays clean; the old x / (1 + 0.38 |x|) distorted even
     * the quietest notes in proportion to their level).
     */
    static float soft(float x) {
        return Desk.soft(x, 0.38f);
    }

    void process(float inL, float inR, float slowSin, float slowSin2, int echoFrames, Music music) {
        this.cut += ((((music.tone * 8.3E-5f) * music.tone) + 0.089f) - this.cut) * 0.0016f;
        // Chorus: wide, in the side (what the old Chorus effect did at the default amount)
        this.chorus += ((music.chorus ? 0.5f : 0.0f) - this.chorus) * 0.0016f;
        this.rev += ((music.rev * 0.01f * REV_SEND * (music.revMachine == 2 ? SPRING : 1.0f)) - this.rev) * 0.0016f;
        this.dly += ((music.dly * 0.01f * DLY_SEND) - this.dly) * 0.0016f;
        this.drive += (1.04f - this.drive) * 0.0016f;
        this.dcL += (inL - this.dcL) * 0.0024f;
        this.dcR += (inR - this.dcR) * 0.0024f;
        this.lpL += this.cut * ((inL - this.dcL) - this.lpL);
        this.lpR += this.cut * ((inR - this.dcR) - this.lpR);
        float dryL = soft2(0, this.lpL * this.drive);
        float dryR = soft2(1, this.lpR * this.drive);
        this.amount += ((music.beat.body * 0.01f) - this.amount) * 0.0016f;
        float chorusL = tap(this.l, ((2.7f * slowSin) + 16.1f) * this.ms);
        float chorusR = tap(this.r, ((3.1f * slowSin2) + 18.3f) * this.ms);
        this.l[this.p] = dryL;
        this.r[this.p] = dryR;
        int nextP = this.p + 1;
        this.p = nextP;
        if (nextP == this.l.length) {
            this.p = 0;
        }
        // the chorus lives mostly in the side (wide, and it cannot comb-filter the chords when played in mono),
        // with a little in the middle for movement: an insert, part of the chords' own sound
        float chorusMid = (chorusL + chorusR) * 0.5f - (dryL + dryR) * 0.5f;
        float chorusWide = (chorusR - chorusL) * 1.1f;
        float insL = dryL + (this.chorus * (chorusWide + chorusMid * 0.35f));
        float insR = dryR + (this.chorus * (chorusMid * 0.35f - chorusWide));
        // the sends: after the chorus, before the edge and the rider (a send never goes through the drive)
        this.rack.process(music.revMachine, music.dlyMachine, insL * this.rev, insR * this.rev, insL * this.dly, insR * this.dly, echoFrames);
        float retL = this.rack.L;
        float retR = this.rack.R;
        float chorusSide = chorusL - chorusR;
        this.tapLP += (chorusSide - this.tapLP) * 0.024f;
        // Body widens the chords a little (side only, so nothing changes in mono). It used to add the mono signal
        // times its own highs too: intermodulation that muddied every chord, now gone.
        float sideLift = this.amount * 0.292f * (chorusSide - this.tapLP);
        float sumL = insL + sideLift;
        float sumR = insR - sideLift;
        this.hpL += (sumL - this.hpL) * 0.115f;
        this.hpR += (sumR - this.hpR) * 0.115f;
        this.edgeL += ((sumL - this.hpL) - this.edgeL) * 0.47f;
        this.edgeR += ((sumR - this.hpR) - this.edgeR) * 0.47f;
        int model = Music.model(music.patch);
        float keep = model == 0 ? 0.97f : model == 1 ? 0.96f : 0.5f;
        float edgeGain = this.amount * keep;
        // the edge is saturated at 2×, so the chords it is added to take the same trip (same phase, no comb)
        float outL = this.twice[6].dry(sumL) + (soft2(2, this.edgeL * 1.34f) * edgeGain);
        float outR = this.twice[7].dry(sumR) + (edgeGain * soft2(3, this.edgeR * 1.34f));
        float level = Math.max(Math.abs(outL), Math.abs(outR));
        this.env += (level > this.env ? 0.008f : 1.34E-4f) * (level - this.env);
        float gain = 1.38f / ((Math.max(0.0f, this.env - 0.225f) * 1.4f) + 1.0f);
        this.L = soft2(4, outL * gain) + this.returns[2].run(this.returns[0].run(retL)) * RETURN;
        this.R = soft2(5, gain * outR) + this.returns[3].run(this.returns[1].run(retR)) * RETURN;
    }
}
