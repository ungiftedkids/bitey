package hr.sedam.music;

import java.nio.ByteOrder;
import java.nio.ByteBuffer;
import java.io.OutputStream;
import java.io.BufferedOutputStream;
import android.view.Surface;
import android.os.SystemClock;
import android.media.MediaFormat;
import android.media.MediaExtractor;
import android.os.Process;
import android.media.MediaCrypto;
import android.media.MediaCodec;
import android.database.Cursor;
import android.content.ContentResolver;
import android.net.Uri;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Loading and saving sounds on a single worker thread: the kit, pad imports (pad0..7.pcm) and Bitey's sample
 * (pad8.pcm). busy is the pad being worked on (8 = Bitey), or -1.
 */
final class SampleFiles {
    static final int LIMIT = 33554432;
    /** Loading, cutting and stretching run here, at background priority, so the audio thread always comes first. */
    static final ExecutorService worker = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory() {
        @Override
        public Thread newThread(final Runnable job) {
            return new Thread(new Runnable() {
                @Override
                public void run() {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                    job.run();
                }
            }, "Bitey worker");
        }
    });
    final Main app;
    volatile Sample bite;
    volatile Sample[] current;
    volatile Sample original;
    volatile boolean ready;
    final Sample[] stock = new Sample[8];
    int busy = -1;
    /** A tune job is on the worker (UI thread only). */
    boolean tuning;
    /** A Warm job is on the worker (UI thread only). */
    boolean warming;
    /** The stretch that failed last (sample and tempo), so it is not tried again and again. */
    Sample failedSample;
    int failedBpm;

    SampleFiles(Main main) {
        this.app = main;
    }

    AtomicFile file(int pad) {
        return new AtomicFile(new File(this.app.getFilesDir(), "pad" + pad + ".pcm"));
    }

    void load() {
        worker.execute(new Runnable() {
            @Override
            public final void run() {
                SampleFiles.this.loadAll();
            }
        });
    }

    /** Background: the stock kit, any sounds imported onto pads, and Bitey's sample (imported or Marmalade). */
    void loadAll() {
        final Sample[] pads = new Sample[8];
        boolean failed = false;
        for (int pad = 0; pad < 8; pad++) {
            try (InputStream in = this.app.getAssets().open("kit/" + Beat.LABEL[pad] + ".wav")) {
                this.stock[pad] = Sample.wav(in, Beat.LABEL[pad]);
            } catch (Exception e) {
                failed = true;
            }
            pads[pad] = this.stock[pad];
            try (FileInputStream in = file(pad).openRead()) {
                pads[pad] = Sample.load(in);
            } catch (FileNotFoundException e) {
                // nothing imported on this pad
            } catch (Exception e) {
                failed = true;
            }
        }
        try (InputStream in = this.app.getAssets().open("Marmalade.wav")) {
            Sample marmelada = Sample.wav(in, "Marmalade");
            this.bite = marmelada;
            this.original = marmelada;
        } catch (Exception e) {
            failed = true;
        }
        try (FileInputStream in = file(8).openRead()) {
            this.bite = Sample.load(in);
        } catch (Exception e) {
            // nothing imported into Bitey, or unreadable: keep Marmalade
        }
        final boolean anyFailed = failed;
        final Tape tape = Tape.load(Tape.folder(this.app.getFilesDir()));
        this.current = pads;
        this.app.runOnUiThread(new Runnable() {
            @Override
            public final void run() {
                SampleFiles.this.loaded(pads, tape, anyFailed);
            }
        });
    }

    void loaded(Sample[] pads, Tape tape, boolean failed) {
        if (this.app.isDestroyed()) {
            return;
        }
        if (this.app.panel.song.tape.isEmpty()) {
            this.app.panel.song.tape = tape;
        }
        this.app.panel.song.beat.samples = (Sample[]) pads.clone();
        this.app.panel.song.bites.sample = this.bite;
        this.ready = true;
        if (this.app.speaker != null) {
            this.app.panel.update();
        }
        this.app.panel.invalidate();
        tune();
        if (failed) {
            this.app.toast("Part of the kit did not load.");
        }
    }

    void setBite(final Callable<Sample> callable) {
        if (this.busy >= 0 || !this.ready) {
            this.app.toast("One moment, still cutting.");
            return;
        }
        this.busy = 8;
        final int bpm = this.app.panel.song.bpm;
        this.app.panel.invalidate();
        worker.execute(new Runnable() {
            @Override
            public final void run() {
                SampleFiles.this.makeBite(callable, bpm);
            }
        });
    }

    /** Background: makes the sample, keeps it as pad8.pcm, finds its hits and tempo and fits it to the song. */
    void makeBite(Callable<Sample> callable, int bpm) {
        try {
            final Sample sample = callable.call();
            if (sample == null || sample.frames() < 128) {
                throw new IOException();
            }
            AtomicFile file = file(8);
            if (sample == this.original) {
                file.delete();
            } else {
                FileOutputStream out = file.startWrite();
                try {
                    sample.save(out);
                    file.finishWrite(out);
                } catch (Exception e) {
                    file.failWrite(out);
                    throw e;
                }
            }
            this.bite = sample;
            final Bites.Cut chop = Bites.Cut.analyse(sample, bpm);
            final Bites.Cut fit = chop.fit(bpm);
            this.app.runOnUiThread(new Runnable() {
                @Override
                public final void run() {
                    SampleFiles.this.biteReady(sample, chop, fit);
                }
            });
        } catch (Exception e2) {
            this.app.runOnUiThread(new Runnable() {
                @Override
                public final void run() {
                    SampleFiles.this.biteFailed();
                }
            });
        }
    }

    /** A new sound is in Bitey: its bites go on the steps in their recorded order (Undo brings the old pattern back). */
    void biteReady(Sample sample, Bites.Cut chop, Bites.Cut fit) {
        this.busy = -1;
        if (this.app.isDestroyed()) {
            return;
        }
        Bites bites = this.app.panel.song.bites;
        this.app.panel.snack.remember();
        bites.sample = sample;
        bites.chop = chop;
        bites.fit = fit;
        bites.found = Math.round(chop.map.bpm * 100.0f);
        bites.layout();
        this.app.panel.snack.loaded();
        this.app.panel.update();
        this.app.panel.save();
        this.app.toast(chop.map.bpm > 0.0f ? "Yum! " + Math.round(chop.map.bpm) + " BPM, 8 bites, in time." : sample.cut ? "Took the first 6 seconds. No steady beat: 8 bites on eighths." : "Yum! No steady beat: 8 bites on eighths.");
    }

    /**
     * Keeps Bitey's bites ready for the song: analyses a sound that has no analysis yet (one loaded at start)
     * and stretches the bites again when the tempo changes. One job at a time; when it ends, the panel
     * update it makes calls this again, which catches up with any tempo change made meanwhile.
     */
    void tune() {
        warmUp();
        if (!this.ready || this.tuning) {
            return;
        }
        Bites bites = this.app.panel.song.bites;
        final Sample sample = bites.sample;
        if (sample == null) {
            return;
        }
        final int bpm = this.app.panel.song.bpm;
        final Bites.Cut chop = bites.chop != null && bites.chop.sample == sample ? bites.chop : null;
        if (chop != null && (chop.map.bpm <= 0.0f || (bites.fit != null && bites.fit.sample == sample && bites.fit.bpm == bpm) || (sample == this.failedSample && bpm == this.failedBpm))) {
            return;
        }
        final float near = bites.found > 0 ? bites.found / 100.0f : bpm;
        this.tuning = true;
        worker.execute(new Runnable() {
            @Override
            public final void run() {
                Bites.Cut made = chop;
                Bites.Cut fit = null;
                try {
                    if (made == null) {
                        made = Bites.Cut.analyse(sample, near);
                    }
                    fit = made.fit(bpm);
                } catch (Exception e) {
                    // keep what there is
                }
                final Bites.Cut doneChop = made;
                final Bites.Cut doneFit = fit;
                SampleFiles.this.app.runOnUiThread(new Runnable() {
                    @Override
                    public final void run() {
                        SampleFiles.this.tuned(doneChop, doneFit, bpm);
                    }
                });
            }
        });
    }

    /**
     * Keeps the drums' kit ready: samples the pads into the drum machine and warms them on the worker when the
     * Warm amount or a pad changed (also with Warm off, so the tap to compare is instant). One job at a time; the
     * panel update it ends with calls this again to catch up.
     */
    void warmUp() {
        if (!this.ready || this.warming) {
            return;
        }
        Beat beat = this.app.panel.song.beat;
        final Sample[] sources = beat.samples.clone();
        final int amount = beat.warm;
        final Warm.Kit old = beat.hot;
        if (old != null && old.amount == amount) {
            boolean same = true;
            for (int pad = 0; pad < sources.length; pad++) {
                same &= old.from[pad] == sources[pad];
            }
            if (same) {
                return;
            }
        }
        this.warming = true;
        worker.execute(new Runnable() {
            @Override
            public final void run() {
                Warm.Kit kit = null;
                try {
                    kit = Warm.kit(sources, old, amount);
                } catch (Exception e) {
                    // keep playing the sources
                }
                final Warm.Kit done = kit;
                SampleFiles.this.app.runOnUiThread(new Runnable() {
                    @Override
                    public final void run() {
                        SampleFiles.this.warmed(done);
                    }
                });
            }
        });
    }

    void warmed(Warm.Kit kit) {
        this.warming = false;
        if (this.app.isDestroyed() || kit == null) {
            return;
        }
        this.app.panel.song.beat.hot = kit;
        this.app.panel.update();
    }

    void tuned(Bites.Cut chop, Bites.Cut fit, int bpm) {
        this.tuning = false;
        if (this.app.isDestroyed() || chop == null) {
            return;
        }
        if (fit == null && chop.map.bpm > 0.0f) {
            this.failedSample = chop.sample;
            this.failedBpm = bpm;
        }
        Bites bites = this.app.panel.song.bites;
        if (chop.sample != bites.sample) {
            this.app.panel.update();
            return;
        }
        if (bites.chop != chop) {
            bites.chop = chop;
            if (bites.found <= 0 && chop.map.bpm > 0.0f) {
                bites.found = Math.round(chop.map.bpm * 100.0f);
            }
        }
        if (fit != null) {
            bites.fit = fit;
        }
        this.app.panel.update();
    }

    void biteFailed() {
        this.busy = -1;
        if (this.app.isDestroyed()) {
            return;
        }
        this.app.panel.invalidate();
        this.app.toast("No bites. Try a louder or longer sound.");
    }

    void install(final int pad, final Uri uri) {
        if (pad == 8) {
            setBite(new Callable() {
                @Override
                public final Object call() throws Exception {
                    return SampleFiles.this.biteSource(uri);
                }
            });
        } else {
            if (this.busy >= 0) {
                return;
            }
            this.busy = pad;
            this.app.panel.invalidate();
            worker.execute(new Runnable() {
                @Override
                public final void run() {
                    SampleFiles.this.importPad(uri, pad);
                }
            });
        }
    }

    Sample biteSource(Uri uri) throws Exception {
        return uri == null ? this.original : decode(uri);
    }

    void importPad(final Uri uri, final int pad) {
        try {
            final Sample sample = uri == null ? this.stock[pad] : decode(uri);
            if (sample == null) {
                throw new IOException("Sample not available.");
            }
            AtomicFile file = file(pad);
            if (uri == null) {
                file.delete();
            } else {
                FileOutputStream out = file.startWrite();
                try {
                    sample.save(out);
                    file.finishWrite(out);
                } catch (Exception e) {
                    file.failWrite(out);
                    throw e;
                }
            }
            if (this.current != null) {
                this.current[pad] = sample;
            }
            this.app.runOnUiThread(new Runnable() {
                @Override
                public final void run() {
                    SampleFiles.this.padReady(pad, sample, uri);
                }
            });
        } catch (Exception e2) {
            this.app.runOnUiThread(new Runnable() {
                @Override
                public final void run() {
                    SampleFiles.this.padFailed();
                }
            });
        }
    }

    void padReady(int pad, Sample sample, Uri uri) {
        this.busy = -1;
        if (this.app.isDestroyed()) {
            return;
        }
        this.app.panel.song.beat.samples[pad] = sample;
        this.app.panel.save();
        // the engine gets the new sound now (it used to play the old one at the audition below), and the drum
        // machine and Warm start on it
        this.app.panel.update();
        if (this.app.foreground) {
            this.app.audition(pad);
            this.app.toast(uri == null ? "Kit sound restored." : sample.cut ? "Took the first 6 seconds." : "Sound imported and saved.");
        }
    }

    void padFailed() {
        this.busy = -1;
        this.app.panel.invalidate();
        this.app.toast("Import failed. Try a mono or stereo WAV up to 32 MB.");
    }
    /** A file's name as the phone shows it (at most 60 characters), or "Sample". */
    String name(Uri uri) {
        String name = "Sample";
        try (Cursor cursor = this.app.getContentResolver().query(uri, new String[]{"_display_name"}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                name = cursor.getString(0);
            }
        } catch (Exception e) {
            // keep "Sample"
        }
        String clean = name.replaceAll("[\\r\\n\\t]", "").trim();
        return clean.length() > 60 ? clean.substring(0, 60) : clean;
    }

    Sample decode(Uri uri) throws Exception {
        // Rewritten by hand from the 0.8.1 bytecode (no decompiler could rebuild this method).
        ContentResolver resolver = this.app.getContentResolver();
        String clean = name(uri);
        File tmp = File.createTempFile("sdm", ".bin", this.app.getCacheDir());
        try {
            try (InputStream in = resolver.openInputStream(uri); OutputStream out = new BufferedOutputStream(new FileOutputStream(tmp))) {
                if (in == null) {
                    throw new IOException();
                }
                byte[] buffer = new byte[32768];
                int total = 0;
                while (true) {
                    int read = in.read(buffer);
                    if (read == -1) {
                        break;
                    }
                    total += read;
                    if (total > 33554432) {
                        throw new IOException("32 MB");
                    }
                    out.write(buffer, 0, read);
                }
            }
            try (InputStream in = new FileInputStream(tmp)) {
                return Sample.wav(in, clean);
            } catch (IOException e) {
                return codec(tmp, clean);
            }
        } finally {
            tmp.delete();
        }
    }

    /**
     * The browser's quick read: a WAV straight from the file (only its first 6 s are read), anything else
     * decoded straight from the file too, so a long song in the library is never copied whole first.
     */
    Sample peek(Uri uri) throws Exception {
        String name = name(uri);
        try (InputStream in = this.app.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                throw new IOException();
            }
            return Sample.wav(new java.io.BufferedInputStream(in, 65536), name);
        } catch (IOException e) {
            return codec(null, this.app, uri, name);
        }
    }

    static Sample codec(File file, String name) throws Exception {
        return codec(file, null, null, name);
    }

    static Sample codec(File file, android.content.Context context, Uri uri, String name) throws Exception {
        // Rewritten by hand from the 0.8.1 bytecode (no decompiler could rebuild this method).
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try {
            if (file != null) {
                extractor.setDataSource(file.getAbsolutePath());
            } else {
                extractor.setDataSource(context, uri, null);
            }
            MediaFormat format = null;
            int track = 0;
            while (true) {
                if (track >= extractor.getTrackCount()) {
                    break;
                }
                MediaFormat candidate = extractor.getTrackFormat(track);
                String mime = candidate.getString("mime");
                if (mime != null && mime.startsWith("audio/")) {
                    extractor.selectTrack(track);
                    format = candidate;
                    break;
                }
                track++;
            }
            if (format == null) {
                throw new IOException();
            }
            codec = MediaCodec.createDecoderByType(format.getString("mime"));
            codec.configure(format, (Surface) null, (MediaCrypto) null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long start = SystemClock.elapsedRealtime();
            boolean inputDone = false;
            boolean cut = false;
            int n = 0;
            int encoding = 2;
            int rate = 0;
            int channels = 0;
            float[] data = null;
            while (SystemClock.elapsedRealtime() <= start + 20000) {
                if (!inputDone) {
                    int in = codec.dequeueInputBuffer(5000L);
                    if (in >= 0) {
                        ByteBuffer buffer = codec.getInputBuffer(in);
                        buffer.clear();
                        int size = extractor.readSampleData(buffer, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(in, 0, 0, 0L, 4);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(in, 0, size, Math.max(0L, extractor.getSampleTime()), 0);
                            extractor.advance();
                        }
                    }
                }
                int out = codec.dequeueOutputBuffer(info, 5000L);
                if (out == -2 || (out >= 0 && data == null)) {
                    MediaFormat outFormat = codec.getOutputFormat();
                    int newRate = outFormat.getInteger("sample-rate");
                    int newChannels = outFormat.getInteger("channel-count");
                    if (newChannels < 1 || newChannels > 2 || newRate < 8000 || newRate > 192000 || (n > 0 && (newRate != rate || channels != newChannels))) {
                        throw new IOException();
                    }
                    if (n == 0) {
                        data = new float[newRate * newChannels * 6];
                    }
                    if (outFormat.containsKey("pcm-encoding")) {
                        encoding = outFormat.getInteger("pcm-encoding");
                    }
                    if (encoding != 2 && encoding != 4) {
                        throw new IOException();
                    }
                    channels = newChannels;
                    rate = newRate;
                }
                if (out >= 0) {
                    if (info.size > 0) {
                        ByteBuffer buffer2 = codec.getOutputBuffer(out).order(ByteOrder.LITTLE_ENDIAN);
                        buffer2.limit(info.offset + info.size);
                        buffer2.position(info.offset);
                        int bytes = encoding == 4 ? 4 : 2;
                        while (buffer2.remaining() >= bytes && n < data.length) {
                            data[n] = bytes == 4 ? buffer2.getFloat() : buffer2.getShort() / 32768.0f;
                            n++;
                        }
                        if (buffer2.remaining() >= bytes) {
                            cut = true;
                        }
                    }
                    codec.releaseOutputBuffer(out, false);
                    if (cut || (info.flags & 4) != 0) {
                        if (n < 16) {
                            throw new IOException("Empty");
                        }
                        return Sample.prepare(name, data, n / channels, channels, rate, cut);
                    }
                }
            }
            throw new IOException("Timeout");
        } finally {
            if (codec != null) {
                codec.release();
            }
            extractor.release();
        }
    }

}
