package hr.sedam.music;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;

/** Saving the song: a loopable WAV, or a MIDI file with keys, drums (channel 10) and Bitey tracks. */
final class Export {
    static final int SR = 48000;

    Export() {
    }

    static void le(OutputStream out, int value, int bytes) throws IOException {
        for (int k = 0; k < bytes; k++) {
            out.write(value & 255);
            value >>>= 8;
        }
    }

    /**
     * The song as a 48 kHz 16-bit stereo WAV, one full loop. The loop is played twice: the first pass fills the
     * effects and keeps its last 960 frames; the second is written, and its end is crossfaded into the first pass's
     * end, so the file loops without a click (its start already carries the tails of that end).
     */
    static void wav(Music music, OutputStream out) throws IOException {
        Engine engine = new Engine(SR);
        Music song = new Music(music);
        song.run = true;
        song.live = -1;
        song.part = -1;
        engine.input = song.ready();
        int frames = song.frames(SR);
        DataOutputStream data = new DataOutputStream(out);
        data.writeBytes("RIFF");
        int bytes = frames * 4;
        le(out, bytes + 36, 4);
        data.writeBytes("WAVEfmt ");
        le(out, 16, 4);
        le(out, 1, 2);
        le(out, 2, 2);
        le(out, SR, 4);
        le(out, SR * 4, 4);
        le(out, 4, 2);
        le(out, 16, 2);
        data.writeBytes("data");
        le(out, bytes, 4);
        short[] block = new short[1024];
        byte[] raw = new byte[2048];
        short[] tail = new short[1920];
        int fadeStart = frames - 960;
        for (int pass = 0; pass < 2; pass++) {
            int done = 0;
            while (done < frames) {
                int n = Math.min(frames - done, 512);
                engine.render(block, n);
                done += n;
                if (done > fadeStart) {
                    for (int k = Math.max(0, ((n + frames) - 960) - done); k < n; k++) {
                        int t = ((done - n) + k) - fadeStart;
                        for (int c = 0; c < 2; c++) {
                            if (pass == 0) {
                                tail[(t * 2) + c] = block[(k * 2) + c];
                            } else {
                                int at = (k * 2) + c;
                                block[at] = (short) ((((959 - t) * block[at]) + (tail[(t * 2) + c] * t)) / 959);
                            }
                        }
                    }
                }
                if (pass != 0) {
                    for (int k = 0; k < n * 2; k++) {
                        raw[k * 2] = (byte) block[k];
                        raw[(k * 2) + 1] = (byte) (block[k] >> 8);
                    }
                    out.write(raw, 0, n * 4);
                }
            }
        }
        out.flush();
    }

    static class Event implements Comparable<Event> {
        int note;
        int tick;
        int vel;

        Event(int tick, int note, int vel) {
            this.tick = tick;
            this.note = note;
            this.vel = vel;
        }

        @Override // java.lang.Comparable
        public int compareTo(Event event) {
            int a;
            int b;
            if (this.tick == event.tick) {
                a = this.vel;
                b = event.vel;
            } else {
                a = this.tick;
                b = event.tick;
            }
            return a - b;
        }
    }

    static void add(ArrayList<Event> events, int start, int end, int note, int vel) {
        events.add(new Event(start, note, vel));
        events.add(new Event(end, note, 0));
    }

    static void delta(OutputStream out, int ticks) throws IOException {
        if (ticks > 16383) {
            out.write(((ticks >> 14) & 127) | 128);
        }
        if (ticks > 127) {
            out.write(((ticks >> 7) & 127) | 128);
        }
        out.write(ticks & 127);
    }

    static void midi(Music music, OutputStream out) throws IOException {
        Music song = new Music(music);
        int format = 1;
        song.run = true;
        song.live = -1;
        Plan plan = new Plan(song);
        ArrayList events = new ArrayList();
        int length = song.total();
        for (int from = 0; from < length; from += plan.ticks) {
            for (Plan.Hit hit : plan.hits) {
                for (int k = 0; k < hit.notes.length; k++) {
                    add(events, hit.start + from + hit.offset[k], hit.end + from, hit.notes[k], hit.velocity[k]);
                }
            }
        }
        Beat beat = music.beat;
        boolean drums = beat.hasNotes();
        boolean bitey = music.bites.notes();
        DataOutputStream data = new DataOutputStream(out);
        data.writeBytes("MThd");
        data.writeInt(6);
        if (!drums && !bitey) {
            format = 0;
        }
        data.writeShort(format);
        data.writeShort((drums ? 1 : 0) + 1 + (bitey ? 1 : 0));
        data.writeShort(480);
        if (beat.keyVol == 0) {
            events.clear();
        }
        track(data, events, 0, music.bpm, length);
        if (drums) {
            events.clear();
            for (int bar = 0; bar < length; bar += 1920) {
                for (int step = 0; step < 16; step++) {
                    for (int pad = 0; pad < 8; pad++) {
                        int level = beat.at(bar / 1920, pad, step);
                        if (level != 0 && !beat.muted(pad) && beat.gain[pad] != 0) {
                            int t = beat.tick(step) + bar;
                            add(events, t, t + 57, Beat.GM[pad], level);
                        }
                    }
                }
            }
            track(data, events, 9, music.bpm, length);
        }
        if (bitey) {
            events.clear();
            Bites bites = music.bites;
            for (int bar2 = 0; bar2 < length; bar2 += 1920) {
                int page = Beat.page(bites.pages, bar2 / 1920);
                for (int step2 = 0; step2 < 16; step2++) {
                    int cell = bites.cells[(page * 16) + step2];
                    if (cell != 0) {
                        // bite 1–8 = C4–G4
                        int t2 = beat.tick(step2) + bar2;
                        add(events, t2, t2 + 48, 60 + Bites.bite(cell), 101);
                    }
                }
            }
            track(data, events, 2, music.bpm, length);
        }
        data.flush();
    }

    static void track(DataOutputStream data, ArrayList<Event> events, int channel, int bpm, int length) throws IOException {
        Collections.sort(events);
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        int last = 0;
        if (channel == 0) {
            int tempo = Math.round(6.0E7f / bpm);
            body.write(new byte[]{0, -1, 81, 3, (byte) (tempo >> 16), (byte) (tempo >> 8), (byte) tempo, 0, -1, 88, 4, 4, 2, 24, 8});
        }
        String name = channel == 0 ? "Bitey Keys" : channel == 2 ? "Bitey Sampler" : "Bitey Drums";
        body.write(new byte[]{0, -1, 3, (byte) name.length()});
        body.write(name.getBytes("US-ASCII"));
        Iterator<Event> iterator = events.iterator();
        while (iterator.hasNext()) {
            Event event = iterator.next();
            delta(body, event.tick - last);
            last = event.tick;
            body.write((event.vel > 0 ? 144 : 128) + channel);
            body.write(event.note);
            body.write(event.vel);
        }
        delta(body, length - last);
        body.write(new byte[]{-1, 47, 0});
        data.writeBytes("MTrk");
        data.writeInt(body.size());
        body.writeTo(data);
    }
}
