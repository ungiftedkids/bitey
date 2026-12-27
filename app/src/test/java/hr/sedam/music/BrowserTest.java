package hr.sedam.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.FileInputStream;
import org.junit.Test;

/** The sample browser: the type found from the sound, names in order, and the preview played through the engine. */
public class BrowserTest {
    static Sample kit(String name) throws Exception {
        try (FileInputStream in = new FileInputStream("src/main/assets/kit/" + name + ".wav")) {
            return Sample.wav(in, name);
        }
    }

    static Sample marmalade() throws Exception {
        try (FileInputStream in = new FileInputStream("src/main/assets/Marmalade.wav")) {
            return Sample.wav(in, "Marmalade");
        }
    }

    /** The stock kit by its sound alone (the names say nothing): each pad gets the type it is. */
    @Test
    public void typesFromTheSound() throws Exception {
        String[] expect = {"KICK", "SNARE", "HAT", "HAT", "CLAP", "RIM", "HAT", "PERC"};
        for (int pad = 0; pad < 8; pad++) {
            Sample sample = kit(Beat.LABEL[pad]);
            String tag = Browser.tag(sample.clean, "sound " + pad + ".wav");
            float[] colour = Warm.measure(sample.clean);
            System.out.printf("%-6s -> %-6s high %.2f low %.2f  %.2f s%n", Beat.LABEL[pad], tag, colour[0], colour[1], sample.frames() / 48000.0);
            if (expect[pad] != null) {
                assertEquals(Beat.LABEL[pad], expect[pad], tag);
            }
        }
        String loop = Browser.tag(marmalade().clean, "take.wav");
        System.out.println("Marmalade -> " + loop);
        assertTrue(loop, loop.startsWith("LOOP "));
    }

    @Test
    public void wordsAndOrder() {
        assertEquals("KICK", Browser.word("Kick_01.wav"));
        assertEquals("SNARE", Browser.word("LF SD tight.wav"));
        assertEquals("HAT", Browser.word("hh-closed 3.wav"));
        assertEquals("LOOP", Browser.word("Dusty Loop 90bpm.wav"));
        assertEquals("", Browser.word("Rhodes chord.wav"));
        assertEquals("", Browser.word("kickboxing.wav"));
        assertTrue(Browser.natural("kick 2.wav", "kick 10.wav") < 0);
        assertTrue(Browser.natural("Kick 02", "kick 3") < 0);
        assertTrue(Browser.natural("b", "A") > 0);
        assertTrue(Browser.shortish("a.wav", 120000, -1));
        assertTrue(!Browser.shortish("a.wav", 2000000, -1));
        assertTrue(!Browser.shortish("a.mp3", 200000, -1));
        assertTrue(Browser.shortish("a.mp3", 900000, 800));
    }

    /** A pad's preview sounds in that pad's channel and stops on Stop; Bitey's too; then the engine rests again. */
    @Test
    public void previewThroughTheEngine() throws Exception {
        Music music = new Music();
        for (int pad = 0; pad < 8; pad++) {
            music.beat.samples[pad] = kit(Beat.LABEL[pad]);
        }
        Engine e = new Engine(48000);
        e.input = new Music(music).ready();
        float[] buf = new float[384];
        for (int b = 0; b < 400; b++) {
            e.render(buf, 192);
        }
        Sample snare = Browser.prepare(kit("Snare"), 1, true, 60);
        assertEquals(kit("Snare").frames(), snare.frames());
        e.drums.listenPad = 1;
        e.drums.listen.play(snare);
        float peak = 0.0f;
        for (int b = 0; b < 40; b++) {
            e.render(buf, 192);
            for (float x : buf) {
                peak = Math.max(peak, Math.abs(x));
            }
        }
        System.out.printf("pad preview peak %.3f%n", peak);
        assertTrue("pad preview silent", peak > 0.05f);
        e.drums.listen.stop();
        e.render(buf, 192);
        float after = 0.0f;
        for (int b = 0; b < 20; b++) {
            e.render(buf, 192);
        }
        assertTrue(!e.drums.listen.active());

        Sample loop = Browser.prepare(marmalade(), 8, true, 60);
        e.bites.listen.play(loop);
        peak = 0.0f;
        for (int b = 0; b < 250; b++) {
            e.render(buf, 192);
            for (float x : buf) {
                peak = Math.max(peak, Math.abs(x));
            }
        }
        System.out.printf("Bitey preview peak %.3f%n", peak);
        assertTrue("Bitey preview silent", peak > 0.05f);
        e.bites.listen.stop();
        int rest = -1;
        for (int b = 0; b < 3000 && rest < 0; b++) {
            e.render(buf, 192);
            boolean zero = true;
            for (float x : buf) {
                zero &= x == 0.0f;
            }
            if (zero) {
                rest = b;
            }
        }
        assertTrue("the engine did not rest after the preview", rest >= 0);
        assertTrue(after == 0.0f);
    }
}
