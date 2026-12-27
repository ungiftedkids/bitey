package hr.sedam.music;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;

import android.os.Looper;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.robolectric.Shadows.shadowOf;

/**
 * The Song screen: Bounce makes a part (the loop through the whole engine and master, then its tail ringing out),
 * the parts play one after another with their tails over the seams, the loop starts on the very frame the song
 * ends, a part can be played from its start, the song saves as one WAV and stays on the phone; Bounce, New part,
 * hold (Edit steps, Copy, Delete) and Undo work as the screen says.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SongTest {
    static final int R = Tape.RATE;

    static Main app() throws Exception {
        Main a = Robolectric.buildActivity(Main.class).setup().get();
        long deadline = System.currentTimeMillis() + 60000;
        while ((!a.files.ready || Ivory.notes == null || Ivory.tines == null || a.panel.song.beat.hot == null) && System.currentTimeMillis() < deadline) {
            a.panel.update();
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(50);
        }
        assertTrue("samples did not load", a.files.ready && a.panel.song.beat.hot != null);
        return a;
    }

    static float rms(short[] pcm, int from, int to) {
        double sum = 0;
        for (int i = from * 2; i < to * 2; i++) {
            sum += (double) pcm[i] * pcm[i];
        }
        return (float) Math.sqrt(sum / Math.max(1, (to - from) * 2)) / 32768.0f;
    }

    /** Engine output for {@code frames} frames, playing {@code song}. */
    static float[] play(Music song, int frames) {
        Engine engine = new Engine(R);
        engine.input = new Music(song).ready();
        float[] out = new float[frames * 2];
        float[] block = new float[1024];
        for (int done = 0; done < frames; ) {
            int n = Math.min(512, frames - done);
            engine.render(block, n);
            System.arraycopy(block, 0, out, done * 2, n * 2);
            done += n;
        }
        return out;
    }

    static double correlation(double[] a, double[] b) {
        double ma = 0;
        double mb = 0;
        for (int i = 0; i < a.length; i++) {
            ma += a[i] / a.length;
            mb += b[i] / b.length;
        }
        double ab = 0;
        double aa = 0;
        double bb = 0;
        for (int i = 0; i < a.length; i++) {
            ab += (a[i] - ma) * (b[i] - mb);
            aa += (a[i] - ma) * (a[i] - ma);
            bb += (b[i] - mb) * (b[i] - mb);
        }
        return ab / Math.sqrt(aa * bb + 1.0e-30);
    }

    @Test
    public void song() throws Exception {
        Main a = app();
        Music loop = new Music(a.panel.song);
        assertTrue(loop.hasNotes());

        // a part: the loop's exact length, then a tail that rings out and dies away
        long t0 = System.currentTimeMillis();
        Tape.Part first = Tape.bounce(loop, 1L);
        System.out.printf("bounce of %s at %d bpm: %d ms%n", first.bars(), loop.bpm, System.currentTimeMillis() - t0);
        assertEquals(loop.frames(R), first.frames);
        assertEquals(loop.total(), first.ticks);
        int tail = first.length() - first.frames;
        float body = rms(first.pcm, 0, first.frames);
        float ring = rms(first.pcm, first.frames, first.frames + R / 10);
        float last = rms(first.pcm, first.length() - R / 100, first.length());
        System.out.printf("part: %d frames + tail %.2f s; level %.3f, tail starts %.4f, ends %.6f%n", first.frames, tail / (float) R, body, ring, last);
        assertTrue("no tail", tail > R / 20);
        assertTrue("tail too long", tail <= Tape.TAIL);
        assertTrue("silent part", body > 0.02f);
        assertTrue("the tail does not ring", ring > 1.0e-3f);
        assertTrue("the tail does not die away", last < ring * 0.1f);
        for (short s : first.pcm) {
            assertTrue("clipped", Math.abs((int) s) < 32767);
        }

        // a second part: the same loop with fewer steps, a different tempo
        Music next = new Music(loop);
        java.util.Arrays.fill(next.beat.steps, 256, 512, 0);
        next.bpm = loop.bpm + 10;
        Tape.Part second = Tape.bounce(next, 2L);
        assertEquals(next.frames(R), second.frames);
        Tape tape = Tape.EMPTY.add(first).add(second);
        assertEquals(first.frames + second.frames, tape.length());
        assertEquals(first.frames, tape.starts[1]);
        assertEquals(Math.max(first.length(), first.frames + second.length()), tape.end);

        // the seam: the first part's tail rings over the start of the second
        float[] lr = new float[2];
        double withTail = 0;
        double without = 0;
        for (int i = 0; i < R / 20; i++) {
            tape.read(first.frames + i, 0, lr);
            float x = lr[0];
            tape.read(first.frames + i, 1, lr);
            withTail += Math.abs(x - lr[0]);
            without += Math.abs(lr[0] - second.pcm[i * 2] / 32768.0f);
        }
        System.out.printf("seam: the tail adds %.4f on average over 50 ms%n", withTail / (R / 20));
        assertTrue("no tail over the seam", withTail > 0);
        assertTrue("part B is not read as bounced", without < 1.0e-6);

        // Play song: the tape as bounced, then the loop from its top on the very frame the song ends
        Music song = new Music(loop);
        // dry chords for the timing checks: the chords' free-running chorus would blur the comparison
        song.fx = 0;
        song.tape = tape;
        song.part = 0;
        song.cue = 1;
        song.run = true;
        int span = tape.length() + R;
        float[] out = play(song, span);
        float worst = 0;
        for (int i = 0; i < tape.length(); i++) {
            tape.read(i, 0, lr);
            float d = Math.abs(out[i * 2] - Tape.soft(lr[0]));
            worst = Math.max(worst, d);
        }
        System.out.printf("song as bounced: worst difference %.6f%n", worst);
        assertTrue("the song does not play as bounced", worst < 1.0e-4f);
        Music alone = new Music(loop);
        alone.fx = 0;
        alone.run = true;
        float[] plain = play(alone, R);
        // the loop on top of the song's last tail: on the same frame as the loop alone (its sound differs only by
        // the master's free-running wow and chorus, which kept turning while the song played)
        int bestLag = 0;
        double best = Double.MAX_VALUE;
        for (int lag = -200; lag <= 2400; lag++) {
            double d = 0;
            for (int j = 0; j < R / 4; j += 3) {
                int at = tape.length() + j + lag;
                tape.read(at, 0, lr);
                d += Math.abs(out[at * 2] - Tape.soft(lr[0] + plain[j * 2]));
            }
            if (d < best) {
                best = d;
                bestLag = lag;
            }
        }
        // and exactly: a silent song of the same length, then the loop, plus the tape is what plays
        Music hush = new Music(song);
        hush.tape = Tape.EMPTY.add(new Tape.Part(new short[tape.length() * 2], tape.length(), first.ticks + second.ticks, loop.bpm, first.state, 9L));
        float[] quiet = play(hush, span);
        worst = 0;
        for (int at = 0; at < span; at++) {
            tape.read(at, 0, lr);
            worst = Math.max(worst, Math.abs(out[at * 2] - Math.max(-1.0f, Math.min(1.0f, Tape.soft(quiet[at * 2] + lr[0])))));
        }
        System.out.printf("the loop after the song: %d frames off the loop alone; song + loop vs both apart: %.6f%n", bestLag, worst);
        assertEquals("the loop does not start where the song ends", 0, bestLag);
        assertTrue("the loop after the song is not the loop", worst < 1.0e-4f);
        int startsAt = -1;
        for (int i = 0; i < span && startsAt < 0; i++) {
            tape.read(i, 0, lr);
            if (Math.abs(out[i * 2] - Tape.soft(lr[0])) > 1.0e-4f) {
                startsAt = i;
            }
        }
        System.out.printf("the loop starts at frame %d, the song ends at %d%n", startsAt, tape.length());
        assertTrue(startsAt >= tape.length() && startsAt < tape.length() + R / 50);

        // a tap on B plays from B (A's tail is not heard there)
        song.part = 1;
        song.cue = 2;
        out = play(song, R / 2);
        worst = 0;
        for (int i = 0; i < R / 2; i++) {
            tape.read(tape.starts[1] + i, 1, lr);
            worst = Math.max(worst, Math.abs(out[i * 2] - Tape.soft(lr[0])));
        }
        assertTrue("B does not play from its start: " + worst, worst < 1.0e-4f);

        // the loop after the song has no steps: the song plays to its end (tails and all), then nothing rolls on
        // and the engine rests (exact zeros), with no screen needed to press Stop
        Music ends = new Music(song);
        ends.clearSteps();
        ends.part = 0;
        ends.cue = 3;
        assertFalse(ends.hasNotes());
        out = play(ends, tape.end + R);
        float after = 0;
        for (int i = (tape.end + R / 2 + R / 10) * 2; i < out.length; i++) {
            after = Math.max(after, Math.abs(out[i]));
        }
        System.out.printf("an empty loop after the song: %.1e after its end%n", after);
        assertEquals("an empty loop rolls on after the song", 0.0f, after, 0.0f);

        // the whole song as one WAV: every part and the last tail
        ByteArrayOutputStream wav = new ByteArrayOutputStream();
        tape.wav(wav);
        assertEquals(44 + tape.end * 4, wav.size());

        // on the phone: stored, listed, read back the same; parts taken off are deleted
        File dir = Files.createTempDirectory("song").toFile();
        Tape.store(dir, first);
        Tape.store(dir, second);
        Tape.order(dir, tape);
        Tape back = Tape.load(dir);
        assertEquals(2, back.parts.length);
        assertArrayEquals(first.pcm, back.parts[0].pcm);
        assertArrayEquals(second.pcm, back.parts[1].pcm);
        assertArrayEquals(first.state, back.parts[0].state);
        assertEquals(second.bpm, back.parts[1].bpm);
        assertEquals(second.ticks, back.parts[1].ticks);
        assertEquals(tape.end, back.end);
        Tape.order(dir, tape.without(1L));
        assertFalse(new File(dir, "part1.bin").exists());
        assertEquals(1, Tape.load(dir).parts.length);
        assertEquals(2L, Tape.load(dir).parts[0].id);
    }

    @Test
    public void songs() throws Exception {
        // Save as / Open: a song on the phone holds the state, the sounds and the parts, and comes back the same
        File files = Files.createTempDirectory("files").toFile();
        Music loop = new Music();
        loop.beat.groove(0);
        loop.bpm = 97;
        Tape.Part part = new Tape.Part(new short[4800], 2400, 1920, 97, loop.save(), 5L);
        Tape.store(Tape.folder(files), part);
        Tape.order(Tape.folder(files), Tape.EMPTY.add(part));
        java.nio.file.Files.write(new File(files, "pad3.pcm").toPath(), new byte[]{1, 2, 3});
        int[] state = loop.save();
        Songs.store(files, Songs.fresh(files), state, 3, true);
        assertEquals(1, Songs.list(files)[0]);
        // the song being played changes: another pad, no parts, another tempo
        java.nio.file.Files.write(new File(files, "pad5.pcm").toPath(), new byte[]{9});
        new File(files, "pad3.pcm").delete();
        Tape.order(Tape.folder(files), Tape.EMPTY);
        Songs.store(files, Songs.fresh(files), Music.from(state).save(), 0, false);
        assertEquals(2, Songs.list(files).length);
        // open Song 1: its sounds and parts are back, the others gone
        Songs.State back = Songs.bring(files, 1);
        assertArrayEquals(state, back.state);
        assertEquals(3, back.drum);
        assertTrue(back.hold);
        assertArrayEquals(new byte[]{1, 2, 3}, java.nio.file.Files.readAllBytes(new File(files, "pad3.pcm").toPath()));
        assertFalse(new File(files, "pad5.pcm").exists());
        Tape tape = Tape.load(Tape.folder(files));
        assertEquals(1, tape.parts.length);
        assertEquals(5L, tape.parts[0].id);
        assertEquals(97, Music.from(back.state).bpm);
        // kept again under the same number: still two songs
        Songs.store(files, 1, back.state, 3, true);
        assertEquals(2, Songs.list(files).length);
    }

    @Test
    public void keys() throws Exception {
        Main a = app();
        Panel p = a.panel;
        SongPanel deck = p.deck;
        // Bounce: part A on the song, saved on the phone; the steps stay
        deck.bounce();
        long deadline = System.currentTimeMillis() + 60000;
        while (deck.bouncing && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(50);
        }
        int[] steps = p.song.save();
        assertEquals(1, p.song.tape.parts.length);
        assertTrue(p.song.hasNotes());
        SampleFiles.worker.submit(() -> null).get();
        assertEquals(1, Tape.load(Tape.folder(a.getFilesDir())).parts.length);
        // New part: no steps anywhere, the sounds and tempo stay
        int bpm = p.song.bpm;
        deck.fresh();
        assertFalse(p.song.hasNotes());
        assertEquals(bpm, p.song.bpm);
        // hold A: its menu opens; Edit steps brings its steps back; Undo puts the empty ones back
        deck.holdPart = 0;
        deck.holdID = 0;
        deck.hold.run();
        assertEquals(0, p.menu);  // held: the part lifts; its menu opens when the finger lets go
        deck.lift(0);
        assertEquals(14, p.menu);
        deck.choose(0);
        assertEquals(0, p.menu);
        assertArrayEquals(steps, p.song.save());
        deck.back();
        assertFalse(p.song.hasNotes());
        // Undo again: the cleared steps are back; again: A is off the song (and off the phone)
        deck.back();
        assertArrayEquals(steps, p.song.save());
        // Copy A: A and its copy; Delete A: the copy is left; Undo puts A back first; Undo takes the copy off
        long first = p.song.tape.parts[0].id;
        deck.chosen = 0;
        deck.choose(1);
        assertEquals(2, p.song.tape.parts.length);
        long copy = p.song.tape.parts[1].id;
        assertTrue(copy != first);
        assertEquals(p.song.tape.parts[0].frames, p.song.tape.parts[1].frames);
        deck.chosen = 0;
        deck.choose(2);
        assertEquals(1, p.song.tape.parts.length);
        assertEquals(copy, p.song.tape.parts[0].id);
        SampleFiles.worker.submit(() -> null).get();
        assertEquals(1, Tape.load(Tape.folder(a.getFilesDir())).parts.length);
        deck.back();
        assertEquals(first, p.song.tape.parts[0].id);
        assertEquals(copy, p.song.tape.parts[1].id);
        SampleFiles.worker.submit(() -> null).get();
        assertEquals(2, Tape.load(Tape.folder(a.getFilesDir())).parts.length);
        // Move: A dragged after its copy swaps them; Undo puts A back in its place
        deck.moveTo(0, 2);
        assertEquals(copy, p.song.tape.parts[0].id);
        assertEquals(first, p.song.tape.parts[1].id);
        deck.back();
        assertEquals(first, p.song.tape.parts[0].id);
        assertEquals(copy, p.song.tape.parts[1].id);
        // dropped where it already is: nothing changes, nothing to take back
        int steps0 = deck.undo.size();
        deck.moveTo(0, 1);
        assertEquals(steps0, deck.undo.size());
        deck.back();
        assertEquals(1, p.song.tape.parts.length);
        deck.back();
        assertTrue(p.song.tape.isEmpty());
        SampleFiles.worker.submit(() -> null).get();
        assertEquals(0, Tape.load(Tape.folder(a.getFilesDir())).parts.length);
        // Play on the Song screen plays the song; Stop stops it
        deck.bounce();
        while (deck.bouncing && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(50);
        }
        p.tape = true;
        p.transport();
        assertTrue(p.song.run);
        assertEquals(0, p.song.part);
        p.transport();
        assertFalse(p.song.run);
        assertEquals(-1, p.song.part);
        // after a restart the history is empty: Undo deletes no part
        deck.undo.clear();
        assertNull(deck.undoText());
        deck.back();
        assertEquals(1, p.song.tape.parts.length);
    }
}
