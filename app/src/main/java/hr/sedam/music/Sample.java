package hr.sedam.music;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** One sound: 48 kHz stereo 16-bit, at most 6 s, and a copy an octave down for high pitches. */
final class Sample {
    static final int MAX = 288000;
    static final int RATE = 48000;
    static final int SECONDS = 6;

    static final int RIFF = 0x52494646;
    static final int WAVE = 0x57415645;
    static final int FMT = 0x666d7420;
    static final int DATA = 0x64617461;
    /** Header of the app's own sample files ("SDM4"). */
    static final int OWN = 0x53444D34;

    final short[] clean;
    final short[] cleanHalf;
    /** The source was longer than 6 s and was cut. */
    final boolean cut;
    final String name;
    /** Loudest level in each of 108 slices, for drawing the waveform. */
    final float[] peaks = new float[108];

    int frames() {
        return this.clean.length / 2;
    }

    /** Keeps the PCM, measures the waveform peaks and makes the octave-down copy. */
    private Sample(String name, short[] pcm, boolean cut) {
        this.name = name;
        this.cut = cut;
        this.clean = pcm;
        for (int i = 0; i < pcm.length; i += 2) {
            float level = Math.max(Math.abs((int) pcm[i]), Math.abs((int) pcm[i + 1])) / 32768.0f;
            int slice = (int) (((long) i * this.peaks.length) / pcm.length);
            this.peaks[slice] = Math.max(this.peaks[slice], level);
        }
        this.cleanHalf = Dsp.octaveDown(this.clean);
    }

    /** A sound made from ready 48 kHz stereo PCM (the Warm converter's output). */
    static Sample of(String name, short[] pcm, boolean cut) {
        return new Sample(name, pcm, cut);
    }

    static short quant(float x) {
        return (short) Math.round(Math.max(-1.0f, Math.min(1.0f, x)) * 32765.0f);
    }

    /** Reads a PCM (8/16/24/32-bit) or float WAV, mono or stereo, 8–192 kHz; takes at most the first 6 s. */
    static Sample wav(InputStream stream, String name) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(stream));
        if (in.readInt() != RIFF) {
            throw new IOException("Expected a RIFF WAV.");
        }
        in.readInt();
        if (in.readInt() != WAVE) {
            throw new IOException("WAV header");
        }
        int format = 0;
        int channels = 0;
        int rate = 0;
        int align = 0;
        int bits = 0;
        for (int chunk = 0; chunk < 128; chunk++) {
            int id = in.readInt();
            int size = Integer.reverseBytes(in.readInt());
            if (size < 0) {
                throw new IOException("Broken WAV");
            }
            if (id == FMT) {
                if (size < 16 || size > 65536) {
                    throw new IOException("WAV fmt");
                }
                byte[] header = new byte[size];
                in.readFully(header);
                ByteBuffer b = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
                format = b.getShort() & 0xffff;
                channels = b.getShort();
                rate = b.getInt();
                b.getInt();
                align = b.getShort();
                bits = b.getShort();
                if (format == 0xfffe && size >= 40) {
                    format = b.getShort(24) & 0xffff;
                }
            } else if (id == DATA) {
                boolean pcm = format == 1 && (bits == 8 || bits == 16 || bits == 24 || bits == 32);
                boolean floats = format == 3 && bits == 32;
                if (rate < 8000 || rate > 192000 || channels < 1 || channels > 2 || align != bits / 8 * channels || !(pcm || floats)) {
                    throw new IOException("WAV format");
                }
                int frames = size / align;
                int take = Math.min(frames, rate * SECONDS);
                byte[] raw = new byte[align * take];
                in.readFully(raw);
                ByteBuffer b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
                float[] data = new float[take * channels];
                for (int i = 0; i < data.length; i++) {
                    if (format == 3) {
                        data[i] = b.getFloat();
                    } else if (bits == 8) {
                        data[i] = (float) ((b.get() & 255) - 128) / 128.0f;
                    } else if (bits == 16) {
                        data[i] = (float) b.getShort() / 32768.0f;
                    } else if (bits == 24) {
                        data[i] = (float) ((b.get() & 255) | ((b.get() & 255) << 8) | (b.get() << 16)) / 8388608.0f;
                    } else {
                        data[i] = (float) b.getInt() / 2.1474836E9f;
                    }
                }
                return prepare(name, data, take, channels, rate, frames > take);
            } else {
                if (size > 33554432) {
                    throw new IOException("WAV chunk");
                }
                for (int left = size; left > 0; ) {
                    int skipped = in.skipBytes(left);
                    if (skipped <= 0) {
                        throw new EOFException();
                    }
                    left -= skipped;
                }
            }
            if ((size & 1) > 0) {
                in.readByte();
            }
        }
        throw new IOException("No PCM data");
    }

    /**
     * Turns decoded audio (interleaved, 1–2 channels, any rate) into a Sample: removes DC (17 Hz high-pass),
     * resamples to 48 kHz stereo, trims silence at both ends, normalises and fades the edges.
     */
    static Sample prepare(String name, float[] data, int frames, int channels, int rate, boolean cut) throws IOException {
        if (rate < 8000 || rate > 192000 || channels < 1 || channels > 2 || frames < 16 || frames > data.length / channels) {
            throw new IOException("Too little audio.");
        }
        int take = rate * SECONDS;
        if (frames > take) {
            cut = true;
        } else {
            take = frames;
        }
        float pole = (float) Math.exp(-106.81415022205297d / (double) rate);
        for (int c = 0; c < channels; c++) {
            float previous = data[c];
            float y = 0.0f;
            for (int i = c; i < take * channels; i += channels) {
                float x = data[i];
                if (!Float.isFinite(x) || Math.abs(x) > 64.0f) {
                    throw new IOException("Damaged audio data.");
                }
                y = (y + x - previous) * pole;
                data[i] = y;
                previous = x;
            }
        }
        float[] resampled = Dsp.resample(data, take, channels, rate, RATE, MAX);
        int length = resampled.length / channels;
        float[] stereo = new float[length * 2];
        float peak = 0.0f;
        for (int i = 0; i < length; i++) {
            for (int c = 0; c < 2; c++) {
                float x = resampled[(i * channels) + (channels == 1 ? 0 : c)];
                stereo[(i * 2) + c] = x;
                peak = Math.max(peak, Math.abs(x));
            }
        }
        if (peak < 2.5E-5f) {
            throw new IOException("The sound is silent or empty.");
        }
        float gate = 0.0045f * peak;
        int start = 0;
        while (start < length - 1 && Math.max(Math.abs(stereo[start * 2]), Math.abs(stereo[(start * 2) + 1])) < gate) {
            start++;
        }
        int end = length;
        while (end > start + 1 && Math.max(Math.abs(stereo[(end * 2) - 2]), Math.abs(stereo[(end * 2) - 1])) < 0.3f * gate) {
            end--;
        }
        int from = Math.max(0, start - 55);
        int size = Math.min(length, end + 650) - from;
        if (size < 8) {
            throw new IOException("The sound is too short.");
        }
        float gain = 0.886f / peak;
        short[] out = new short[size * 2];
        int fade = Math.min(450, size / 6);
        for (int i = 0; i < size; i++) {
            float fadeOut = Math.min(1.0f, (float) ((size - 1) - i) / (float) fade);
            float fadeIn = Math.min(1.0f, (float) (i + 1) / 7.0f);
            for (int c = 0; c < 2; c++) {
                out[(i * 2) + c] = quant(stereo[((i + from) * 2) + c] * gain * fadeOut * fadeIn);
            }
        }
        return new Sample(name, out, cut);
    }

    void save(OutputStream stream) throws IOException {
        DataOutputStream out = new DataOutputStream(new BufferedOutputStream(stream));
        out.writeInt(OWN);
        out.writeUTF(this.name);
        out.writeBoolean(this.cut);
        out.writeInt(this.clean.length);
        byte[] bytes = new byte[this.clean.length * 2];
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(this.clean);
        out.write(bytes);
        out.flush();
    }

    static Sample load(InputStream stream) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(stream));
        if (in.readInt() != OWN) {
            throw new IOException();
        }
        String name = in.readUTF();
        boolean cut = in.readBoolean();
        int length = in.readInt();
        if (length < 16 || length > 576000 || length % 2 != 0) {
            throw new IOException();
        }
        byte[] bytes = new byte[length * 2];
        short[] pcm = new short[length];
        in.readFully(bytes);
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm);
        return new Sample(name, pcm, cut);
    }
}
