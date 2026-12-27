package hr.sedam.music;

import java.util.Arrays;
import java.util.Locale;

/**
 * A song as the engine sees it: key, mode, octave, tempo, sound (patch, style, fx), the four chord slots A–D,
 * the chord pattern (grid), the drums (beat) and Bitey (bites). The UI edits one copy and hands the engine a
 * fresh snapshot ({@link #ready}) after every change.
 */
final class Music {
    static final int BAR = 1920;
    int bass;
    Beat beat;
    Bites bites;
    int bpm;
    int division;
    int fx;
    int gate;
    int[] grid;
    int key;
    int live;
    int mix;
    int mode;
    int oct;
    int pages;
    int patch;
    Plan plan;
    boolean run;
    int[] seq;
    int style;
    int swing;
    int tone;
    /** The Keys' own effects: chorus on/off, reverb and delay sends (0-100) and their machines (Rack.REVERBS, DELAYS). */
    boolean chorus;
    int rev = 46;
    int dly;
    int revMachine = 1;
    int dlyMachine = 2;
    int trigger;
    int used;
    /** The song bounced so far (never null), and the part Play starts it from (-1: only the loop). */
    Tape tape = Tape.EMPTY;
    int part = -1;
    /** Counts every start of the song, so a new start from another part restarts the engine. */
    int cue;
    static final String[] N = {"C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"};
    static final String[] MODE = {"Minor", "Major", "Dorian", "Mixolydian", "Harm. minor"};
    static final int[][] S = {new int[]{0, 2, 3, 5, 7, 8, 10}, new int[]{0, 2, 4, 5, 7, 9, 11}, new int[]{0, 2, 3, 5, 7, 9, 10}, new int[]{0, 2, 4, 5, 7, 9, 10}, new int[]{0, 2, 3, 5, 7, 8, 11}};
    /**
     * The Keys' 22 instruments in four families (the Sound menu's columns): Keys, Mallets &amp; plucks, Pads &amp;
     * strings, Synths. Each plays through one of {@link Voice}'s models, {@link #MODEL}.
     */
    static final String[] PATCH = {"Grand", "Felt Piano", "Velvet EP", "Reed EP", "Organ", "Celesta",
            "Vibes", "Marimba", "Kalimba", "Nylon Guitar", "Jazz Guitar", "Soft Pluck",
            "Strings", "Choir", "Tape Flutes", "Poly Pad", "Night Pad",
            "Glass FM", "Brass", "Dub Stab", "Night Bus", "Lo-fi Keys"};
    static final String[] FAMILY = {"KEYS", "MALLETS & PLUCKS", "PADS & STRINGS", "SYNTHS"};
    /** The first instrument of each family, and the end. */
    static final int[] FAMILY_START = {0, 6, 12, 17, 22};
    /** The ten instruments new in 0.9.19 (marked NEW in the menu). */
    static final boolean[] NEW = {false, false, false, true, false, true, true, true, true, true, true, false,
            false, true, true, true, false, false, false, false, false, false};
    /** Instrument → Voice model (0-11 are the twelve sounds of 0.9.18 under their old numbers, 12-21 the new ones). */
    static final int[] MODEL = {6, 7, 0, 12, 5, 13, 14, 15, 16, 17, 18, 4, 8, 19, 20, 21, 2, 3, 11, 10, 9, 1};
    /** A song saved before 0.9.19: its sound number → the same sound now. */
    static final int[] OLD_PATCH = {2, 21, 16, 17, 11, 4, 0, 1, 12, 20, 19, 18};
    /** Marker (state[809]): the sound is numbered as in {@link #PATCH}. */
    static final int PATCHES = 1;

    static int model(int patch) {
        return MODEL[Math.max(0, Math.min(MODEL.length - 1, patch))];
    }
    static final String[] STYLE = {"Chord", "Strum", "Arp ↑", "Arp ↕", "Pulse"};
    /** Saved-state marker (index 702): 1 = the three master colours and four chord effects of 0.9.9. */
    static final int PRESETS = 1;
    /** Marker of the saved channel settings (state[799]). */
    static final int CHANNELS = 1;
    /** Marker of the saved rack choice (state[802]): reverb + 1 at 800, delay + 1 at 801 (0 = the colour's). */
    static final int RACK = 1;
    /** Marker of the Keys' own effects (state[808]): chorus, reverb, delay, their machines at 803-807. */
    static final int KEYFX = 1;
    static final String[] FX = {"Dry", "Room", "Echo", "Chorus"};
    static final int[] DEMO = {4, 53, 23, 60};
    static final int[][] GROOVES = {new int[]{1, 0, 0, 0, 2, 0, 0, 0, 3, 0, 0, 0, 4, 0, 0, 0}, new int[]{1, 0, 0, 2, 0, 0, 1, 0, 3, 0, 0, 4, 0, 0, 3, 0}, new int[]{0, 0, 1, 0, 0, 0, 2, 0, 0, 0, 3, 0, 0, 0, 4, 0}, new int[]{1, 0, 1, 2, 0, 2, 0, 1, 3, 0, 3, 4, 0, 4, 0, 4}};
    static final int[] PULSES = {0, 360, 720, 960, 1320, 1680};

    boolean sequence() {
        return this.run && this.live < 0;
    }

    int unit() {
        return 480 >> this.division;
    }

    int count() {
        return Integer.bitCount(this.pages) * 16;
    }

    int chordTicks() {
        return unit() * count();
    }

    int keyIndex(int step) {
        return (Beat.page(this.pages, step / 16) * 16) + (step % 16);
    }

    void toggle(int page) {
        this.pages = Beat.switchPage(this.pages, this.used, this.grid, 16, page);
        this.used |= this.pages;
    }

    static int common(int a, int b) {
        if (a == 0) {
            return b;
        }
        if (b == 0) {
            return a;
        }
        int multiple = a;
        while (multiple % b != 0) {
            multiple += a;
        }
        return multiple;
    }

    int total() {
        int chords = chordTicks();
        int drums = Integer.bitCount(this.beat.pages) * 1920;
        int keys = keyNotes() ? chords : 0;
        if (!this.beat.hasNotes()) {
            drums = 0;
        }
        int length = common(keys, drums);
        if (this.bites.notes()) {
            length = common(length, Integer.bitCount(this.bites.pages) * 1920);
        }
        return length == 0 ? chords : length;
    }

    int pos(int step) {
        return (unit() * step) + (step % 2 == 1 ? (unit() * this.swing) / 12 : 0);
    }

    int frames(int sr) {
        return (int) Math.round((total() * sr) / (this.bpm * 8.0d));
    }

    void groove(int style) {
        for (int page = 0; page < 4; page++) {
            if ((this.pages & (1 << page)) != 0) {
                System.arraycopy(GROOVES[style], 0, this.grid, page * 16, 16);
            }
        }
        this.division = new int[]{0, 2, 2, 1}[style];
        this.gate = new int[]{0, 1, 1, 2}[style];
        this.swing = new int[]{0, 2, 0, 3}[style];
    }

    int[] save() {
        int[] state = this.beat.save(new int[]{this.key, this.mode, this.oct, this.bpm, this.patch, this.style, this.fx, this.seq[0], this.seq[1], this.seq[2], this.seq[3], this.division, this.gate, this.swing, this.tone, this.mix, this.bass});
        System.arraycopy(this.grid, 0, state, 17, 16);
        System.arraycopy(this.grid, 16, state, 575, 48);
        state[623] = this.pages;
        state[624] = this.used;
        int[] out = Arrays.copyOf(this.bites.save(state, this.beat), 810);
        out[700] = this.beat.warm;
        out[701] = this.beat.warmOn ? 1 : 0;
        out[702] = PRESETS;
        // 0.9.11: the channels: the pads' pan, decay, tone and sends (703-742), the bites' level, pitch and the same
        // (743-798), and their marker
        this.beat.strips.save(out, 703);
        this.bites.saveChannels(out, 743);
        out[799] = CHANNELS;
        // 0.9.13: the rack's reverb and delay, picked in the Master dialog
        out[800] = this.beat.reverb + 1;
        out[801] = this.beat.delay + 1;
        out[802] = RACK;
        // 0.9.18: the Keys' own effects
        out[803] = this.chorus ? 1 : 0;
        out[804] = this.rev;
        out[805] = this.dly;
        out[806] = this.revMachine;
        out[807] = this.dlyMachine;
        out[808] = KEYFX;
        // 0.9.19: 22 instruments, numbered by family
        out[809] = PATCHES;
        return out;
    }

    static Music from(int[] state) {
        Music music = new Music();
        music.key = state[0];
        music.mode = state[1];
        music.oct = state[2];
        music.bpm = state[3];
        music.patch = state[4];
        music.style = state[5];
        music.fx = state[6];
        System.arraycopy(state, 7, music.seq, 0, 4);
        if (state.length >= 33) {
            music.division = state[11];
            music.gate = state[12];
            music.swing = state[13];
            music.tone = state[14];
            music.mix = state[15];
            music.bass = state[16];
            System.arraycopy(state, 17, music.grid, 0, 16);
        }
        if (state.length >= 625) {
            System.arraycopy(state, 575, music.grid, 16, 48);
            music.pages = state[623] & 15;
            if (music.pages == 0) {
                music.pages = 1;
            }
            music.used = state[624] | music.pages;
        }
        music.beat.read(state);
        music.bites.read(state, music.beat);
        if (state.length >= 702) {
            music.beat.warm = Math.max(0, Math.min(100, state[700]));
            music.beat.warmOn = state[701] != 0;
        }
        if (state.length < 703 || state[702] != PRESETS) {
            // saved before 0.9.9: seven master colours and six chord effects, folded into the three and four left
            int colour = music.beat.mode;
            music.beat.mode = colour == 0 ? 0 : (colour == 2 || colour == 4 || colour == 5) ? 2 : 1;
            if (colour == 6 && state.length >= 698) {
                music.beat.amount = Math.max(0, Math.min(100, state[697]));
            }
            music.fx = new int[]{0, 1, 2, 2, 1, 3}[Math.max(0, Math.min(5, music.fx))];
        }
        if (state.length >= 800 && state[799] == CHANNELS) {
            music.beat.strips.read(state, 703);
            // 0.9.14: the kit is panned wider; a pad still on the old default moves to the new one
            for (int pad = 0; pad < 8; pad++) {
                if (music.beat.strips.pan[pad] == Beat.OLD_PAN[pad]) {
                    music.beat.strips.pan[pad] = Beat.PAN[pad];
                }
            }
            music.bites.readChannels(state, 743);
        }
        if (state.length >= 803 && state[802] == RACK) {
            music.beat.reverb = Math.max(-1, Math.min(2, state[800] - 1));
            music.beat.delay = Math.max(-1, Math.min(2, state[801] - 1));
        }
        music.beat.mode = Math.max(0, Math.min(Beat.COLORS.length - 1, music.beat.mode));
        music.fx = Math.max(0, Math.min(FX.length - 1, music.fx));
        if (state.length >= 809 && state[808] == KEYFX) {
            music.chorus = state[803] != 0;
            music.rev = Math.max(0, Math.min(100, state[804]));
            music.dly = Math.max(0, Math.min(100, state[805]));
            music.revMachine = Math.max(0, Math.min(2, state[806]));
            music.dlyMachine = Math.max(0, Math.min(2, state[807]));
        } else {
            music.effectsFrom(music.fx, music.mix);
        }
        if (state.length >= 810 && state[809] == PATCHES) {
            music.patch = Math.max(0, Math.min(PATCH.length - 1, music.patch));
        } else {
            music.patch = OLD_PATCH[Math.max(0, Math.min(OLD_PATCH.length - 1, music.patch))];
        }
        return music;
    }

    /**
     * Before 0.9.18 the Keys had one effect (Dry, Room, Echo, Chorus) and its amount: Room is the reverb (a hall),
     * Echo the tape delay with a little room, Chorus the chorus with a little room, Dry nothing.
     */
    void effectsFrom(int fx, int mix) {
        mix = Math.max(0, Math.min(100, mix));
        this.chorus = fx == 3;
        this.rev = fx == 1 ? mix : fx == 2 ? mix / 3 : fx == 3 ? mix / 4 : 0;
        this.dly = fx == 2 ? mix : 0;
        this.revMachine = 1;
        this.dlyMachine = 2;
    }

    /** What the Keys' effects are, in a word or two (the Keys screen's Effect knob). */
    String effectName() {
        String name = this.chorus ? "Chorus" : "";
        if (this.rev > 0) {
            name += (name.isEmpty() ? "" : " · ") + Rack.REVERBS[this.revMachine];
        }
        if (this.dly > 0) {
            name += (name.isEmpty() ? "" : " · ") + Rack.DELAYS[this.dlyMachine];
        }
        return name.isEmpty() ? "Dry" : name;
    }

    Music ready() {
        this.plan = new Plan(this);
        return this;
    }

    boolean keyNotes() {
        if (this.beat.keyOff() || this.beat.keyVol == 0) {
            return false;
        }
        for (int step = 0; step < count(); step++) {
            int cell = this.grid[keyIndex(step)];
            if (cell > 0 && cell < 5) {
                return true;
            }
        }
        return false;
    }

    boolean hasNotes() {
        return this.beat.hasNotes() || keyNotes() || this.bites.notes();
    }

    Music() {
        this.key = 9;
        this.mode = 0;
        this.oct = 0;
        this.bpm = 90;
        this.patch = 2;
        this.style = 0;
        this.fx = 1;
        this.seq = (int[]) DEMO.clone();
        this.grid = new int[64];
        this.pages = 1;
        this.used = 1;
        this.division = 0;
        this.gate = 0;
        this.swing = 0;
        this.tone = 60;
        this.mix = 46;
        this.bass = 75;
        this.beat = new Beat();
        this.bites = new Bites();
        this.live = -1;
        this.trigger = 0;
        this.run = false;
        System.arraycopy(GROOVES[0], 0, this.grid, 0, 16);
    }

    Music(Music music) {
        this.key = 9;
        this.mode = 0;
        this.oct = 0;
        this.bpm = 90;
        this.patch = 2;
        this.style = 0;
        this.fx = 1;
        this.seq = (int[]) DEMO.clone();
        this.grid = new int[64];
        this.pages = 1;
        this.used = 1;
        this.division = 0;
        this.gate = 0;
        this.swing = 0;
        this.tone = 60;
        this.mix = 46;
        this.bass = 75;
        this.beat = new Beat();
        this.bites = new Bites();
        this.live = -1;
        this.trigger = 0;
        this.run = false;
        this.pages = music.pages;
        this.used = music.used;
        this.bites = new Bites(music.bites);
        this.beat = new Beat(music.beat);
        this.key = music.key;
        this.mode = music.mode;
        this.oct = music.oct;
        this.bpm = music.bpm;
        this.patch = music.patch;
        this.style = music.style;
        this.fx = music.fx;
        this.seq = (int[]) music.seq.clone();
        this.grid = (int[]) music.grid.clone();
        this.division = music.division;
        this.gate = music.gate;
        this.swing = music.swing;
        this.tone = music.tone;
        this.mix = music.mix;
        this.bass = music.bass;
        this.chorus = music.chorus;
        this.rev = music.rev;
        this.dly = music.dly;
        this.revMachine = music.revMachine;
        this.dlyMachine = music.dlyMachine;
        this.live = music.live;
        this.trigger = music.trigger;
        this.run = music.run;
        this.tape = music.tape;
        this.part = music.part;
        this.cue = music.cue;
    }

    /** Empties the steps of chords, drums and Bitey; sounds, chords A–D, key, tempo and pages stay. */
    void clearSteps() {
        java.util.Arrays.fill(this.grid, 0);
        java.util.Arrays.fill(this.beat.steps, 0);
        java.util.Arrays.fill(this.bites.cells, 0);
    }

    /** Puts back the steps of {@code old} (chords, drums, Bitey), nothing else. */
    void stepsFrom(Music old) {
        System.arraycopy(old.grid, 0, this.grid, 0, this.grid.length);
        System.arraycopy(old.beat.steps, 0, this.beat.steps, 0, this.beat.steps.length);
        System.arraycopy(old.bites.cells, 0, this.bites.cells, 0, this.bites.cells.length);
    }

    /**
     * Takes the music of {@code old} (a part as it was bounced): its steps, pages, chords A–D, sound, key, tempo,
     * pad levels and pitches. The master, Warm, mutes and the loaded sounds stay as they are now.
     */
    void take(Music old) {
        this.key = old.key;
        this.mode = old.mode;
        this.oct = old.oct;
        this.bpm = old.bpm;
        this.patch = old.patch;
        this.style = old.style;
        this.fx = old.fx;
        this.seq = old.seq.clone();
        this.grid = old.grid.clone();
        this.pages = old.pages;
        this.used = old.used;
        this.division = old.division;
        this.gate = old.gate;
        this.swing = old.swing;
        this.tone = old.tone;
        this.mix = old.mix;
        this.chorus = old.chorus;
        this.rev = old.rev;
        this.dly = old.dly;
        this.revMachine = old.revMachine;
        this.dlyMachine = old.dlyMachine;
        this.bass = old.bass;
        this.beat.steps = old.beat.steps.clone();
        this.beat.pages = old.beat.pages;
        this.beat.used = old.beat.used;
        this.beat.gain = old.beat.gain.clone();
        this.beat.pitch = old.beat.pitch.clone();
        this.beat.swing = old.beat.swing;
        this.bites.cells = old.bites.cells.clone();
        this.bites.pages = old.bites.pages;
        this.bites.used = old.bites.used;
        this.bites.gain = old.bites.gain;
        this.bites.sync = old.bites.sync;
    }

    static int scale(int mode, int degree) {
        return S[mode][degree % 7] + ((degree / 7) * 12);
    }

    static String pitch(int note) {
        return N[(note + 120) % 12];
    }

    String keyName() {
        return N[this.key] + " " + MODE[this.mode].toLowerCase(Locale.ROOT);
    }

    static class Chord {
        final int bass;
        final String name;
        final int[] notes;
        final String tones;

        Chord(String name, int[] notes, int bass, String tones) {
            this.name = name;
            this.notes = notes;
            this.bass = bass;
            this.tones = tones;
        }
    }

    /**
     * The chord for code = degree * 10 + joystick direction (0 = plain triad, 1 M/m flip, 2 dominant 7, 3 seventh,
     * 4 ninth, 5 sus4, 6 sus2, 7 dim/minor, 8 aug), voiced around middle C with its own bass note.
     */
    Chord chord(int code) {
        String triad;
        String seventh;
        if (code < 0) {
            return null;
        }
        int degree = code / 10;
        int direction = code % 10;
        int root = scale(this.mode, degree);
        int rootNote = this.key + root;
        int third = scale(this.mode, degree + 2) - root;
        int fifth = scale(this.mode, degree + 4) - root;
        int seventhStep = scale(this.mode, degree + 6) - root;
        boolean minor = third == 3;
        boolean diminished = fifth == 6;
        int[] intervals = {0, third, fifth};
        String suffix = "";
        if (diminished) {
            triad = "dim";
        } else if (fifth == 8) {
            triad = "aug";
        } else {
            triad = minor ? "m" : "";
        }
        switch (direction) {
            case 1:
                intervals = new int[]{0, minor ? 4 : 3, 7};
                if (!minor) {
                    suffix = "m";
                    break;
                }
                break;
            case 2:
                intervals = new int[]{0, 4, 7, 10};
                suffix = "7";
                break;
            case 3:
            case 4:
                if (diminished) {
                    seventh = seventhStep == 9 ? "dim7" : "m7b5";
                } else if (fifth == 8) {
                    seventh = "maj7#5";
                } else if (minor) {
                    seventh = seventhStep == 11 ? "mMaj7" : "m7";
                } else {
                    seventh = seventhStep == 11 ? "maj7" : "7";
                }
                intervals = new int[]{0, third, fifth, seventhStep};
                if (direction == 4) {
                    intervals = new int[]{0, third, fifth, seventhStep, 14};
                    suffix = seventh.replace("7", "9");
                    break;
                } else {
                    suffix = seventh;
                    break;
                }
            case 5:
                intervals = new int[]{0, 5, 7};
                suffix = "sus4";
                break;
            case 6:
                intervals = new int[]{0, 2, 7};
                suffix = "sus2";
                break;
            case 7:
                intervals = new int[]{0, 3, minor ? 6 : 7};
                suffix = minor ? "dim" : "m";
                break;
            case 8:
                intervals = new int[]{0, 4, 8};
                suffix = "aug";
                break;
            default:
                suffix = triad;
                break;
        }
        StringBuilder tones = new StringBuilder();
        int bassNote = ((rootNote + 3) % 12) + 33 + (this.oct * 12);
        int base = ((rootNote + 5) % 12) + 55 + (this.oct * 12);
        for (int k = 0; k < intervals.length; k++) {
            int n = intervals[k] + base;
            if (k > 0) {
                tones.append("  ");
            }
            tones.append(pitch(n));
            if (n > (this.oct * 12) + 76) {
                n -= 12;
            }
            intervals[k] = n;
        }
        Arrays.sort(intervals);
        return new Chord(pitch(rootNote) + suffix, intervals, bassNote, tones.toString());
    }

    static int arpIndex(int style, int n, int count) {
        if (style == 2) {
            return n % count;
        }
        int period = (count - 1) * 2;
        int at = n % period;
        return at < count ? at : period - at;
    }
}
