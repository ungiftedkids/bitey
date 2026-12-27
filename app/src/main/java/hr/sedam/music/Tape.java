package hr.sedam.music;

import android.util.AtomicFile;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;

/**
 * The song: parts bounced from the loop (chords, drums and Bitey together, after the master), one after
 * another, as finished sound at 48 kHz. Each part rings on past its end (its tail: reverb, echo, a cymbal), over
 * the start of the next one, so the parts join like one take. A Tape never changes: adding or removing a part
 * makes a new one, so the audio thread can play one while the UI makes the next.
 */
final class Tape {
    static final int RATE = Export.SR;
    /** The longest a part may ring on past its end. */
    static final int TAIL = 4 * RATE;
    /** The longest song: five minutes. */
    static final int MAX = 5 * 60 * RATE;
    /** Waveform columns kept for drawing each part. */
    static final int PEAKS = 256;
    static final int MAGIC = 0x42545031;
    static final Tape EMPTY = new Tape(new Part[0]);

    /** One bounced part. */
    static final class Part {
        /** Stereo 16-bit, its musical length plus its tail. */
        final short[] pcm;
        /** Musical length in frames: the next part starts here. */
        final int frames;
        /** Musical length in ticks (1920 a bar) and the tempo it was bounced at. */
        final int ticks;
        final int bpm;
        /** The loop as it was when bounced (steps, sounds, tempo), to bring its steps back. */
        final int[] state;
        /** Its file on the phone. */
        final long id;
        /** Loudest level in each of {@link #PEAKS} columns of its musical length, for drawing. */
        final float[] peaks = new float[PEAKS];

        Part(short[] pcm, int frames, int ticks, int bpm, int[] state, long id) {
            this.pcm = pcm;
            this.frames = frames;
            this.ticks = ticks;
            this.bpm = bpm;
            this.state = state;
            this.id = id;
            int n = Math.min(frames, pcm.length / 2);
            for (int i = 0; i < n; i++) {
                int column = (int) ((long) i * PEAKS / Math.max(1, frames));
                float level = Math.max(Math.abs((int) pcm[i * 2]), Math.abs((int) pcm[i * 2 + 1])) / 32768.0f;
                this.peaks[column] = Math.max(this.peaks[column], level);
            }
        }

        int length() {
            return this.pcm.length / 2;
        }

        /** Bars as shown: whole bars, or halves. */
        String bars() {
            return SongPanel.bars(this.ticks);
        }
    }

    final Part[] parts;
    /** Frame where each part starts; the last entry is the song's musical length. */
    final int[] starts;
    /** The last frame any part sounds (the last tail). */
    final int end;

    Tape(Part[] parts) {
        this.parts = parts;
        this.starts = new int[parts.length + 1];
        int end = 0;
        for (int i = 0; i < parts.length; i++) {
            this.starts[i + 1] = this.starts[i] + parts[i].frames;
            end = Math.max(end, this.starts[i] + parts[i].length());
        }
        this.end = end;
    }

    int length() {
        return this.starts[this.parts.length];
    }

    boolean isEmpty() {
        return this.parts.length == 0;
    }

    Tape add(Part part) {
        Part[] more = java.util.Arrays.copyOf(this.parts, this.parts.length + 1);
        more[this.parts.length] = part;
        return new Tape(more);
    }

    /** With {@code part} put in at place {@code at} (0 = first). */
    Tape insert(int at, Part part) {
        ArrayList<Part> all = new ArrayList<>(java.util.Arrays.asList(this.parts));
        all.add(Math.max(0, Math.min(all.size(), at)), part);
        return new Tape(all.toArray(new Part[0]));
    }

    /** Without the part with this id. */
    Tape without(long id) {
        ArrayList<Part> kept = new ArrayList<>();
        for (Part part : this.parts) {
            if (part.id != id) {
                kept.add(part);
            }
        }
        return new Tape(kept.toArray(new Part[0]));
    }

    /** The part playing at frame {@code at} (the last one starting at or before it). */
    int partAt(double at) {
        int lo = 0;
        int hi = this.parts.length - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (this.starts[mid] <= at) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return lo;
    }

    /**
     * The song at {@code at} (in its own 48 kHz frames, between them read smoothly), from part {@code first} on:
     * the part playing there and the tails of the parts before it still ringing. Their plain sum: whoever plays it
     * rounds it off with {@link #soft} (with the loop on top, in the engine).
     */
    void read(double at, int first, float[] lr) {
        float l = 0.0f;
        float r = 0.0f;
        if (this.parts.length > 0 && at >= 0.0 && at < this.end) {
            int now = partAt(at);
            for (int k = now; k >= Math.max(first, now - 8); k--) {
                Part part = this.parts[k];
                double t = at - this.starts[k];
                if (t >= part.length() + 1) {
                    continue;
                }
                int i = (int) Math.floor(t);
                float f = (float) (t - i);
                short[] pcm = part.pcm;
                if (f == 0.0f) {
                    l += sample(pcm, i, 0);
                    r += sample(pcm, i, 1);
                } else {
                    l += cubic(sample(pcm, i - 1, 0), sample(pcm, i, 0), sample(pcm, i + 1, 0), sample(pcm, i + 2, 0), f);
                    r += cubic(sample(pcm, i - 1, 1), sample(pcm, i, 1), sample(pcm, i + 1, 1), sample(pcm, i + 2, 1), f);
                }
            }
        }
        lr[0] = l;
        lr[1] = r;
    }

    private static float sample(short[] pcm, int frame, int channel) {
        int at = frame * 2 + channel;
        return at >= 0 && at < pcm.length ? pcm[at] / 32768.0f : 0.0f;
    }

    /** Catmull-Rom between b and c. */
    private static float cubic(float a, float b, float c, float d, float t) {
        return b + 0.5f * t * (c - a + t * (2.0f * a - 5.0f * b + 4.0f * c - d + t * (3.0f * (b - c) + d - a)));
    }

    /** Unchanged up to 0.9, then rounded off smoothly towards full scale. */
    static float soft(float x) {
        float a = Math.abs(x);
        if (a <= 0.9f) {
            return x;
        }
        float y = 0.9f + 0.1f * (float) Math.tanh((a - 0.9f) / 0.1f);
        return x < 0.0f ? -y : y;
    }

    /**
     * Bounces the loop into a part: renders it once from silence through the whole engine and master, then lets
     * everything ring out (the same loop with its steps emptied, so nothing new starts) up to {@link #TAIL}.
     */
    static Part bounce(Music source, long id) {
        Music song = new Music(source);
        song.run = true;
        song.live = -1;
        song.part = -1;
        song.tape = EMPTY;
        int frames = song.frames(RATE);
        Engine engine = new Engine(RATE);
        engine.input = song.ready();
        float[] out = new float[(frames + TAIL) * 2];
        float[] block = new float[1024];
        int done = 0;
        while (done < frames) {
            int n = Math.min(512, frames - done);
            engine.render(block, n);
            System.arraycopy(block, 0, out, done * 2, n * 2);
            done += n;
        }
        Music quiet = new Music(song);
        quiet.grid = new int[quiet.grid.length];
        quiet.beat.steps = new int[quiet.beat.steps.length];
        quiet.bites.cells = new int[quiet.bites.cells.length];
        engine.input = quiet.ready();
        while (done < frames + TAIL) {
            int n = Math.min(512, frames + TAIL - done);
            engine.render(block, n);
            System.arraycopy(block, 0, out, done * 2, n * 2);
            done += n;
        }
        // the tail ends where it falls under -80 dB (with 10 ms to spare); one that never does fades out
        int last = frames;
        for (int i = frames + TAIL - 1; i >= frames; i--) {
            if (Math.abs(out[i * 2]) > 1.0e-4f || Math.abs(out[i * 2 + 1]) > 1.0e-4f) {
                last = i + 1;
                break;
            }
        }
        int length = Math.min(frames + TAIL, last + RATE / 100);
        int fade = length >= frames + TAIL ? RATE / 2 : RATE / 100;
        fade = Math.min(fade, length - frames);
        short[] pcm = new short[length * 2];
        for (int i = 0; i < length; i++) {
            float g = i >= length - fade ? (length - i) / (float) Math.max(1, fade) : 1.0f;
            pcm[i * 2] = Sample.quant(out[i * 2] * g);
            pcm[i * 2 + 1] = Sample.quant(out[i * 2 + 1] * g);
        }
        return new Part(pcm, frames, song.total(), song.bpm, source.save(), id);
    }

    /** The whole song as a 16-bit stereo 48 kHz WAV: every part with its tail, to the end of the last one. */
    void wav(OutputStream out) throws IOException {
        int frames = this.end;
        DataOutputStream data = new DataOutputStream(out);
        data.writeBytes("RIFF");
        Export.le(out, frames * 4 + 36, 4);
        data.writeBytes("WAVEfmt ");
        Export.le(out, 16, 4);
        Export.le(out, 1, 2);
        Export.le(out, 2, 2);
        Export.le(out, RATE, 4);
        Export.le(out, RATE * 4, 4);
        Export.le(out, 4, 2);
        Export.le(out, 16, 2);
        data.writeBytes("data");
        Export.le(out, frames * 4, 4);
        float[] lr = new float[2];
        byte[] raw = new byte[4096];
        int fill = 0;
        for (int i = 0; i < frames; i++) {
            read(i, 0, lr);
            for (int c = 0; c < 2; c++) {
                short s = Sample.quant(soft(lr[c]));
                raw[fill++] = (byte) s;
                raw[fill++] = (byte) (s >> 8);
            }
            if (fill == raw.length) {
                out.write(raw, 0, fill);
                fill = 0;
            }
        }
        out.write(raw, 0, fill);
        out.flush();
    }

    // ---- on the phone: files/song/order lists the parts, each part in its own file ----

    static File folder(File files) {
        File dir = new File(files, "song");
        dir.mkdirs();
        return dir;
    }

    static AtomicFile file(File dir, long id) {
        return new AtomicFile(new File(dir, "part" + id + ".bin"));
    }

    /** Writes one part's file (before the order names it). */
    static void store(File dir, Part part) throws IOException {
        AtomicFile file = file(dir, part.id);
        FileOutputStream stream = file.startWrite();
        try {
            DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(stream));
            out.writeInt(MAGIC);
            out.writeInt(part.frames);
            out.writeInt(part.ticks);
            out.writeInt(part.bpm);
            out.writeInt(part.state.length);
            for (int v : part.state) {
                out.writeInt(v);
            }
            out.writeInt(part.pcm.length);
            ByteBuffer bytes = ByteBuffer.allocate(part.pcm.length * 2).order(ByteOrder.LITTLE_ENDIAN);
            bytes.asShortBuffer().put(part.pcm);
            out.write(bytes.array());
            out.flush();
            file.finishWrite(stream);
        } catch (IOException e) {
            file.failWrite(stream);
            throw e;
        }
    }

    /** Writes the order of the parts and removes the files of parts no longer in the song. */
    static void order(File dir, Tape tape) throws IOException {
        AtomicFile file = new AtomicFile(new File(dir, "order"));
        FileOutputStream stream = file.startWrite();
        try {
            DataOutputStream out = new DataOutputStream(stream);
            out.writeInt(MAGIC);
            out.writeInt(tape.parts.length);
            for (Part part : tape.parts) {
                out.writeLong(part.id);
            }
            out.flush();
            file.finishWrite(stream);
        } catch (IOException e) {
            file.failWrite(stream);
            throw e;
        }
        File[] all = dir.listFiles();
        if (all != null) {
            for (File f : all) {
                String name = f.getName();
                if (!name.startsWith("part") || !name.endsWith(".bin")) {
                    continue;
                }
                boolean kept = false;
                for (Part part : tape.parts) {
                    kept |= name.equals("part" + part.id + ".bin");
                }
                if (!kept) {
                    f.delete();
                }
            }
        }
    }

    /** The song saved on the phone; parts that cannot be read are left out. */
    static Tape load(File dir) {
        ArrayList<Part> parts = new ArrayList<>();
        try (InputStream in = new AtomicFile(new File(dir, "order")).openRead()) {
            DataInputStream data = new DataInputStream(in);
            if (data.readInt() != MAGIC) {
                return EMPTY;
            }
            int count = data.readInt();
            for (int k = 0; k < count && k < 1000; k++) {
                long id = data.readLong();
                try {
                    parts.add(read(dir, id));
                } catch (Exception e) {
                    // a part that cannot be read is left out
                }
            }
        } catch (Exception e) {
            return parts.isEmpty() ? EMPTY : new Tape(parts.toArray(new Part[0]));
        }
        return new Tape(parts.toArray(new Part[0]));
    }

    static Part read(File dir, long id) throws IOException {
        try (FileInputStream stream = file(dir, id).openRead()) {
            DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(stream));
            if (in.readInt() != MAGIC) {
                throw new IOException("not a part");
            }
            int frames = in.readInt();
            int ticks = in.readInt();
            int bpm = in.readInt();
            int[] state = new int[in.readInt()];
            for (int i = 0; i < state.length; i++) {
                state[i] = in.readInt();
            }
            int length = in.readInt();
            if (length < 0 || length > (MAX + TAIL) * 2) {
                throw new IOException("too long");
            }
            byte[] raw = new byte[length * 2];
            in.readFully(raw);
            short[] pcm = new short[length];
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm);
            return new Part(pcm, frames, ticks, bpm, state, id);
        }
    }
}
