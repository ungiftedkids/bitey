package hr.sedam.music;

import java.util.Arrays;

/**
 * The drum part of a song: 8 pads x 16 steps x up to 4 pages (bars), pad levels and pitches, mutes, swing,
 * and the master settings (colour: 0 Clean, 1 Warm, 2 Dusty; amount, body, pump). comp, noise, wow, stages, heat and
 * bypass are the old 303 and Oven settings, still saved so a song keeps its shape, no longer used.
 */
final class Beat {
    int amount;
    int body;
    boolean bypass;
    int comp;
    int drumVol;
    int[] gain;
    int heat;
    int keyVol;
    int mode;
    int mute;
    int noise;
    int pages;
    int[] pitch;
    int pump;
    Sample[] samples;
    int soloOff;
    /** The rack's reverb and delay ({@link Rack#REVERBS}, {@link Rack#DELAYS}); -1 = the one that goes with the colour. */
    int reverb = -1;
    int delay = -1;
    int stages;
    int[] steps;
    int swing;
    int used;
    int wow;
    /** Warm converter: amount 0–100 and on/off (tap to compare); hot is the kit made on the worker (machine + warm). */
    int warm;
    boolean warmOn;
    Warm.Kit hot;
    /** Each pad's pan, decay, tone and sends to the rack (the pad settings). */
    Strips strips = new Strips(PAN, REV);
    static final String[] LABEL = {"Kick", "Snare", "Hat", "Open", "Clap", "Rim", "Shake", "Perc"};
    static final int[] GM = {36, 38, 42, 46, 39, 37, 82, 64};
    static final String[] KITS = {"Dust", "House", "Break", "Half-time", "Empty"};
    static final String[] COLORS = {"Clean", "Warm", "Dusty"};
    static final int[] DEFAULTS = {96, 87, 59, 48, 68, 64, 43, 69};
    static final int[] STRENGTH = {47, 94, 123};
    static final String[] BRUSH = {"Soft", "Normal", "Accent"};
    /** Where each pad sits (50 = centre) and how much of it goes to the reverb, until the player moves them. */
    /** Pans as on a mixed record: kick and snare in the middle, hats and open hat right, rim and shaker left. */
    static final int[] PAN = {50, 50, 66, 64, 44, 36, 30, 70};
    /** The pans of 0.9.11 to 0.9.13; a song still on them moves to the wider ones. */
    static final int[] OLD_PAN = {50, 50, 57, 60, 46, 42, 40, 58};
    static final int[] REV = {0, 30, 0, 12, 32, 26, 0, 22};

    Beat() {
        this.stages = 15;
        this.heat = 68;
        this.pages = 1;
        this.used = 1;
        this.comp = 69;
        this.noise = 11;
        this.wow = 36;
        this.steps = new int[512];
        this.gain = (int[]) DEFAULTS.clone();
        this.pitch = new int[8];
        this.samples = new Sample[8];
        this.mode = 1;
        this.amount = 66;
        this.body = 72;
        this.pump = 31;
        this.keyVol = 78;
        this.drumVol = 90;
        this.swing = 2;
        this.warm = 60;
        this.warmOn = true;
    }

    Beat(Beat beat) {
        this.stages = 15;
        this.heat = 68;
        this.pages = 1;
        this.used = 1;
        this.comp = 69;
        this.noise = 11;
        this.wow = 36;
        this.steps = new int[512];
        this.gain = (int[]) DEFAULTS.clone();
        this.pitch = new int[8];
        this.samples = new Sample[8];
        this.mode = 1;
        this.amount = 66;
        this.body = 72;
        this.pump = 31;
        this.keyVol = 78;
        this.drumVol = 90;
        this.swing = 2;
        this.stages = beat.stages;
        this.heat = beat.heat;
        this.bypass = beat.bypass;
        this.pages = beat.pages;
        this.used = beat.used;
        this.comp = beat.comp;
        this.noise = beat.noise;
        this.wow = beat.wow;
        this.steps = (int[]) beat.steps.clone();
        this.gain = (int[]) beat.gain.clone();
        this.pitch = (int[]) beat.pitch.clone();
        this.samples = (Sample[]) beat.samples.clone();
        this.mute = beat.mute;
        this.soloOff = beat.soloOff;
        this.reverb = beat.reverb;
        this.delay = beat.delay;
        this.mode = beat.mode;
        this.amount = beat.amount;
        this.body = beat.body;
        this.pump = beat.pump;
        this.keyVol = beat.keyVol;
        this.drumVol = beat.drumVol;
        this.swing = beat.swing;
        this.warm = beat.warm;
        this.warmOn = beat.warmOn;
        this.hot = beat.hot;
        this.strips = new Strips(beat.strips);
    }

    /**
     * The sound a pad plays: once the worker has it ready for this source, the drum machine's sound, warmed when
     * Warm is on; until then the source.
     */
    Sample sound(int pad) {
        Sample source = this.samples[pad];
        Warm.Kit kit = this.hot;
        if (source != null && kit != null && pad < kit.from.length && kit.from[pad] == source) {
            Sample ready = this.warmOn ? kit.to[pad] : kit.machine[pad];
            if (ready != null) {
                return ready;
            }
        }
        return source;
    }

    /** Which page plays in this bar: the pages that are switched on take turns. */
    static int page(int mask, int bar) {
        int skip = bar % Integer.bitCount(mask);
        while (true) {
            int left = skip - 1;
            if (skip <= 0) {
                return Integer.numberOfTrailingZeros(mask);
            }
            mask &= mask - 1;
            skip = left;
        }
    }

    static int switchPage(int pages, int used, int[] cells, int size, int page) {
        int bit = 1 << page;
        if (pages == bit) {
            return pages;
        }
        if ((used & bit) == 0) {
            System.arraycopy(cells, page(pages, page) * size, cells, page * size, size);
        }
        return pages ^ bit;
    }

    void toggle(int page) {
        this.pages = switchPage(this.pages, this.used, this.steps, 128, page);
        this.used |= this.pages;
    }

    int at(int bar, int pad, int step) {
        return this.steps[(page(this.pages, bar) * 128) + (pad * 16) + step];
    }

    /** The reverb in the rack now: the one picked, else the colour's. */
    int reverbMachine() {
        return this.reverb >= 0 && this.reverb < 3 ? this.reverb : Math.max(0, Math.min(2, this.mode));
    }

    int delayMachine() {
        return this.delay >= 0 && this.delay < 3 ? this.delay : Math.max(0, Math.min(2, this.mode));
    }

    boolean keyOff() {
        return (this.soloOff & 1) != 0;
    }

    boolean drumOff() {
        return (this.soloOff & 2) != 0;
    }

    boolean muted(int pad) {
        return ((1 << pad) & this.mute) != 0;
    }

    /** Start of a 16th step in ticks (120 per 16th); odd steps are pushed late by the swing. */
    int tick(int step) {
        return (step * 120) + ((step % 2) * this.swing * 10);
    }

    boolean hasNotes() {
        if (drumOff() || this.drumVol == 0) {
            return false;
        }
        for (int page = 0; page < 4; page++) {
            if ((this.pages & (1 << page)) != 0) {
                for (int pad = 0; pad < 8; pad++) {
                    if (!muted(pad) && this.gain[pad] > 0) {
                        for (int step = 0; step < 16; step++) {
                            if (this.steps[(page * 128) + (pad * 16) + step] > 0) {
                                return true;
                            }
                        }
                    }
                }
            }
        }
        return false;
    }

    void lane(int pad, String pattern) {
        for (int step = 0; step < 16; step++) {
            int level = pattern.charAt(step) - '0';
            this.steps[(16 * pad) + step] = level == 0 ? 0 : STRENGTH[level - 1];
        }
    }

    void groove(int style) {
        Arrays.fill(this.steps, 0);
        switch (style) {
            case 0:
                this.swing = 2;
                lane(0, "3000002000300020");
                lane(1, "0000300000013000");
                lane(2, "2010201020112010");
                lane(5, "0000000100000000");
                lane(6, "0010001000100010");
                break;
            case 1:
                this.swing = 1;
                lane(0, "3000300030003000");
                lane(4, "0000200000002000");
                lane(2, "1001100110011001");
                lane(3, "0020002000200020");
                lane(6, "0121012101210121");
                lane(7, "0000000100100000");
                break;
            case 2:
                this.swing = 1;
                lane(0, "3001002000300002");
                lane(1, "0000300102003010");
                lane(2, "2120202131202011");
                lane(3, "0000000000000020");
                lane(5, "0001000000010000");
                break;
            case 3:
                this.swing = 3;
                lane(0, "3000002000000200");
                lane(1, "0000000030000000");
                lane(2, "2010201120102011");
                lane(4, "0000000020000000");
                lane(7, "0001000000100000");
                break;
        }
    }

    void preset(int style) {
        Beat fresh = new Beat();
        fresh.groove(style);
        this.swing = fresh.swing;
        for (int page = 0; page < 4; page++) {
            if ((this.pages & (1 << page)) != 0) {
                System.arraycopy(fresh.steps, 0, this.steps, page * 128, 128);
            }
        }
    }

    int[] save(int[] state) {
        int[] out = Arrays.copyOf(state, 625);
        System.arraycopy(this.steps, 0, out, 33, 128);
        System.arraycopy(this.gain, 0, out, 161, 8);
        System.arraycopy(this.pitch, 0, out, 169, 8);
        out[177] = this.mute;
        out[178] = this.soloOff;
        out[179] = this.mode;
        out[180] = this.amount;
        out[181] = this.pump;
        out[182] = this.keyVol;
        out[183] = this.drumVol;
        out[184] = this.swing;
        out[185] = this.body;
        System.arraycopy(this.steps, 128, out, 186, 384);
        out[570] = this.pages;
        out[571] = this.used;
        out[572] = this.comp;
        out[573] = this.noise;
        out[574] = this.wow;
        return out;
    }

    void read(int[] state) {
        if (state.length < 185) {
            groove(0);
            return;
        }
        if (state.length >= 625) {
            System.arraycopy(state, 186, this.steps, 128, 384);
            this.pages = state[570] & 15;
            if (this.pages == 0) {
                this.pages = 1;
            }
            this.used = state[571] | this.pages;
            this.comp = state[572];
            this.noise = state[573];
            this.wow = state[574];
        }
        System.arraycopy(state, 33, this.steps, 0, 128);
        System.arraycopy(state, 161, this.gain, 0, 8);
        System.arraycopy(state, 169, this.pitch, 0, 8);
        this.mute = state[177];
        this.soloOff = state[178];
        this.mode = state[179];
        this.amount = state[180];
        this.pump = state[181];
        this.keyVol = state[182];
        this.drumVol = state[183];
        this.swing = state[184];
        this.body = state.length >= 186 ? Math.min(100, Math.max(0, state[185])) : 72;
    }
}
