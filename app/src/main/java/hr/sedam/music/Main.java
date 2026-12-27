package hr.sedam.music;

import java.io.IOException;
import android.os.Process;
import android.media.AudioTrack;
import android.media.AudioFormat;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;
import java.io.BufferedOutputStream;

/**
 * The activity: one full-screen Panel, the audio thread (Speaker), audio focus, file pickers for imports and
 * WAV/MIDI export. Request codes: 53 import (Android's picker), 54 a folder for the browser, 1 WAV, 2 MIDI,
 * 3 song WAV; 89 microphone permission, 90 audio permission (the browser's All audio).
 */
public class Main extends Activity {
    static final int IMPORT = 53;
    AudioManager audio;
    SampleFiles files;
    AudioFocusRequest focus;
    boolean foreground;
    boolean hasFocus;
    Panel panel;
    Music pending;
    /** The song waiting for its file picker (request 3). */
    Tape pendingTape;
    Speaker speaker;
    final Mic mic = new Mic(this);
    int targetPad = -1;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        this.audio = (AudioManager) getSystemService("audio");
        setVolumeControlStream(3);
        this.focus = new AudioFocusRequest.Builder(1).setAudioAttributes(attributes()).setOnAudioFocusChangeListener(new AudioManager.OnAudioFocusChangeListener() {
            @Override
            public final void onAudioFocusChange(int change) {
                Main.this.focusChanged(change);
            }
        }).build();
        getWindow().addFlags(128);
        this.files = new SampleFiles(this);
        this.panel = new Panel(this);
        setContentView(this.panel);
        if (state != null) {
            this.targetPad = state.getInt("import", -1);
        }
        this.files.load();
        if (Ivory.tines == null) {
            new Thread(new Runnable() {
                @Override
                public final void run() {
                    Main.this.loadTines();
                }
            }, "Tines").start();
        }
        if (Ivory.notes == null) {
            new Thread(new Runnable() {
                @Override
                public final void run() {
                    Main.this.loadPiano();
                }
            }, "Ivory").start();
        }
        if (state != null && state.getIntArray("export") != null) {
            this.pending = Panel.restore(state.getIntArray("export"));
        }
        immersive();
    }

    /** Headphones pulled out or a Bluetooth speaker gone: the song stops instead of going on out of the phone. */
    private final android.content.BroadcastReceiver noisy = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                Main.this.panel.stop();
            }
        }
    };

    void focusChanged(int change) {
        // a call or another player stops Bitey; a notification's short sound only ducks it (the system does that)
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            this.hasFocus = false;
            this.panel.stop();
            stopSpeaker();
        }
    }

    void loadTines() {
        try {
            Ivory.readTines(getAssets().open("tines.bin"));
        } catch (Exception e) {
            runOnUiThread(new Runnable() {
                @Override
                public final void run() {
                    Main.this.tinesFailed();
                }
            });
        }
    }

    void tinesFailed() {
        toast("The electric piano is not available.");
    }

    void loadPiano() {
        try {
            Ivory.read(getAssets().open("ivory.bin"));
        } catch (Exception e) {
            runOnUiThread(new Runnable() {
                @Override
                public final void run() {
                    Main.this.pianoFailed();
                }
            });
        }
    }

    void pianoFailed() {
        toast("The piano could not load.");
    }

    void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(5894);
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) {
            immersive();
        }
    }

    @Override
    public void onSaveInstanceState(Bundle state) {
        state.putInt("import", this.targetPad);
        if (this.pending != null) {
            state.putIntArray("export", Panel.snapshot(this.pending));
        }
        super.onSaveInstanceState(state);
    }

    @Override
    public void onPause() {
        this.foreground = false;
        this.mic.cancel();
        this.panel.stop();
        this.panel.save();
        stopSpeaker();
        try {
            unregisterReceiver(this.noisy);
        } catch (Exception e) {
        }
        this.audio.abandonAudioFocusRequest(this.focus);
        this.hasFocus = false;
        super.onPause();
    }

    @Override
    public void onResume() {
        super.onResume();
        this.foreground = true;
        registerReceiver(this.noisy, new android.content.IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        startSpeaker();
    }

    @Override
    public void onBackPressed() {
        if (this.panel.back()) {
            return;
        }
        super.onBackPressed();
    }

    static AudioAttributes attributes() {
        return new AudioAttributes.Builder().setUsage(1).setContentType(2).build();
    }

    int prop(String key, int fallback) {
        try {
            return Integer.parseInt(this.audio.getProperty(key));
        } catch (Exception e) {
            return fallback;
        }
    }

    void startSpeaker() {
        if (this.speaker == null || !this.speaker.running) {
            int rate = prop("android.media.property.OUTPUT_SAMPLE_RATE", 48000);
            this.speaker = new Speaker((rate == 44100 || rate == 48000) ? rate : 48000, Math.max(96, Math.min(256, prop("android.media.property.OUTPUT_FRAMES_PER_BUFFER", 192))));
            this.speaker.engine.input = new Music(this.panel.song).ready();
            // a filter held on Bitey stays on in the new engine
            this.speaker.engine.bites.sweep = this.panel.snack.sweep;
            this.speaker.start();
        }
    }

    void stopSpeaker() {
        if (this.speaker != null) {
            this.speaker.running = false;
            this.speaker = null;
        }
    }

    boolean focusAudio() {
        if (!this.hasFocus) {
            this.hasFocus = this.audio.requestAudioFocus(this.focus) == 1;
        }
        if (this.hasFocus) {
            startSpeaker();
            return true;
        }
        toast("Audio is busy.");
        return false;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == Browser.PERMISSION) {
            this.panel.browser.allowedNow(results.length > 0 && results[0] == 0);
            return;
        }
        if (code == 89) {
            if (results.length <= 0 || results[0] != 0) {
                toast("You can still load sounds from files.");
            } else {
                toast("Microphone ready. Choose Load → Microphone again.");
            }
        }
    }

    /** Plays one step's sound (a Bitey cell: bite + 1) once. */
    void taste(int cell) {
        if (!this.foreground || !this.files.ready || !focusAudio()) {
            return;
        }
        // the engine already has the song (Panel.update keeps it current): a tap only flags the bite
        this.speaker.engine.bites.tap(cell);
    }

    void audition(int pad) {
        if (!this.foreground || !this.files.ready || !focusAudio()) {
            return;
        }
        this.speaker.engine.drums.audition(pad);
    }

    void update(Music music) {
        if (music.live >= 0 || music.run) {
            if ((Ivory.wantsIvory(music.patch) && Ivory.notes == null) || (Ivory.wantsTines(music.patch) && Ivory.tines == null)) {
                toast("The piano is loading. Try again in a moment.");
                music.live = -1;
                music.run = false;
                return;
            } else if (!focusAudio()) {
                music.run = false;
                music.live = -1;
                return;
            }
        }
        if (this.speaker != null) {
            this.speaker.engine.input = new Music(music).ready();
        }
    }

    /** The audio thread: renders blocks of burst frames into an AudioTrack (float if the device takes it, else 16-bit). */
    class Speaker extends Thread {
        final int burst;
        /** The engine; replaced by a fresh one if it ever goes wrong (see run). */
        volatile Engine engine;
        volatile boolean running;

        Speaker(int sr, int burst) {
            super("Bitey audio");
            this.running = true;
            this.engine = new Engine(sr);
            this.burst = burst;
        }

        /** An AudioTrack for the output: float if it takes it, else 16-bit; null when neither opens. */
        private AudioTrack open(int sr, boolean floats) {
            int encoding = floats ? 4 : 2;
            int frameBytes = floats ? 8 : 4;
            try {
                int min = AudioTrack.getMinBufferSize(sr, 12, encoding);
                if (min <= 0) {
                    return null;
                }
                AudioFormat format = new AudioFormat.Builder().setSampleRate(sr).setChannelMask(12).setEncoding(encoding).build();
                AudioTrack.Builder builder = new AudioTrack.Builder().setAudioAttributes(Main.attributes()).setAudioFormat(format).setBufferSizeInBytes(Math.max(min, this.burst * frameBytes * 8)).setTransferMode(1);
                AudioTrack track;
                try {
                    track = builder.setPerformanceMode(1).build();
                } catch (Exception e) {
                    track = builder.setPerformanceMode(0).build();
                }
                if (track.getState() != 1) {
                    track.release();
                    return null;
                }
                return track;
            } catch (Exception e) {
                return null;
            }
        }

        @Override
        public void run() {
            // Rewritten by hand from the 0.8.1 bytecode (no decompiler could rebuild this method).
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
            AudioTrack track = null;
            try {
                int sr = this.engine.sr;
                boolean floats = true;
                track = open(sr, true);
                if (track == null) {
                    floats = false;
                    track = open(sr, false);
                }
                if (track == null) {
                    throw new IOException("AudioTrack");
                }
                int bufferFrames = this.burst * 3;
                track.setBufferSizeInFrames(bufferFrames);
                int n = this.burst * 2;
                float[] mix = new float[n];
                short[] pcm = new short[this.burst * 2];
                boolean playing = false;
                int quiet = 0;
                int blocks = 0;
                int underruns = 0;
                // the output can go away under the track (headphones or a Bluetooth speaker connected or gone):
                // then the track is opened again on the new output and the music goes on, a few times in a row
                int reopened = 0;
                while (this.running) {
                    Music music = this.engine.input;
                    boolean busy = this.engine.drums.pads.get() != 0 || this.engine.drums.playing || this.engine.bites.taps.get() != 0L || this.engine.bites.sounding;
                    boolean silent = !music.run && music.live < 0 && !busy;
                    // after a tap the track stays open for 30 s, so the next tap sounds at once
                    if (silent && (!playing || quiet > sr * 30)) {
                        if (playing) {
                            track.pause();
                            track.flush();
                            playing = false;
                        }
                        try {
                            Thread.sleep(4L);
                        } catch (InterruptedException e) {
                        }
                    } else {
                        if (!playing) {
                            track.play();
                            quiet = 0;
                            playing = true;
                        }
                        quiet = silent ? quiet + this.burst : 0;
                        this.engine.render(mix, this.burst);
                        // a broken number (NaN, infinity) must never reach the speaker: a float track plays it as
                        // a roar. The block goes silent and a fresh engine takes over with the same song.
                        float check = 0.0f;
                        for (int k = 0; k < n; k++) {
                            check += mix[k] * 0.0f;
                        }
                        if (check != 0.0f) {
                            java.util.Arrays.fill(mix, 0.0f);
                            Engine fresh = new Engine(sr);
                            fresh.input = this.engine.input;
                            fresh.bites.sweep = this.engine.bites.sweep;
                            this.engine = fresh;
                        }
                        if (!floats) {
                            Engine.quantize(mix, pcm, this.burst, this.engine.dither);
                        }
                        int i = 0;
                        while (i < n && this.running) {
                            int written = floats ? track.write(mix, i, n - i, 0) : track.write(pcm, i, n - i, 0);
                            if (written <= 0) {
                                if (reopened >= 3) {
                                    throw new IOException("AudioTrack " + written);
                                }
                                reopened++;
                                try {
                                    track.release();
                                } catch (Exception e) {
                                }
                                track = open(sr, floats);
                                if (track == null) {
                                    throw new IOException("AudioTrack reopen");
                                }
                                bufferFrames = this.burst * 3;
                                track.setBufferSizeInFrames(bufferFrames);
                                underruns = 0;
                                blocks = 0;
                                track.play();
                                break;
                            }
                            i += written;
                        }
                        if (i >= n) {
                            reopened = 0;
                        }
                        // an underrun is a crackle: on the first one the buffer grows a burst at once (up to 8)
                        blocks++;
                        if (blocks == 16) {
                            int count = track.getUnderrunCount();
                            if (count > underruns && bufferFrames < this.burst * 8) {
                                bufferFrames += this.burst;
                                track.setBufferSizeInFrames(bufferFrames);
                            }
                            blocks = 0;
                            underruns = count;
                        }
                    }
                }
            } catch (Exception e) {
                if (this.running) {
                    Main.this.runOnUiThread(new Runnable() {
                        @Override
                        public final void run() {
                            Main.Speaker.this.failed();
                        }
                    });
                }
            } finally {
                this.running = false;
                if (track != null) {
                    try {
                        track.pause();
                        track.flush();
                    } catch (Exception e) {
                    }
                    track.release();
                }
            }
        }


        void failed() {
            Main.this.toast("Audio is not available. Try again.");
        }
    }

    void toast(String text) {
        Toast.makeText(this, text, 0).show();
    }

    /** Choose a sound for a pad (0–7) or Bitey (8): the app's own sample browser. */
    void pick(int pad) {
        if (!this.files.ready || this.files.busy >= 0) {
            toast("Wait until the sound is ready.");
            return;
        }
        this.panel.browser.open(pad);
        this.panel.invalidate();
    }

    /** Android's own file picker (the browser's "Files app"). */
    void systemPick(int pad) {
        if (!this.files.ready || this.files.busy >= 0) {
            toast("Wait until the sound is ready.");
            return;
        }
        this.targetPad = pad;
        try {
            startActivityForResult(new Intent("android.intent.action.OPEN_DOCUMENT").setType("audio/*").addCategory("android.intent.category.OPENABLE"), 53);
        } catch (ActivityNotFoundException e) {
            this.targetPad = -1;
            toast("No file picker found.");
        }
    }

    /** The browser's "+ Add a folder": Android's folder picker (request 54). */
    void addFolder() {
        try {
            startActivityForResult(new Intent("android.intent.action.OPEN_DOCUMENT_TREE"), 54);
        } catch (ActivityNotFoundException e) {
            toast("No folder picker found.");
        }
    }

    /** A chosen sound goes onto its pad (or into Bitey) through the usual import, and that screen shows. */
    void installPicked(int pad, Uri uri) {
        if (!this.files.ready || this.files.busy >= 0) {
            toast("Wait until the sound is ready.");
            return;
        }
        this.panel.sampler = pad == 8;
        this.panel.drums = pad != 8;
        this.panel.tape = false;
        if (pad != 8) {
            this.panel.box2.selected = pad;
        }
        this.files.install(pad, uri);
        this.panel.invalidate();
    }

    /** The browser's preview: plays a prepared sound in the pad's channel (0–7) or Bitey's bus (8). */
    boolean listen(int target, Sample sound) {
        if (!this.foreground || !this.files.ready || !focusAudio()) {
            return false;
        }
        Engine engine = this.speaker.engine;
        engine.drums.listen.stop();
        engine.bites.listen.stop();
        if (target == 8) {
            engine.bites.listen.play(sound);
        } else {
            engine.drums.listenPad = target;
            engine.drums.listen.play(sound);
        }
        return true;
    }

    /** Stops the browser's preview. */
    void hush() {
        if (this.speaker != null) {
            this.speaker.engine.drums.listen.stop();
            this.speaker.engine.bites.listen.stop();
        }
    }

    void export(boolean midi) {
        if (!this.files.ready || this.files.busy >= 0) {
            toast("Wait until the sound is ready.");
            return;
        }
        if (!this.panel.song.hasNotes()) {
            toast("The pattern is empty.");
            return;
        }
        this.pending = new Music(this.panel.song);
        Intent intent = new Intent("android.intent.action.CREATE_DOCUMENT").addCategory("android.intent.category.OPENABLE");
        intent.setType(midi ? "audio/midi" : "audio/wav");
        intent.putExtra("android.intent.extra.TITLE", "Bitey-" + Music.N[this.pending.key] + "-" + this.pending.bpm + "bpm" + (midi ? ".mid" : ".wav"));
        try {
            startActivityForResult(intent, midi ? 2 : 1);
        } catch (ActivityNotFoundException e) {
            toast("No file picker found.");
        }
    }

    /** Saves the whole song (every bounced part with its tails) as one WAV. */
    void exportSong() {
        Tape tape = this.panel.song.tape;
        if (tape.isEmpty()) {
            toast("Bounce a part first.");
            return;
        }
        this.pendingTape = tape;
        Intent intent = new Intent("android.intent.action.CREATE_DOCUMENT").addCategory("android.intent.category.OPENABLE");
        intent.setType("audio/wav");
        intent.putExtra("android.intent.extra.TITLE", "Bitey-song-" + Music.N[this.panel.song.key] + "-" + tape.parts[0].bpm + "bpm.wav");
        try {
            startActivityForResult(intent, 3);
        } catch (ActivityNotFoundException e) {
            toast("No file picker found.");
        }
    }

    @Override
    public void onActivityResult(final int request, int result, Intent intent) {
        super.onActivityResult(request, result, intent);
        if (request == 3) {
            final Tape tape = this.pendingTape != null ? this.pendingTape : this.panel.song.tape;
            this.pendingTape = null;
            if (tape.isEmpty() || intent == null || result != -1 || intent.getData() == null) {
                return;
            }
            final Uri uri = intent.getData();
            SampleFiles.worker.execute(new Runnable() {
                @Override
                public final void run() {
                    Main.this.writeSong(tape, uri);
                }
            });
            return;
        }
        if (request == 54) {
            if (result == -1 && intent != null && intent.getData() != null) {
                this.panel.browser.added(intent.getData());
            }
            return;
        }
        if (request == 53) {
            int pad = this.targetPad;
            this.targetPad = -1;
            if (pad >= 0 && pad <= 8 && result == -1 && intent != null && intent.getData() != null) {
                Uri uri = intent.getData();
                // kept readable, so it can show up in the browser's Recent
                try {
                    getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    this.panel.browser.remember(uri, files.name(uri), -1);
                } catch (Exception e) {
                    // a picker that gives no lasting permission: used once, not kept in Recent
                }
                installPicked(pad, uri);
            }
            return;
        }
        final Music music = this.pending;
        this.pending = null;
        if (music == null || intent == null || result != -1 || intent.getData() == null) {
            return;
        }
        final Uri data = intent.getData();
        SampleFiles.worker.execute(new Runnable() {
            @Override
            public final void run() {
                Main.this.writeExport(music, data, request);
            }
        });
    }

    void writeExport(Music music, Uri uri, final int request) {
        try {
            if (music.beat.samples[0] == null) {
                music.beat.samples = (Sample[]) this.files.current.clone();
            }
            if (music.bites.sample == null) {
                music.bites.sample = this.files.bite;
            }
            BufferedOutputStream out = new BufferedOutputStream(getContentResolver().openOutputStream(uri));
            try {
                if (request == 2) {
                    Export.midi(music, out);
                } else {
                    if (Ivory.wantsTines(music.patch) && Ivory.tines == null) {
                        Ivory.readTines(getAssets().open("tines.bin"));
                    }
                    if (Ivory.wantsIvory(music.patch) && Ivory.notes == null) {
                        Ivory.read(getAssets().open("ivory.bin"));
                    }
                    Export.wav(music, out);
                }
                out.close();
                runOnUiThread(new Runnable() {
                    @Override
                    public final void run() {
                        Main.this.exported(request);
                    }
                });
            } finally {
            }
        } catch (Exception e) {
            runOnUiThread(new Runnable() {
                @Override
                public final void run() {
                    Main.this.exportFailed();
                }
            });
        }
    }

    void writeSong(Tape tape, Uri uri) {
        try {
            BufferedOutputStream out = new BufferedOutputStream(getContentResolver().openOutputStream(uri));
            tape.wav(out);
            out.close();
            runOnUiThread(new Runnable() {
                @Override
                public final void run() {
                    Main.this.toast("Song saved.");
                }
            });
        } catch (Exception e) {
            runOnUiThread(new Runnable() {
                @Override
                public final void run() {
                    Main.this.exportFailed();
                }
            });
        }
    }

    void exported(int request) {
        toast(request == 2 ? "MIDI saved." : "WAV saved.");
    }

    void exportFailed() {
        toast("Saving failed.");
    }
}
