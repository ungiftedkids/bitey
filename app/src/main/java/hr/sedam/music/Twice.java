package hr.sedam.music;

/**
 * 2× oversampling for one channel of a saturator, so its new harmonics above 24 kHz do not fold back down as
 * aliasing (the rule for every nonlinear stage: at least 2×). A polyphase IIR half-band filter (two chains of
 * first-order allpass sections, elliptic design, 8 coefficients): passband flat to 20 kHz, images and aliases
 * more than 110 dB down. Use: {@link #up(float)}, shape {@link #a} and {@link #b} (the two samples at 96 kHz),
 * then {@link #down(float, float)}. No allocation on the audio thread. Written out section by section, with no
 * loop and no arrays (on a phone that runs it about twice as fast; the same arithmetic in the same order).
 */
final class Twice {
    /** Allpass coefficients: C0, C2, C4, C6 form the first path, C1, C3, C5, C7 the second (transition 0.06). */
    private static final float C0 = 0.0321556454f;
    private static final float C1 = 0.121315319f;
    private static final float C2 = 0.2491579081f;
    private static final float C3 = 0.3944572085f;
    private static final float C4 = 0.5404473759f;
    private static final float C5 = 0.6783496547f;
    private static final float C6 = 0.8074738479f;
    private static final float C7 = 0.9340219588f;

    private float ux0, uy0, dx0, dy0;
    private float ux1, uy1, dx1, dy1;
    private float ux2, uy2, dx2, dy2;
    private float ux3, uy3, dx3, dy3;
    private float ux4, uy4, dx4, dy4;
    private float ux5, uy5, dx5, dy5;
    private float ux6, uy6, dx6, dy6;
    private float ux7, uy7, dx7, dy7;
    /** The plain trip's own sections (see {@link #dry}). */
    private float px0, py0;
    private float px1, py1;
    private float px2, py2;
    private float px3, py3;
    private float px4, py4;
    private float px5, py5;
    private float px6, py6;
    private float px7, py7;
    /** The two samples at the double rate after {@link #up(float)}. */
    float a;
    float b;

    /** One sample in, two out (in a, b). */
    void up(float in) {
        float o;
        float v = in;
        o = (v - uy0) * C0 + ux0;
        ux0 = v;
        uy0 = o;
        v = o;
        o = (v - uy2) * C2 + ux2;
        ux2 = v;
        uy2 = o;
        v = o;
        o = (v - uy4) * C4 + ux4;
        ux4 = v;
        uy4 = o;
        v = o;
        o = (v - uy6) * C6 + ux6;
        ux6 = v;
        uy6 = o;
        v = o;
        this.a = v;
        v = in;
        o = (v - uy1) * C1 + ux1;
        ux1 = v;
        uy1 = o;
        v = o;
        o = (v - uy3) * C3 + ux3;
        ux3 = v;
        uy3 = o;
        v = o;
        o = (v - uy5) * C5 + ux5;
        ux5 = v;
        uy5 = o;
        v = o;
        o = (v - uy7) * C7 + ux7;
        ux7 = v;
        uy7 = o;
        v = o;
        this.b = v;
    }

    /**
     * The clean side of a parallel blend: the same trip up and down with no shaping, so it keeps exactly the phase of
     * the shaped side. Mixing a shaped 2× path with a plain dry signal would comb-filter the top.
     */
    float pass(float in) {
        up(in);
        return down(this.a, this.b);
    }

    /**
     * The same as {@link #pass} at half the cost, for an instance that never shapes: up then down with nothing
     * between is one path after the other at the plain rate (they commute), so eight sections instead of sixteen.
     * Equal to pass to the last bits of a float.
     */
    float dry(float in) {
        float o;
        float v = in;
        o = (v - py0) * C0 + px0;
        px0 = v;
        py0 = o;
        v = o;
        o = (v - py2) * C2 + px2;
        px2 = v;
        py2 = o;
        v = o;
        o = (v - py4) * C4 + px4;
        px4 = v;
        py4 = o;
        v = o;
        o = (v - py6) * C6 + px6;
        px6 = v;
        py6 = o;
        v = o;
        o = (v - py1) * C1 + px1;
        px1 = v;
        py1 = o;
        v = o;
        o = (v - py3) * C3 + px3;
        px3 = v;
        py3 = o;
        v = o;
        o = (v - py5) * C5 + px5;
        px5 = v;
        py5 = o;
        v = o;
        o = (v - py7) * C7 + px7;
        px7 = v;
        py7 = o;
        v = o;
        if (Math.abs(v) < 1.0e-20f && Math.abs(in) < 1.0e-20f) {
            px0 = px1 = px2 = px3 = px4 = px5 = px6 = px7 = 0.0f;
            py0 = py1 = py2 = py3 = py4 = py5 = py6 = py7 = 0.0f;
            v = 0.0f;
        }
        return v;
    }

    /** Back to silence (all states zero). */
    void clear() {
        ux0 = ux1 = ux2 = ux3 = ux4 = ux5 = ux6 = ux7 = 0.0f;
        uy0 = uy1 = uy2 = uy3 = uy4 = uy5 = uy6 = uy7 = 0.0f;
        dx0 = dx1 = dx2 = dx3 = dx4 = dx5 = dx6 = dx7 = 0.0f;
        dy0 = dy1 = dy2 = dy3 = dy4 = dy5 = dy6 = dy7 = 0.0f;
    }

    /** Two samples at the double rate in, one out. */
    float down(float first, float second) {
        float o;
        float v = second;
        o = (v - dy0) * C0 + dx0;
        dx0 = v;
        dy0 = o;
        v = o;
        o = (v - dy2) * C2 + dx2;
        dx2 = v;
        dy2 = o;
        v = o;
        o = (v - dy4) * C4 + dx4;
        dx4 = v;
        dy4 = o;
        v = o;
        o = (v - dy6) * C6 + dx6;
        dx6 = v;
        dy6 = o;
        v = o;
        float w = first;
        o = (w - dy1) * C1 + dx1;
        dx1 = w;
        dy1 = o;
        w = o;
        o = (w - dy3) * C3 + dx3;
        dx3 = w;
        dy3 = o;
        w = o;
        o = (w - dy5) * C5 + dx5;
        dx5 = w;
        dy5 = o;
        w = o;
        o = (w - dy7) * C7 + dx7;
        dx7 = w;
        dy7 = o;
        w = o;
        float out = 0.5f * (v + w);
        // flush denormals in the recursive state when the signal dies away
        if (Math.abs(out) < 1.0e-20f && Math.abs(first) < 1.0e-20f) {
            clear();
            out = 0.0f;
        }
        return out;
    }
}
