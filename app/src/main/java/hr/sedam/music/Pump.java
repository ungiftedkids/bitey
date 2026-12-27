package hr.sedam.music;

/** Sidechain pump: each kick ducks the chords, then they swell back over most of a beat. */
final class Pump {
    static final float[] GAIN = new float[2401];
    float phase = 1.0f;
    float reduction;
    final float smooth;
    float strength;

    static {
        for (int i = 0; i < GAIN.length; i++) {
            GAIN[i] = (float) Math.pow(10.0d, (-i) / 2000.0d);
        }
    }

    Pump(int sr) {
        this.smooth = 1.0f - Voice.coef(0.00115f, sr);
    }

    void clear() {
        this.phase = 1.0f;
        this.strength = 0.0f;
    }

    float process(Beat beat, Drums drums, float step) {
        if (beat.drumOff() || beat.drumVol == 0 || beat.muted(0) || beat.gain[0] == 0) {
            clear();
        } else if (drums.kick > 0.0f) {
            this.phase = 0.0f;
            this.strength = drums.kick;
        }
        drums.kick = 0.0f;
        float x = Math.max(0.0f, Math.min(1.0f, (this.phase - 0.075f) / 0.745f));
        float target = this.reduction + (this.smooth * ((((this.strength * (1.0f - ((x * x) * (3.0f - (x * 2.0f))))) * beat.pump) * 0.24f) - this.reduction));
        if (this.phase < 1.0f) {
            this.phase += step;
        }
        this.reduction = target >= 1.0E-4f ? target : 0.0f;
        return GAIN[Math.min(2400, (int) ((target * 100.0f) + 0.5f))];
    }
}
