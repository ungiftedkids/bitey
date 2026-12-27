package hr.sedam.music;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/** Piano (ivory.bin, Salamander Grand, 24 zones) and electric piano (tines.bin, 17 zones) sample banks, loaded once. */
final class Ivory {
    static volatile short[][] notes;
    static volatile short[][] tines;

    Ivory() {
    }

    static boolean wantsIvory(int patch) {
        int model = Music.model(patch);
        return model == 1 || model == 6 || model == 7;
    }

    static boolean wantsTines(int patch) {
        int model = Music.model(patch);
        return model == 0 || model == 9;
    }

    static synchronized void readTines(InputStream stream) throws IOException {
        synchronized (Ivory.class) {
            if (tines != null) {
                stream.close();
            } else {
                tines = readBank(stream, 17);
            }
        }
    }

    static synchronized void read(InputStream stream) throws IOException {
        synchronized (Ivory.class) {
            if (notes != null) {
                stream.close();
            } else {
                notes = readBank(stream, 24);
            }
        }
    }

    private static short[][] readBank(InputStream stream, int count) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(stream));
        try {
            short[][] bank = new short[count][];
            byte[] bytes = new byte[32768];
            ShortBuffer shorts = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            for (int k = 0; k < count; k++) {
                int length = in.readInt() * 2;
                if (length < 4 || length > 600000) {
                    throw new IOException("Sample size");
                }
                short[] pcm = new short[length];
                bank[k] = pcm;
                int at = 0;
                while (at < length) {
                    int chunk = Math.min(length - at, 16384);
                    in.readFully(bytes, 0, chunk * 2);
                    shorts.position(0);
                    shorts.get(pcm, at, chunk);
                    at += chunk;
                }
            }
            in.close();
            return bank;
        } catch (Throwable th) {
            try {
                in.close();
            } catch (Throwable th2) {
                th.addSuppressed(th2);
            }
            throw th;
        }
    }
}
