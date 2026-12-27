package hr.sedam.music;

import android.media.AudioRecord;
import android.os.SystemClock;
import java.util.concurrent.Callable;

/** Bitey's 6-second microphone take. */
final class Mic {
    final Main app;
    volatile boolean discard;
    volatile boolean open;
    volatile int progress;
    volatile boolean stop;

    Mic(Main main) {
        this.app = main;
    }

    void cancel() {
        if (this.open) {
            this.discard = true;
            this.stop = true;
        }
    }

    void tap() {
        if (this.open) {
            this.stop = true;
            return;
        }
        if (!this.app.files.ready || this.app.files.busy >= 0) {
            return;
        }
        if (this.app.checkSelfPermission("android.permission.RECORD_AUDIO") != 0) {
            this.app.requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, 89);
            return;
        }
        this.app.panel.stop();
        this.app.stopSpeaker();
        this.progress = 0;
        this.discard = false;
        this.stop = false;
        this.open = true;
        this.app.panel.invalidate();
        new Thread(new Runnable() {
            @Override
            public final void run() {
                Mic.this.record();
            }
        }, "BiteyMic").start();
    }

    /** Records up to 6 s of mono 48 kHz on its own thread, until stop. */
    public void record() {
        // Rewritten by hand from the 0.8.1 bytecode (no decompiler could rebuild this method).
        final float[] data = new float[288000];
        AudioRecord recorder = null;
        int n;
        try {
            recorder = new AudioRecord(1, 48000, 16, 2, Math.max(8192, AudioRecord.getMinBufferSize(48000, 16, 2) * 2));
            if (!this.stop) {
                recorder.startRecording();
            }
            short[] buffer = new short[960];
            long start = SystemClock.elapsedRealtime();
            int count = 0;
            while (!this.stop && count < 288000 && SystemClock.elapsedRealtime() < start + 6900) {
                int read = recorder.read(buffer, 0, Math.min(288000 - count, 960), 1);
                if (read < 0) {
                    break;
                }
                if (read == 0) {
                    Thread.sleep(6L);
                } else {
                    for (int i = 0; i < read; i++) {
                        data[count] = buffer[i] / 32768.0f;
                        count++;
                    }
                    this.progress = count / 48;
                }
            }
            try {
                recorder.stop();
            } catch (Exception e) {
            }
            recorder.release();
            n = count;
        } catch (Exception e2) {
            if (recorder != null) {
                try {
                    recorder.stop();
                } catch (Exception e3) {
                }
                recorder.release();
            }
            n = 0;
        }
        final int length = n;
        this.app.runOnUiThread(new Runnable() {
            @Override
            public final void run() {
                Mic.this.recorded(length, data);
            }
        });
    }

    /** Back on the UI thread: a take shorter than 50 ms counts as no take. */
    void recorded(int frames, float[] data) {
        this.open = false;
        if (this.app.isDestroyed()) {
            return;
        }
        this.app.panel.invalidate();
        if (this.discard || !this.app.foreground) {
            return;
        }
        if (frames < 2400) {
            this.app.toast("Nothing recorded. Check the microphone.");
        } else {
            this.app.files.setBite(new Callable() {
                @Override
                public final Object call() throws Exception {
                    Sample prepare;
                    prepare = Sample.prepare("Microphone", data, frames, 1, 48000, false);
                    return prepare;
                }
            });
        }
    }
}
