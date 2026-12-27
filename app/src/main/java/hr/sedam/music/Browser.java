package hr.sedam.music;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Intent;
import android.content.UriPermission;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The sample browser (menu 17, "Choose a sound"): opens wherever a sound is loaded from a file, for a drum pad or
 * for Bitey. Places on the left: Recent (the sounds used last), the player's own folders (added once through
 * Android's folder picker, kept with a lasting permission; hold one to take it off the list), All audio (the
 * phone's audio library, after a one-time permission), + Add a folder, and Android's own picker as a fallback.
 * The list shows folders first, then the sounds: short ones first for a pad, loops first for Bitey, each with its
 * waveform, a type found from the sound (KICK, SNARE, HAT, CLAP, RIM, PERC, LOOP with its tempo) and its length.
 * Tap a sound = hear it as it will sound there (a pad: the drum machine, Warm and the pad's channel; Bitey: evened
 * and through the sampler); tap it again = stop. Use it (or hold a sound) loads it through the usual import.
 * Listing, reading and preparing run on three small background threads; only the rows in view are read.
 */
final class Browser {
    static final int MENU = 17;
    /** Most folders kept in the places column. */
    static final int FOLDERS = 4;
    static final int RECENT = 20;
    static final int PERMISSION = 90;
    static final int ROW = 38;
    static final int STEP = 45;
    static final int CLAY = 0xFFE4DCEF;

    private static ExecutorService thread(final String name) {
        return Executors.newSingleThreadExecutor(job -> new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            job.run();
        }, name));
    }

    static final ExecutorService lister = thread("Bitey list");
    static final ExecutorService reader = thread("Bitey read");
    static final ExecutorService ear = thread("Bitey ear");

    /** What reading a sound found: its waveform (36 bars), length, type and colour; or that it could not be read. */
    static final class Info {
        final float[] bars;
        final float seconds;
        final boolean longer;
        final String tag;
        final boolean failed;

        Info(float[] bars, float seconds, boolean longer, String tag, boolean failed) {
            this.bars = bars;
            this.seconds = seconds;
            this.longer = longer;
            this.tag = tag;
            this.failed = failed;
        }
    }

    /** A row: a folder or a sound. */
    static final class Entry {
        final String name;
        final Uri uri;
        final String id;
        final boolean folder;
        final long size;
        final boolean shortish;
        int index;
        volatile Info info;
        volatile boolean queued;

        Entry(String name, Uri uri, String id, boolean folder, long size, boolean shortish) {
            this.name = name;
            this.uri = uri;
            this.id = id;
            this.folder = folder;
            this.size = size;
            this.shortish = shortish;
        }
    }

    /** A place on the left: Recent, All audio or one of the player's folders (a tree from Android's picker). */
    static final class Place {
        final String key;
        final String name;
        final Uri tree;

        Place(String key, String name, Uri tree) {
            this.key = key;
            this.name = name;
            this.tree = tree;
        }
    }

    /** What was read, kept while the app runs, so going back into a folder does not read it again. */
    static final Map<String, Info> known = Collections.synchronizedMap(new LinkedHashMap<String, Info>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Info> eldest) {
            return size() > 600;
        }
    });

    final Panel p;
    /** Pad 0–7, or 8 for Bitey. */
    int target;
    final ArrayList<Place> places = new ArrayList<>();
    Place place;
    /** Where in the place: each level's id and name. */
    final ArrayList<String[]> path = new ArrayList<>();
    volatile List<Entry> entries = new ArrayList<>();
    String message = "";
    boolean asking;
    volatile int generation;
    float scroll;
    Entry selected;
    Entry playing;
    long playingUntil;
    int heard;
    volatile int firstShown;
    volatile int lastShown;
    final RectF surface = new RectF();
    final RectF list = new RectF();
    final RectF crumb = new RectF();
    final RectF use = new RectF();
    final RectF files = new RectF();
    final RectF add = new RectF();
    final RectF close = new RectF();
    final RectF[] placeRect = new RectF[FOLDERS + 2];
    // touch
    int touch = -1;
    private float downX;
    private float downY;
    private float downScroll;
    private boolean dragging;
    private boolean held;
    private Entry downEntry;
    private int downPlace = -1;
    private final Runnable hold = new Runnable() {
        @Override
        public void run() {
            Browser.this.held();
        }
    };
    private final Runnable ended = new Runnable() {
        @Override
        public void run() {
            if (Browser.this.playing != null && SystemClock.uptimeMillis() >= Browser.this.playingUntil - 20) {
                Browser.this.playing = null;
                Browser.this.p.invalidate();
            }
        }
    };

    Browser(Panel panel) {
        this.p = panel;
        for (int i = 0; i < this.placeRect.length; i++) {
            this.placeRect[i] = new RectF();
        }
    }

    // ------------------------------------------------------------------ opening, places, listing

    /** Opens the browser for a pad (0–7) or Bitey (8), where it was left for that one. */
    void open(int target) {
        this.target = target;
        this.selected = null;
        this.playing = null;
        loadPlaces();
        Place start = null;
        String[] saved = this.p.prefs.getString(target == 8 ? "browseBitey" : "browsePads", "").split("\n");
        for (Place candidate : this.places) {
            if (candidate.key.equals(saved[0])) {
                start = candidate;
            }
        }
        this.path.clear();
        if (start != null) {
            for (int i = 1; i < saved.length; i++) {
                String[] level = saved[i].split("\t", 2);
                if (level.length == 2) {
                    this.path.add(level);
                }
            }
        } else {
            start = this.places.size() > 2 ? this.places.get(1) : this.places.get(0);
        }
        this.place = start;
        this.p.menu = MENU;
        list();
    }

    /** Recent, the player's folders (only those whose permission still holds), All audio. */
    void loadPlaces() {
        this.places.clear();
        this.places.add(new Place("recent", "Recent", null));
        ArrayList<String> granted = new ArrayList<>();
        try {
            for (UriPermission held : this.p.app.getContentResolver().getPersistedUriPermissions()) {
                if (held.isReadPermission()) {
                    granted.add(held.getUri().toString());
                }
            }
        } catch (Exception e) {
            // none
        }
        for (String line : this.p.prefs.getString("folders", "").split("\n")) {
            String[] parts = line.split("\t", 2);
            if (parts.length == 2 && granted.contains(parts[0]) && this.places.size() <= FOLDERS) {
                this.places.add(new Place(parts[0], parts[1], Uri.parse(parts[0])));
            }
        }
        this.places.add(new Place("all", "All audio", null));
    }

    void choosePlace(Place place) {
        this.place = place;
        this.path.clear();
        if (place.key.equals("all") && !allowed()) {
            ask();
        }
        list();
    }

    boolean allowed() {
        if (Build.VERSION.SDK_INT >= 33) {
            return this.p.app.checkSelfPermission("android.permission.READ_MEDIA_AUDIO") == PackageManager.PERMISSION_GRANTED;
        }
        return this.p.app.checkSelfPermission("android.permission.READ_EXTERNAL_STORAGE") == PackageManager.PERMISSION_GRANTED;
    }

    void ask() {
        this.p.app.requestPermissions(new String[]{Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_AUDIO" : "android.permission.READ_EXTERNAL_STORAGE"}, PERMISSION);
    }

    /** The answer to the audio permission. */
    void allowedNow(boolean yes) {
        if (!yes) {
            this.p.app.toast("Add a folder instead: it needs no permission.");
        }
        if (this.p.menu == MENU) {
            list();
        }
    }

    /** A folder the player picked: kept first in the list (at most four), and opened. */
    void added(Uri tree) {
        try {
            this.p.app.getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception e) {
            this.p.app.toast("That folder could not be opened.");
            return;
        }
        String name = "Folder";
        try (Cursor cursor = this.p.app.getContentResolver().query(DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)),
                new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                name = cursor.getString(0);
            }
        } catch (Exception e) {
            // keep "Folder"
        }
        ArrayList<String> lines = new ArrayList<>();
        lines.add(tree + "\t" + name.replaceAll("[\\t\\n]", " "));
        for (String line : this.p.prefs.getString("folders", "").split("\n")) {
            if (!line.isEmpty() && !line.startsWith(tree + "\t")) {
                lines.add(line);
            }
        }
        while (lines.size() > FOLDERS) {
            String gone = lines.remove(lines.size() - 1);
            release(gone.split("\t", 2)[0]);
        }
        this.p.prefs.edit().putString("folders", String.join("\n", lines)).apply();
        loadPlaces();
        if (this.p.menu == MENU) {
            choosePlace(this.places.get(1));
        }
    }

    /** Takes one of the player's folders off the list. */
    void forget(Place place) {
        ArrayList<String> lines = new ArrayList<>();
        for (String line : this.p.prefs.getString("folders", "").split("\n")) {
            if (!line.isEmpty() && !line.startsWith(place.key + "\t")) {
                lines.add(line);
            }
        }
        this.p.prefs.edit().putString("folders", String.join("\n", lines)).apply();
        release(place.key);
        loadPlaces();
        this.p.app.toast(place.name + " is off the list.");
        if (this.place == place) {
            choosePlace(this.places.get(0));
        }
        this.p.invalidate();
    }

    private void release(String uri) {
        try {
            this.p.app.getContentResolver().releasePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception e) {
            // already gone
        }
    }

    /** A sound that was used: first in Recent. */
    void remember(Uri uri, String name, long size) {
        ArrayList<String> lines = new ArrayList<>();
        lines.add(uri + "\t" + name.replaceAll("[\\t\\n]", " ") + "\t" + size);
        for (String line : this.p.prefs.getString("recent", "").split("\n")) {
            if (!line.isEmpty() && !line.startsWith(uri + "\t") && lines.size() < RECENT) {
                lines.add(line);
            }
        }
        this.p.prefs.edit().putString("recent", String.join("\n", lines)).apply();
    }

    /** Lists the place and level shown now (on the list thread) and keeps where it is for next time. */
    void list() {
        final int gen = ++this.generation;
        final Place place = this.place;
        final ArrayList<String[]> path = new ArrayList<>(this.path);
        final String recent = this.p.prefs.getString("recent", "");
        final boolean allowed = allowed();
        final boolean bitey = this.target == 8;
        StringBuilder saved = new StringBuilder(place.key);
        for (String[] level : path) {
            saved.append('\n').append(level[0]).append('\t').append(level[1]);
        }
        this.p.prefs.edit().putString(bitey ? "browseBitey" : "browsePads", saved.toString()).apply();
        this.entries = new ArrayList<>();
        this.scroll = 0.0f;
        this.selected = null;
        this.asking = false;
        this.message = "Looking…";
        this.p.invalidate();
        final ContentResolver resolver = this.p.app.getContentResolver();
        lister.execute(() -> {
            ArrayList<Entry> found = new ArrayList<>();
            String note = "";
            boolean ask = false;
            try {
                if (place.key.equals("recent")) {
                    for (String line : recent.split("\n")) {
                        String[] parts = line.split("\t");
                        if (parts.length >= 3) {
                            long size = parse(parts[2]);
                            found.add(new Entry(parts[1], Uri.parse(parts[0]), parts[0], false, size, shortish(parts[1], size, -1)));
                        }
                    }
                    note = found.isEmpty() ? "The sounds you use show up here." : "";
                } else if (place.key.equals("all")) {
                    if (!allowed) {
                        ask = true;
                        note = "Tap here to let Bitey see the audio on the phone.";
                    } else {
                        library(resolver, path.isEmpty() ? null : path.get(path.size() - 1)[0], found);
                        note = found.isEmpty() ? "No audio found on the phone." : "";
                    }
                } else {
                    String doc = path.isEmpty() ? DocumentsContract.getTreeDocumentId(place.tree) : path.get(path.size() - 1)[0];
                    folder(resolver, place.tree, doc, found);
                    note = found.isEmpty() ? "No sounds in this folder." : "";
                }
            } catch (Exception e) {
                note = "This place could not be read.";
            }
            if (!place.key.equals("recent")) {
                order(found, bitey);
            }
            for (int i = 0; i < found.size(); i++) {
                Entry entry = found.get(i);
                entry.index = i;
                if (!entry.folder) {
                    entry.info = known.get(entry.id);
                }
            }
            final String text = note;
            final boolean asking = ask;
            this.p.app.runOnUiThread(() -> {
                if (gen != this.generation) {
                    return;
                }
                this.entries = found;
                this.message = text;
                this.asking = asking;
                this.p.invalidate();
            });
        });
    }

    static long parse(String number) {
        try {
            return Long.parseLong(number);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static final String[] SOUND = {".wav", ".wave", ".mp3", ".flac", ".ogg", ".oga", ".opus", ".m4a", ".aac", ".3gp", ".amr", ".mp4"};

    static boolean sound(String name, String mime) {
        if (mime != null && mime.startsWith("audio/")) {
            return true;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        for (String end : SOUND) {
            if (lower.endsWith(end)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a sound is likely a short one (a hit) before it is read: by its length if known, else its size. */
    static boolean shortish(String name, long size, long millis) {
        if (millis > 0) {
            return millis < 2000;
        }
        if (size <= 0) {
            return true;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        boolean plain = lower.endsWith(".wav") || lower.endsWith(".wave");
        return size < (plain ? 360000 : 40000);
    }

    /** Folders first by name; then the sounds, short ones first for a pad and long ones first for Bitey, by name. */
    static void order(ArrayList<Entry> found, final boolean bitey) {
        Collections.sort(found, (a, b) -> {
            if (a.folder != b.folder) {
                return a.folder ? -1 : 1;
            }
            if (!a.folder && a.shortish != b.shortish) {
                return (a.shortish != bitey) ? -1 : 1;
            }
            return natural(a.name, b.name);
        });
    }

    /** Names in the order people expect: kick 2 before kick 10. */
    static int natural(String a, String b) {
        int i = 0;
        int j = 0;
        while (i < a.length() && j < b.length()) {
            char x = a.charAt(i);
            char y = b.charAt(j);
            if (Character.isDigit(x) && Character.isDigit(y)) {
                int si = i;
                int sj = j;
                while (i < a.length() && Character.isDigit(a.charAt(i))) {
                    i++;
                }
                while (j < b.length() && Character.isDigit(b.charAt(j))) {
                    j++;
                }
                String na = a.substring(si, i).replaceFirst("^0+(?=.)", "");
                String nb = b.substring(sj, j).replaceFirst("^0+(?=.)", "");
                if (na.length() != nb.length()) {
                    return na.length() - nb.length();
                }
                int c = na.compareTo(nb);
                if (c != 0) {
                    return c;
                }
                continue;
            }
            int c = Character.toLowerCase(x) - Character.toLowerCase(y);
            if (c != 0) {
                return c;
            }
            i++;
            j++;
        }
        return (a.length() - i) - (b.length() - j);
    }

    /** One level of a folder the player added. */
    static void folder(ContentResolver resolver, Uri tree, String doc, ArrayList<Entry> found) {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, doc);
        String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE};
        try (Cursor cursor = resolver.query(children, columns, null, null, null)) {
            while (cursor != null && cursor.moveToNext()) {
                String id = cursor.getString(0);
                String name = cursor.isNull(1) ? "?" : cursor.getString(1);
                String mime = cursor.isNull(2) ? "" : cursor.getString(2);
                long size = cursor.isNull(3) ? -1 : cursor.getLong(3);
                if (name.startsWith(".")) {
                    continue;
                }
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    found.add(new Entry(name, null, id, true, 0, false));
                } else if (sound(name, mime)) {
                    Uri uri = DocumentsContract.buildDocumentUriUsingTree(tree, id);
                    found.add(new Entry(name, uri, uri.toString(), false, size, shortish(name, size, -1)));
                }
            }
        }
    }

    /** All audio: the folders the phone's library knows (top level), or the sounds in one of them. */
    @SuppressWarnings("deprecation")
    static void library(ContentResolver resolver, String in, ArrayList<Entry> found) {
        boolean modern = Build.VERSION.SDK_INT >= 29;
        String where = modern ? MediaStore.MediaColumns.RELATIVE_PATH : MediaStore.MediaColumns.DATA;
        String[] columns = {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, "duration", where};
        Uri base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        ArrayList<String> folders = new ArrayList<>();
        try (Cursor cursor = resolver.query(base, columns, null, null, null)) {
            while (cursor != null && cursor.moveToNext()) {
                String name = cursor.isNull(1) ? "?" : cursor.getString(1);
                String at = cursor.isNull(4) ? "" : cursor.getString(4);
                String dir;
                if (modern) {
                    dir = at.endsWith("/") ? at.substring(0, at.length() - 1) : at;
                } else {
                    int slash = at.lastIndexOf('/');
                    dir = slash > 0 ? at.substring(0, slash) : at;
                    dir = dir.replaceFirst("^/storage/emulated/\\d+/?", "").replaceFirst("^/sdcard/?", "");
                }
                if (dir.isEmpty()) {
                    dir = "Phone";
                }
                if (in == null) {
                    if (!folders.contains(dir)) {
                        folders.add(dir);
                    }
                } else if (dir.equals(in)) {
                    long id = cursor.getLong(0);
                    long size = cursor.isNull(2) ? -1 : cursor.getLong(2);
                    long millis = cursor.isNull(3) ? -1 : cursor.getLong(3);
                    Uri uri = ContentUris.withAppendedId(base, id);
                    found.add(new Entry(name, uri, uri.toString(), false, size, shortish(name, size, millis)));
                }
            }
        }
        for (String dir : folders) {
            found.add(new Entry(dir, null, dir, true, 0, false));
        }
    }

    // ------------------------------------------------------------------ reading a sound (waveform, type, length)

    /** Reads the rows in view that are not read yet (on the reader thread), nearest first. */
    void readShown() {
        List<Entry> all = this.entries;
        int gen = this.generation;
        for (int i = Math.max(0, this.firstShown); i <= Math.min(all.size() - 1, this.lastShown); i++) {
            final Entry entry = all.get(i);
            if (entry.folder || entry.info != null || entry.queued) {
                continue;
            }
            entry.queued = true;
            reader.execute(() -> {
                if (gen != this.generation || entry.index < this.firstShown - 4 || entry.index > this.lastShown + 4) {
                    entry.queued = false;
                    return;
                }
                Info info;
                try {
                    Sample sample = this.p.app.files.peek(entry.uri);
                    info = read(sample, entry.name);
                } catch (Throwable e) {
                    info = new Info(null, 0.0f, false, "", true);
                }
                entry.info = info;
                known.put(entry.id, info);
                this.p.postInvalidate();
            });
        }
    }

    static Info read(Sample sample, String name) {
        float[] bars = new float[36];
        for (int i = 0; i < sample.peaks.length; i++) {
            int bar = i * bars.length / sample.peaks.length;
            bars[bar] = Math.max(bars[bar], sample.peaks[i]);
        }
        float peak = 1.0e-6f;
        for (float bar : bars) {
            peak = Math.max(peak, bar);
        }
        for (int i = 0; i < bars.length; i++) {
            bars[i] /= peak;
        }
        return new Info(bars, sample.frames() / (float) Sample.RATE, sample.cut, tag(sample.clean, name), false);
    }

    /**
     * What kind of sound it is, mostly from the sound itself: a loop (a clear pulse over several hits, with its
     * tempo), else a hit by its colour and shape: much low end and little top = KICK, mostly top = HAT, several
     * noise with no body swelling over its first ms (or several bursts) = CLAP, a sharp short knock = RIM, noise with a body =
     * SNARE, else PERC (toms, congas, blocks). A clear word in the
     * name (kick, snare, hat…) settles a hit the sound alone leaves unclear. "" = no type (a long sound with no pulse).
     */
    static String tag(short[] pcm, String name) {
        int frames = pcm.length / 2;
        String word = word(name);
        if (frames > Sample.RATE * 3 / 2) {
            Chop.Map map = Chop.analyse(pcm);
            if (map.bpm > 0.0f && map.onsets.length >= 4) {
                return "LOOP " + Math.round(map.bpm);
            }
            return word.equals("LOOP") ? "LOOP" : "";
        }
        if (word.equals("LOOP")) {
            return "";
        }
        float[] colour = Warm.measure(pcm);
        float high = colour[0];
        float low = colour[1];
        // 1 ms levels: where the peak is, how long until -20 dB, and the bursts in the first 40 ms
        int ms = Sample.RATE / 1000;
        int count = frames / ms;
        float[] level = new float[Math.max(1, count)];
        float top = 1.0e-9f;
        int peakAt = 0;
        for (int b = 0; b < count; b++) {
            float sum = 0.0f;
            for (int f = b * ms; f < (b + 1) * ms; f++) {
                float x = (pcm[2 * f] + pcm[2 * f + 1]) * 0.5f;
                sum += x * x;
            }
            level[b] = (float) Math.sqrt(sum / ms);
            if (level[b] > top) {
                top = level[b];
                peakAt = b;
            }
        }
        int ring = peakAt;
        while (ring < count && level[ring] > top * 0.1f) {
            ring++;
        }
        float decay = (ring - peakAt) / 1000.0f;
        int bursts = 0;
        boolean dipped = true;
        for (int b = 0; b < Math.min(count, 45); b++) {
            if (dipped && level[b] > top * 0.5f) {
                bursts++;
                dipped = false;
            } else if (level[b] < top * 0.3f) {
                dipped = true;
            }
        }
        String heard;
        if (low > 0.4f && high < 0.08f) {
            heard = "KICK";
        } else if (high > 0.35f) {
            heard = "HAT";
        } else if (high > 0.08f && low < 0.06f && (peakAt >= 8 || bursts >= 3)) {
            // noise with no body that swells over its first milliseconds (several hands): a clap
            heard = "CLAP";
        } else if (peakAt <= 3 && decay < 0.12f && low < 0.2f && high <= 0.1f) {
            heard = "RIM";
        } else if (high > 0.08f && low < 0.4f) {
            heard = "SNARE";
        } else {
            heard = "PERC";
        }
        if (!word.isEmpty() && !word.equals(heard)) {
            // the name says what it is, unless the sound clearly says otherwise (a "kick" with no low end at all)
            boolean clear = (heard.equals("KICK") && low > 0.6f) || (heard.equals("HAT") && high > 0.6f);
            return clear ? heard : word;
        }
        return heard;
    }

    /** A clear word for a kind of sound in a file name, or "". */
    static String word(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        int dot = lower.lastIndexOf('.');
        if (dot > 0) {
            lower = lower.substring(0, dot);
        }
        for (String token : lower.split("[^a-z]+")) {
            switch (token) {
                case "kick": case "kik": case "kck": case "bd": case "bassdrum": case "kicks":
                    return "KICK";
                case "snare": case "snr": case "sd": case "snares":
                    return "SNARE";
                case "hat": case "hats": case "hh": case "hihat": case "hihats": case "ohh": case "chh": case "cymbal": case "shaker": case "shake":
                    return "HAT";
                case "clap": case "claps": case "clp": case "cp":
                    return "CLAP";
                case "rim": case "rimshot": case "rims": case "stick": case "click":
                    return "RIM";
                case "loop": case "loops": case "break": case "breaks": case "bpm":
                    return "LOOP";
                default:
                    break;
            }
        }
        return "";
    }

    static int colour(String tag) {
        if (tag.startsWith("LOOP")) {
            return Panel.MINT;
        }
        switch (tag) {
            case "KICK":
                return Panel.BLUE;
            case "SNARE":
                return Panel.PINK;
            case "CLAP":
                return Panel.LILAC;
            case "RIM":
                return Panel.PEACH;
            case "HAT":
                return Panel.BEIGE;
            default:
                return Panel.FOG;
        }
    }

    // ------------------------------------------------------------------ hearing and using

    /** Tap on a sound: it plays as it will sound there; the same one again stops it. */
    void listen(final Entry entry) {
        if (this.playing == entry && SystemClock.uptimeMillis() < this.playingUntil) {
            hush();
            return;
        }
        hush();
        this.playing = entry;
        this.playingUntil = Long.MAX_VALUE;
        final int token = ++this.heard;
        final int target = this.target;
        final Beat beat = this.p.song.beat;
        final boolean warm = beat.warmOn;
        final int amount = beat.warm;
        final float ratio = target == 8 ? 1.0f : Voice.RATIO[beat.pitch[target] + 12];
        ear.execute(() -> {
            Sample ready;
            try {
                ready = prepare(this.p.app.files.peek(entry.uri), target, warm, amount);
            } catch (Throwable e) {
                ready = null;
            }
            final Sample sound = ready;
            this.p.app.runOnUiThread(() -> {
                if (token != this.heard || this.p.menu != MENU) {
                    return;
                }
                if (sound == null) {
                    this.playing = null;
                    this.p.app.toast("This sound could not be read.");
                    this.p.invalidate();
                    return;
                }
                if (!this.p.app.listen(target, sound)) {
                    this.playing = null;
                    this.p.invalidate();
                    return;
                }
                long length = (long) (sound.frames() * 1000.0 / Sample.RATE / ratio);
                this.playingUntil = SystemClock.uptimeMillis() + length;
                this.p.removeCallbacks(this.ended);
                this.p.postDelayed(this.ended, length + 30);
                this.p.invalidate();
            });
        });
        this.p.invalidate();
    }

    /** The sound as it will sound: a pad through its shaping, the drum machine and Warm; Bitey evened and sampled. */
    static Sample prepare(Sample source, int target, boolean warm, int amount) {
        if (target == 8) {
            short[] even = Balance.even(source.clean, Balance.gains(source.clean));
            return Sample.of(source.name, Machine.convert(even, Machine.SAMPLER), source.cut);
        }
        Sample shaped = target == 0 ? Sample.of(source.name, Kick.shape(source.clean), source.cut)
                : target == 1 ? Sample.of(source.name, Snare.shape(source.clean), source.cut) : source;
        Sample machine = Machine.drum(shaped);
        return warm ? Warm.apply(machine, amount) : machine;
    }

    /** Stops the preview. */
    void hush() {
        this.heard++;
        if (this.playing != null) {
            this.p.app.hush();
        }
        this.playing = null;
        this.p.removeCallbacks(this.ended);
    }

    /** Loads the chosen sound through the usual import (and keeps it in Recent). */
    void use(Entry entry) {
        if (entry == null || entry.folder) {
            this.p.app.toast("Tap a sound first.");
            return;
        }
        if (entry.info != null && entry.info.failed) {
            this.p.app.toast("This sound could not be read.");
            return;
        }
        remember(entry.uri, entry.name, entry.size);
        int target = this.target;
        this.p.close();
        this.p.app.installPicked(target, entry.uri);
    }

    /** The browser closes (any way): the preview stops. */
    void closed() {
        hush();
        this.touch = -1;
        this.p.removeCallbacks(this.hold);
    }

    // ------------------------------------------------------------------ touch

    void down(int id, float x, float y) {
        if (this.touch >= 0) {
            return;
        }
        if (!this.surface.contains(x, y) || this.close.contains(x, y)) {
            this.p.close();
            return;
        }
        this.touch = id;
        this.downX = x;
        this.downY = y;
        this.downScroll = this.scroll;
        this.dragging = false;
        this.held = false;
        this.downEntry = null;
        this.downPlace = -1;
        for (int i = 0; i < this.places.size() && i < this.placeRect.length; i++) {
            if (this.placeRect[i].contains(x, y)) {
                this.downPlace = i;
                if (this.places.get(i).tree != null) {
                    this.p.postDelayed(this.hold, 600L);
                }
                return;
            }
        }
        if (this.list.contains(x, y)) {
            this.downEntry = entryAt(y);
            if (this.downEntry != null && !this.downEntry.folder) {
                this.p.postDelayed(this.hold, 450L);
            }
        }
    }

    void move(int id, float x, float y) {
        if (id != this.touch || this.held) {
            return;
        }
        if (!this.dragging && Math.abs(y - this.downY) > 10.0f && this.list.contains(this.downX, this.downY)) {
            this.dragging = true;
            this.p.removeCallbacks(this.hold);
        }
        if (this.dragging) {
            this.scroll = Math.max(0.0f, Math.min(maxScroll(), this.downScroll - (y - this.downY)));
            this.p.invalidate();
        }
    }

    void lift(int id, boolean cancel) {
        if (id != this.touch && !(cancel && this.touch >= 0)) {
            return;
        }
        this.touch = -1;
        this.p.removeCallbacks(this.hold);
        if (cancel || this.dragging || this.held) {
            return;
        }
        float x = this.downX;
        float y = this.downY;
        if (this.downPlace >= 0) {
            if (this.downPlace < this.places.size()) {
                hush();
                choosePlace(this.places.get(this.downPlace));
            }
            return;
        }
        if (this.add.contains(x, y)) {
            hush();
            this.p.app.addFolder();
            return;
        }
        if (this.files.contains(x, y)) {
            int target = this.target;
            this.p.close();
            this.p.app.systemPick(target);
            return;
        }
        if (this.use.contains(x, y)) {
            use(this.selected);
            return;
        }
        if (this.crumb.contains(x, y) && !this.path.isEmpty()) {
            hush();
            this.path.remove(this.path.size() - 1);
            list();
            return;
        }
        if (this.list.contains(x, y)) {
            if (this.asking) {
                ask();
                return;
            }
            Entry entry = this.downEntry;
            if (entry == null) {
                return;
            }
            if (entry.folder) {
                hush();
                this.path.add(new String[]{entry.id, entry.name});
                list();
                return;
            }
            this.selected = entry;
            listen(entry);
        }
    }

    /** Held: a sound is used at once; a folder of the player's comes off the list. */
    void held() {
        if (this.touch < 0 || this.dragging) {
            return;
        }
        this.held = true;
        if (this.downPlace >= 0 && this.downPlace < this.places.size() && this.places.get(this.downPlace).tree != null) {
            forget(this.places.get(this.downPlace));
            return;
        }
        if (this.downEntry != null && !this.downEntry.folder) {
            use(this.downEntry);
        }
    }

    Entry entryAt(float y) {
        List<Entry> all = this.entries;
        float at = y - this.list.top + this.scroll;
        int index = (int) (at / STEP);
        if (at < 0.0f || index >= all.size() || at - index * STEP > ROW) {
            return null;
        }
        return all.get(index);
    }

    float maxScroll() {
        return Math.max(0.0f, this.entries.size() * STEP - 7.0f - this.list.height());
    }

    // ------------------------------------------------------------------ drawing

    void draw() {
        Panel p = this.p;
        p.cv.drawColor(0xAE201A2C);
        float width = Math.min(p.W - 40.0f, 780.0f);
        RectF s = this.surface;
        s.set((p.W - width) / 2.0f, 14.0f, (p.W + width) / 2.0f, 450.0f);
        p.box(s.left - 2.0f, s.top - 2.0f, s.right + 2.0f, s.bottom + 5.0f, 20.0f, Panel.LINE);
        p.box(s.left, s.top, s.right, s.bottom, 19.0f, Panel.FROST);
        p.box(s.left + 3.0f, s.top + 3.0f, s.right - 3.0f, s.top + 62.0f, 16.0f, CLAY);
        p.line(s.left + 17.0f, s.top + 61.0f, s.right - 17.0f, s.top + 61.0f, 1.3f, 0xFFB5A6BF);
        float x = s.left + 24.0f;
        float titleY = s.top + 37.0f;
        p.left("Choose a sound", x, titleY, 25.0f, Panel.INK, p.heavy, 260.0f);
        float after = x + Math.min(260.0f, p.measure("Choose a sound", 25.0f, p.heavy)) + 14.0f;
        String forWhom = this.target == 8 ? "for Bitey" : "for Pad " + (this.target + 1) + " · " + Beat.LABEL[this.target];
        p.left(forWhom, after, titleY + 1.0f, 18.0f, Panel.DIM, p.bold, s.right - 70.0f - after);
        this.close.set(s.right - 60.0f, s.top, s.right, s.top + 68.0f);
        p.disk(s.right - 35.0f, titleY - 1.0f, 19.0f, Panel.PINK);
        p.text("×", s.right - 35.0f, titleY - 2.0f, 29.0f, Panel.INK, p.heavy, 28.0f);

        // places
        float px0 = s.left + 18.0f;
        float px1 = px0 + 158.0f;
        float py = s.top + 76.0f;
        for (RectF r : this.placeRect) {
            r.setEmpty();
        }
        for (int i = 0; i < this.places.size(); i++) {
            Place place = this.places.get(i);
            RectF r = this.placeRect[i];
            r.set(px0, py, px1, py + 32.0f);
            boolean on = place == this.place;
            p.box(r.left, r.top, r.right, r.bottom, 10.0f, on ? Panel.INK : 0xFFD9CDE6);
            p.box(r.left + 2.0f, r.top + 2.0f, r.right - 2.0f, r.bottom - 2.0f, 8.5f, on ? Panel.LILAC : Panel.WHITE);
            float cy = r.centerY();
            if (place.key.equals("recent")) {
                p.star(r.left + 18.0f, cy, 8.0f, Panel.INK);
            } else if (place.key.equals("all")) {
                p.text("♪", r.left + 18.0f, cy, 17.0f, Panel.INK, p.heavy, 20.0f);
            } else {
                folderIcon(r.left + 18.0f, cy);
            }
            p.left(place.name, r.left + 33.0f, cy, 16.0f, Panel.INK, p.heavy, r.width() - 42.0f);
            py += 40.0f;
        }
        this.add.set(px0, py, px1, py + 32.0f);
        p.ink.setStyle(Paint.Style.STROKE);
        p.ink.setStrokeWidth(2.0f);
        p.ink.setColor(0xFFC9BCD8);
        p.ink.setPathEffect(new DashPathEffect(new float[]{6.0f, 4.0f}, 0.0f));
        p.cv.drawRoundRect(this.add.left + 1.0f, this.add.top + 1.0f, this.add.right - 1.0f, this.add.bottom - 1.0f, 10.0f, 10.0f, p.ink);
        p.ink.setPathEffect(null);
        p.left("+ Add a folder", this.add.left + 13.0f, this.add.centerY(), 16.0f, Panel.DIM, p.heavy, this.add.width() - 20.0f);
        py += 40.0f;
        this.files.set(px0, py, px1, py + 32.0f);
        p.left("Files app  ›", this.files.left + 13.0f, this.files.centerY(), 14.0f, Panel.DIM, p.bold, this.files.width() - 20.0f);

        // where: ‹ Place / folder / folder
        float rx0 = px1 + 22.0f;
        float rx1 = s.right - 20.0f;
        float cy = s.top + 88.0f;
        this.crumb.set(rx0 - 8.0f, cy - 16.0f, rx1, cy + 14.0f);
        float cx = rx0;
        if (!this.path.isEmpty()) {
            p.left("‹", cx, cy - 1.0f, 20.0f, Panel.DIM, p.heavy, 20.0f);
            cx += 18.0f;
        }
        StringBuilder before = new StringBuilder();
        String last = this.place.name;
        int skip = Math.max(0, this.path.size() - 2);
        if (!this.path.isEmpty()) {
            before.append(this.place.name).append(" / ");
            if (skip > 0) {
                before.append("… / ");
            }
            for (int i = skip; i < this.path.size() - 1; i++) {
                before.append(this.path.get(i)[1]).append(" / ");
            }
            last = this.path.get(this.path.size() - 1)[1];
        }
        float room = rx1 - cx;
        if (before.length() > 0) {
            float w = Math.min(room * 0.6f, p.measure(before.toString(), 18.0f, p.heavy));
            p.left(before.toString(), cx, cy, 18.0f, Panel.DIM, p.heavy, w);
            cx += w + 4.0f;
        }
        p.left(last, cx, cy, 18.0f, Panel.INK, p.heavy, rx1 - cx);

        // the list
        RectF l = this.list;
        l.set(rx0, s.top + 108.0f, rx1, s.bottom - 66.0f);
        List<Entry> all = this.entries;
        this.scroll = Math.max(0.0f, Math.min(maxScroll(), this.scroll));
        if (all.isEmpty()) {
            p.left(this.message, l.left + 6.0f, l.top + 22.0f, 16.0f, this.asking ? Panel.INK : Panel.DIM, p.bold, l.width() - 12.0f);
            if (this.asking) {
                p.left("Or add a folder: it needs no permission.", l.left + 6.0f, l.top + 48.0f, 15.0f, Panel.DIM, p.bold, l.width() - 12.0f);
            }
        }
        int first = (int) (this.scroll / STEP);
        int lastRow = Math.min(all.size() - 1, (int) ((this.scroll + l.height()) / STEP));
        this.firstShown = first;
        this.lastShown = lastRow;
        p.cv.save();
        p.cv.clipRect(l.left - 4.0f, l.top - 2.0f, l.right + 4.0f, l.bottom);
        long now = SystemClock.uptimeMillis();
        for (int i = first; i <= lastRow; i++) {
            row(all.get(i), l.top + i * STEP - this.scroll, rx0, rx1, now);
        }
        p.cv.restore();
        if (maxScroll() > 0.0f) {
            // where in a long list: a thin bar on the right edge
            float span = l.height();
            float total = all.size() * STEP;
            float h = Math.max(24.0f, span * span / total);
            float t = l.top + (span - h) * (this.scroll / maxScroll());
            p.line(rx1 + 9.0f, t, rx1 + 9.0f, t + h, 3.0f, 0xFFC9BCD8);
        }
        readShown();

        // the footer
        p.left("Tap = hear it as it will sound " + (this.target == 8 ? "in Bitey." : "on the pad."), rx0, s.bottom - 46.0f, 15.0f, Panel.DIM, p.bold, rx1 - rx0 - 130.0f);
        p.left("Hold a sound = use it at once.", rx0, s.bottom - 25.0f, 15.0f, Panel.DIM, p.bold, rx1 - rx0 - 130.0f);
        this.use.set(rx1 - 112.0f, s.bottom - 58.0f, rx1, s.bottom - 14.0f);
        boolean ready = this.selected != null;
        p.key(this.use, ready ? Panel.MINT : Panel.FOG, false, 12.0f, 5.0f);
        p.text("Use it", this.use.centerX(), this.use.centerY() - 2.0f, 21.0f, ready ? Panel.INK : Panel.QUIET, p.heavy, this.use.width() - 16.0f);
    }

    void row(Entry entry, float top, float x0, float x1, long now) {
        Panel p = this.p;
        boolean on = entry == this.selected;
        float bottom = top + ROW;
        float cy = top + ROW / 2.0f;
        p.box(x0, top, x1, bottom, 11.0f, on ? Panel.INK : CLAY);
        p.box(x0 + (on ? 2.5f : 2.0f), top + (on ? 2.5f : 2.0f), x1 - (on ? 2.5f : 2.0f), bottom - (on ? 2.5f : 2.0f), 9.0f, on ? Panel.YELLOW : Panel.WHITE);
        float w = x1 - x0;
        if (entry.folder) {
            folderIcon(x0 + 22.0f, cy);
            p.left(entry.name, x0 + 42.0f, cy, 17.0f, Panel.INK, p.heavy, w - 80.0f);
            p.text("›", x1 - 18.0f, cy - 1.0f, 20.0f, Panel.DIM, p.heavy, 20.0f);
            return;
        }
        Info info = entry.info;
        boolean failed = info != null && info.failed;
        boolean sounding = entry == this.playing && now < this.playingUntil;
        if (sounding) {
            p.box(x0 + 16.0f, cy - 6.0f, x0 + 28.0f, cy + 6.0f, 1.5f, Panel.INK);
        } else {
            p.path.reset();
            p.path.moveTo(x0 + 16.0f, cy - 8.0f);
            p.path.lineTo(x0 + 30.0f, cy);
            p.path.lineTo(x0 + 16.0f, cy + 8.0f);
            p.path.close();
            p.fill(failed ? Panel.QUIET : Panel.INK);
            p.cv.drawPath(p.path, p.ink);
        }
        float nameW = w * 0.40f;
        p.left(entry.name, x0 + 42.0f, cy, 17.0f, failed ? Panel.DIM : Panel.INK, p.heavy, nameW);
        float waveX = x0 + 50.0f + nameW;
        float waveR = x1 - 140.0f;
        if (info == null || failed) {
            for (float dx = waveX; dx < waveR; dx += 5.0f) {
                p.disk(dx, cy, 1.0f, 0xFFC9BCD8);
            }
            p.text(failed ? "can't read" : "…", x1 - 42.0f, cy, 14.0f, Panel.DIM, p.bold, 70.0f);
            return;
        }
        float step = (waveR - waveX) / info.bars.length;
        for (int i = 0; i < info.bars.length; i++) {
            float bx = waveX + i * step + step / 2.0f;
            float h = Math.max(0.6f, info.bars[i] * 13.0f);
            p.line(bx, cy - h, bx, cy + h, Math.max(1.4f, step * 0.5f), Panel.INK);
        }
        if (!info.tag.isEmpty()) {
            float tw = 74.0f;
            float tx = x1 - 132.0f;
            p.box(tx, cy - 12.0f, tx + tw, cy + 12.0f, 12.0f, colour(info.tag));
            p.text(info.tag, tx + tw / 2.0f, cy, 13.0f, Panel.INK, p.heavy, tw - 10.0f);
        }
        p.text(length(info), x1 - 30.0f, cy, 15.0f, Panel.INK, p.heavy, 50.0f);
    }

    static String length(Info info) {
        if (info.longer) {
            return "0:06+";
        }
        int tenths = Math.max(1, Math.round(info.seconds * 10.0f));
        return "0:0" + (tenths / 10) + "." + (tenths % 10);
    }

    void folderIcon(float x, float y) {
        Panel p = this.p;
        p.box(x - 8.0f, y - 6.0f, x - 1.0f, y - 2.0f, 1.5f, Panel.INK);
        p.box(x - 8.0f, y - 4.0f, x + 8.0f, y + 7.0f, 2.0f, Panel.INK);
        p.box(x - 6.0f, y - 1.5f, x + 6.0f, y + 5.0f, 1.0f, Panel.FOG);
    }
}
