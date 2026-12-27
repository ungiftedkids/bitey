package hr.sedam.music;

import java.util.ArrayList;

/** The chord part of a song as timed note hits, rebuilt from Music on every change (ticks: 1920 per bar). */
final class Plan {
    final Hit[] hits;
    final boolean loop;
    /** Start tick of every pattern step, plus the end. */
    final int[] markers;
    final int ticks;

    static final class Hit {
        final int code;
        final int end;
        /** Starts with the bass note. */
        final boolean low;
        final int[] notes;
        /** Delay of each note in ticks (strum). */
        final int[] offset;
        final int slot;
        final int start;
        final int[] velocity;

        /** arp is the arpeggio step (-1 for a whole chord); pulse is the position in the bar for accents. */
        Hit(Music music, int start, int end, int slot, int code, Music.Chord chord, int arp, int pulse) {
            this.slot = slot;
            this.code = code;
            this.start = start;
            this.end = end;
            int[] tones = chord.notes;
            boolean arpeggio = arp >= 0;
            this.low = music.bass > 0 && (!arpeggio || arp % 4 == 0);
            int first = this.low ? 1 : 0;
            int count = (arpeggio ? 1 : tones.length) + first;
            this.notes = new int[count];
            this.offset = new int[count];
            this.velocity = new int[count];
            int level = arpeggio ? (arp % 2 == 0 ? 101 : 86) : (pulse % 3 == 0 ? 96 : 77);
            if (this.low) {
                this.notes[0] = chord.bass;
                this.velocity[0] = Math.max(1, Math.round(((level - 12) * music.bass) / 90.0f));
            }
            if (arpeggio) {
                this.notes[first] = tones[Music.arpIndex(music.style, arp, tones.length)];
                this.velocity[first] = level;
                return;
            }
            int strum = music.style == 1 ? Math.min(Math.round(music.bpm * 8 * 0.035f * tones.length), ((this.end - this.start) * 3) / 4) : 0;
            for (int k = 0; k < tones.length; k++) {
                int at = k + first;
                this.notes[at] = tones[k];
                this.velocity[at] = (k == tones.length - 1 ? 4 : k == 1 ? -4 : 0) + level;
                this.offset[at] = ((k + 1) * strum) / tones.length;
            }
        }
    }

    Plan(Music music) {
        ArrayList<Hit> hits = new ArrayList<>(32);
        int count = music.count();
        this.markers = new int[count + 1];
        for (int k = 0; k <= count; k++) {
            this.markers[k] = music.pos(k);
        }
        this.ticks = music.sequence() ? music.chordTicks() : 1920;
        this.loop = music.sequence() || music.style >= 2;
        if (!music.sequence()) {
            if (music.live >= 0) {
                add(music, hits, 0, music.style < 2 ? Integer.MAX_VALUE : this.ticks, -1, music.live);
            }
        } else if (!music.beat.keyOff()) {
            for (int step = 0; step < count; step++) {
                int cell = music.grid[music.keyIndex(step)];
                if (cell < 1 || cell > 4) {
                    continue;
                }
                int start = this.markers[step];
                int end;
                if (music.gate == 0) {
                    // Veži: the chord holds until the next one
                    int next = step + 1;
                    while (next < count && music.grid[music.keyIndex(next)] == 0) {
                        next++;
                    }
                    end = this.markers[next];
                } else {
                    // Puni / Kratki
                    end = Math.round((this.markers[step + 1] - start) * (music.gate == 1 ? 0.91f : 0.49f)) + start;
                }
                add(music, hits, start, end, cell - 1, music.seq[cell - 1]);
            }
        }
        this.hits = hits.toArray(new Hit[0]);
    }

    /** One chord from start to end: a single hit, or for Arp and Puls a hit per 8th / pulse, bar after bar. */
    static void add(Music music, ArrayList<Hit> hits, int start, int end, int slot, int code) {
        Music.Chord chord = music.chord(code);
        if (music.style < 2) {
            hits.add(new Hit(music, start, end, slot, code, chord, -1, 0));
            return;
        }
        boolean pulse = music.style == 4;
        int arp = 0;
        for (int bar = start; bar < end; bar += 1920) {
            int per = pulse ? 6 : 8;
            for (int k = 0; k < per; k++) {
                int at = bar + (pulse ? Music.PULSES[k] : k * 240);
                if (at >= end) {
                    return;
                }
                hits.add(new Hit(music, at, Math.min(end, (pulse ? 143 : 192) + at), slot, code, chord, pulse ? -1 : arp, k));
                arp++;
            }
        }
    }
}
