package hr.sedam.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Live chords while the song plays land on the grid (16ths swung like the drums, 8ths above 100 bpm). */
public class LiveTest {
    static final int R = 48000;

    /** Plays the song with the chord pattern off; at {@code pressMs} a chord is pressed, released {@code holdMs} later. */
    static double[] play(int bpm, int style, double pressMs, double holdMs) {
        Music song = new Music();
        song.bpm = bpm;
        song.style = style;
        song.beat.soloOff |= 1; // the chord pattern is off: the keys are played live over the drums
        song.beat.drumVol = 0;
        song.run = true;
        Engine engine = new Engine(R);
        engine.input = new Music(song).ready();
        float[] out = new float[2];
        int press = (int) Math.round(pressMs * R / 1000);
        int lift = holdMs > 0 ? press + (int) Math.round(holdMs * R / 1000) : -1;
        double start = -1;
        double stop = -1;
        float level = 0;
        for (int f = 0; f < R * 3; f++) {
            if (f == press) {
                song.live = 10;
                song.trigger++;
                engine.input = new Music(song).ready();
            }
            if (f == lift) {
                song.live = -1;
                engine.input = new Music(song).ready();
            }
            engine.render(out, 1);
            float x = Math.abs(engine.space.L) + Math.abs(engine.space.R);
            if (start < 0 && x > 1.0e-5f) {
                start = f * 1000.0 / R;
            }
            level = Math.max(level * 0.9995f, x);
            if (start >= 0 && stop < 0 && f > press && f > lift && lift >= 0 && level < 0.05f * 0.2f && x < 1.0e-3f) {
                stop = f * 1000.0 / R;
            }
        }
        return new double[]{start, stop};
    }

    static double ms(double ticks, int bpm) {
        return ticks / (bpm * 8.0) * 1000.0;
    }

    @Test
    public void liveChordsLandOnTheGrid() {
        int bpm = 90;
        Beat beat = new Beat();
        double line1 = ms(beat.tick(1), bpm); // the second 16th, swung
        double line2 = ms(beat.tick(2), bpm);
        // a touch 30 ms after the bar line: plays at once
        double[] r = play(bpm, 0, 30, 0);
        System.out.printf("pressed at 30 ms, sounds at %.1f ms%n", r[0]);
        assertEquals(30, r[0], 4);
        // 80 ms after the line (past the window): waits for the next 16th
        r = play(bpm, 0, 80, 0);
        System.out.printf("pressed at 80 ms, sounds at %.1f ms (line %.1f)%n", r[0], line1);
        assertEquals(line1, r[0], 4);
        // just before a line: waits for it
        r = play(bpm, 0, line2 - 20, 0);
        System.out.printf("pressed at %.1f ms, sounds at %.1f ms (line %.1f)%n", line2 - 20, r[0], line2);
        assertEquals(line2, r[0], 4);
        // a quick tap (pressed and let go before its line) still sounds
        r = play(bpm, 0, 80, 40);
        System.out.printf("quick tap at 80 ms: sounds at %.1f ms%n", r[0]);
        assertEquals(line1, r[0], 4);
        // above 100 bpm the grid is 8ths
        r = play(120, 0, 120, 0);
        System.out.printf("120 bpm, pressed at 120 ms: sounds at %.1f ms (8th %.1f)%n", r[0], ms(240, 120));
        assertEquals(ms(240, 120), r[0], 4);
        // an arpeggio played live stays in step with the bar: its notes fall on 8ths of the song
        r = play(bpm, 2, 780, 0);
        double eighth = ms(240, bpm);
        double off = r[0] / eighth - Math.floor(r[0] / eighth + 0.5);
        System.out.printf("arp pressed at 780 ms: first note %.1f ms (%.2f of an 8th off the grid)%n", r[0], off);
        assertTrue(Math.abs(off) * eighth < 4);
    }
}
