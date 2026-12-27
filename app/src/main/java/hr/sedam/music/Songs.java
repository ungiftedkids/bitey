package hr.sedam.music;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * Several songs on the phone. The song being played is always the one in the app's own files (prefs, pad0..8.pcm,
 * song/), kept as it changes. "Save as new song" copies it into files/songs/&lt;n&gt;/ (state, the sounds, the
 * song's parts); "Open" first keeps the song being played (back into its own place, or as a new song if it never
 * had one), then copies the chosen one in and the app starts again on it. Nothing is ever lost by opening.
 * All file work runs on {@link SampleFiles#worker}, after any sound or part still being written.
 */
final class Songs {
    static final int MAGIC = 0x534F4E47; // "SONG"

    private Songs() {
    }

    static File root(File files) {
        return new File(files, "songs");
    }

    static File slot(File files, int id) {
        return new File(root(files), Integer.toString(id));
    }

    static String name(int id) {
        return "Song " + id;
    }

    /** The saved songs, the last changed first. */
    static int[] list(File files) {
        File[] dirs = root(files).listFiles();
        if (dirs == null) {
            return new int[0];
        }
        ArrayList<File> found = new ArrayList<>();
        for (File dir : dirs) {
            if (dir.isDirectory() && dir.getName().matches("[0-9]{1,6}") && new File(dir, "state").isFile()) {
                found.add(dir);
            }
        }
        File[] sorted = found.toArray(new File[0]);
        Arrays.sort(sorted, (a, b) -> Long.compare(new File(b, "state").lastModified(), new File(a, "state").lastModified()));
        int[] ids = new int[sorted.length];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = Integer.parseInt(sorted[i].getName());
        }
        return ids;
    }

    /** A number no saved song has yet. */
    static int fresh(File files) {
        int top = 0;
        for (int id : list(files)) {
            top = Math.max(top, id);
        }
        return top + 1;
    }

    static long changed(File files, int id) {
        return new File(slot(files, id), "state").lastModified();
    }

    /** Copies the song being played (its state, given, and its files) into song {@code id}. */
    static void store(File files, int id, int[] state, int drum, boolean hold) throws IOException {
        File dir = slot(files, id);
        File tmp = new File(root(files), id + ".tmp");
        wipe(tmp);
        tmp.mkdirs();
        for (int pad = 0; pad <= 8; pad++) {
            File pcm = new File(files, "pad" + pad + ".pcm");
            if (pcm.isFile()) {
                copy(pcm, new File(tmp, pcm.getName()));
            }
        }
        File song = Tape.folder(files);
        File to = new File(tmp, "song");
        to.mkdirs();
        File[] parts = song.listFiles();
        if (parts != null) {
            for (File part : parts) {
                if (part.isFile() && !part.getName().endsWith(".new") && !part.getName().endsWith(".bak")) {
                    copy(part, new File(to, part.getName()));
                }
            }
        }
        try (DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(new FileOutputStream(new File(tmp, "state"))))) {
            out.writeInt(MAGIC);
            out.writeInt(state.length);
            for (int v : state) {
                out.writeInt(v);
            }
            out.writeInt(drum);
            out.writeBoolean(hold);
        }
        // the old copy goes only once the new one is whole
        File old = new File(root(files), id + ".old");
        wipe(old);
        if (dir.exists() && !dir.renameTo(old)) {
            throw new IOException("could not replace " + dir);
        }
        if (!tmp.renameTo(dir)) {
            old.renameTo(dir);
            throw new IOException("could not keep " + dir);
        }
        wipe(old);
    }

    /** What a saved song holds: state, then the selected drum pad and the Hold key. */
    static final class State {
        int[] state;
        int drum;
        boolean hold;
    }

    static State read(File files, int id) throws IOException {
        try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(new FileInputStream(new File(slot(files, id), "state"))))) {
            if (in.readInt() != MAGIC) {
                throw new IOException("not a song");
            }
            int n = in.readInt();
            if (n < 0 || n > 100000) {
                throw new IOException("not a song");
            }
            State s = new State();
            s.state = new int[n];
            for (int i = 0; i < n; i++) {
                s.state[i] = in.readInt();
            }
            s.drum = in.readInt();
            s.hold = in.readBoolean();
            return s;
        }
    }

    /** Puts song {@code id}'s files in place of the ones being played; returns its state for the prefs. */
    static State bring(File files, int id) throws IOException {
        State state = read(files, id);
        File dir = slot(files, id);
        for (int pad = 0; pad <= 8; pad++) {
            File from = new File(dir, "pad" + pad + ".pcm");
            File to = new File(files, "pad" + pad + ".pcm");
            if (from.isFile()) {
                copy(from, to);
            } else {
                to.delete();
            }
            new File(files, "pad" + pad + ".pcm.bak").delete();
        }
        File song = new File(files, "song");
        wipe(song);
        song.mkdirs();
        File[] parts = new File(dir, "song").listFiles();
        if (parts != null) {
            for (File part : parts) {
                if (part.isFile()) {
                    copy(part, new File(song, part.getName()));
                }
            }
        }
        return state;
    }

    static void copy(File from, File to) throws IOException {
        File tmp = new File(to.getPath() + ".copy");
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(tmp)) {
            byte[] buffer = new byte[1 << 16];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
        }
        if (!tmp.renameTo(to)) {
            to.delete();
            if (!tmp.renameTo(to)) {
                throw new IOException("could not write " + to);
            }
        }
    }

    static void wipe(File file) {
        File[] inside = file.listFiles();
        if (inside != null) {
            for (File f : inside) {
                wipe(f);
            }
        }
        file.delete();
    }
}
