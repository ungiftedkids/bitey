package hr.sedam.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The outboard rack: silent when fed nothing, stable, each reverb a tail of its own length, each delay on time. */
public class RackTest {
    private static final int SR = 48000;

    @Test
    public void silentInSilentOut() {
        for (int colour = 0; colour < 3; colour++) {
            Rack rack = new Rack(SR);
            for (int i = 0; i < SR; i++) {
                rack.process(colour, colour, 0, 0, 0, 0, 18000);
                assertEquals(0.0f, rack.L, 0.0f);
                assertEquals(0.0f, rack.R, 0.0f);
            }
        }
    }

    /** The decay (s to -60 dB, from 10 ms RMS windows) of each reverb after a 5 ms burst, and nothing blows up. */
    @Test
    public void reverbsRingAndDie() {
        String[] names = {"plate", "hall", "spring"};
        float[] rt = new float[3];
        for (int colour = 0; colour < 3; colour++) {
            Rack rack = new Rack(SR);
            int n = 8 * SR;
            float[] out = new float[n];
            int seed = 7;
            float loudest = 0;
            for (int i = 0; i < n; i++) {
                seed = seed * 1664525 + 1013904223;
                float x = i < 240 ? (seed >> 8) / 8388608.0f * 0.5f : 0.0f;
                rack.process(colour, colour, x, x, 0, 0, 18000);
                assertTrue(Float.isFinite(rack.L) && Float.isFinite(rack.R));
                out[i] = (rack.L + rack.R) * 0.5f;
                loudest = Math.max(loudest, Math.abs(out[i]));
            }
            double peak = 0;
            int peakAt = 0;
            int w = SR / 100;
            double[] level = new double[n / w];
            for (int k = 0; k < level.length; k++) {
                double sum = 0;
                for (int i = k * w; i < (k + 1) * w; i++) {
                    sum += out[i] * out[i];
                }
                level[k] = 10 * Math.log10(sum / w + 1e-30);
                if (level[k] > peak || k == 0) {
                    peak = Math.max(peak, level[k]);
                }
            }
            double top = -1e9;
            for (int k = 0; k < level.length; k++) {
                if (level[k] > top) {
                    top = level[k];
                    peakAt = k;
                }
            }
            int end = peakAt;
            while (end < level.length && level[end] > top - 60) {
                end++;
            }
            rt[colour] = (end - peakAt) * 0.01f;
            System.out.printf("%s: peak %.3f at %d ms, -60 dB after %.2f s%n", names[colour], loudest, peakAt * 10, rt[colour]);
            assertTrue(names[colour] + " is silent", loudest > 0.01f);
            assertTrue(names[colour] + " too loud", loudest < 1.0f);
            assertTrue(names[colour] + " never dies", end < level.length);
        }
        // the hall is the longest, the spring the shortest of the three
        assertTrue(rt[1] > rt[0]);
        assertTrue(rt[0] > 0.8f && rt[1] < 6.0f && rt[2] > 0.5f);
    }

    /** Each delay's first repeat lands on the time asked (the tape's second head on the whole time). */
    @Test
    public void delaysOnTime() {
        int time = 18000;
        for (int colour = 0; colour < 3; colour++) {
            Rack rack = new Rack(SR);
            float[] out = new float[3 * time];
            for (int i = 0; i < out.length; i++) {
                float x = i == 0 ? 1.0f : 0.0f;
                rack.process(colour, colour, 0, 0, x, x, time);
                assertTrue(Float.isFinite(rack.L));
                out[i] = rack.L + rack.R;
            }
            // the loudest moment in the second half of the first period up to past it
            int at = 0;
            for (int i = time / 2 + 2000; i < time + 2000; i++) {
                if (Math.abs(out[i]) > Math.abs(out[at])) {
                    at = i;
                }
            }
            System.out.printf("delay %d: repeat at %d (asked %d)%n", colour, at, time);
            assertTrue("delay " + colour + " repeat at " + at, Math.abs(at - time) < 900);
        }
    }

    /** The reverb and delay follow the colour until one is picked; the pick is saved with the song. */
    @Test
    public void pickedMachinesAreSaved() {
        Music music = new Music();
        music.beat.mode = 2;
        assertEquals(2, music.beat.reverbMachine());
        assertEquals(2, music.beat.delayMachine());
        music.beat.reverb = 0;
        music.beat.delay = 1;
        Music back = Music.from(music.save());
        assertEquals(0, back.beat.reverbMachine());
        assertEquals(1, back.beat.delayMachine());
        back.beat.mode = 0;
        assertEquals(1, back.beat.delayMachine());
        Music old = Music.from(java.util.Arrays.copyOf(music.save(), 800));
        assertEquals(2, old.beat.reverbMachine());
    }

    /**
     * The Keys' own reverb and delay: each sound of the effects dialog rings in the chords' own rack (the Master's
     * stays for Drums and Bitey), Dry rings nothing; old songs fold in (Room = reverb, Echo = delay, Chorus = chorus).
     */
    @Test
    public void keysOwnEffects() {
        float[] tails = new float[3];
        String[] names = {"dry", "reverb", "delay"};
        for (int k = 0; k < 3; k++) {
            Music m = new Music();
            m.effectsFrom(0, 0);
            if (k == 1) {
                m.rev = 60;
            } else if (k == 2) {
                m.dly = 60;
            }
            Space space = new Space(SR);
            double tail = 0;
            for (int i = 0; i < 3 * SR; i++) {
                float x = i < SR ? (float) Math.sin(2 * Math.PI * 440 * i / SR) * 0.2f : 0.0f;
                space.process(x, x, 0, 0, 24000, m);
                assertTrue(Float.isFinite(space.L) && Float.isFinite(space.R));
                if (i > SR + SR / 5) {
                    tail += space.L * space.L;
                }
            }
            tails[k] = (float) (10 * Math.log10(tail / (1.8 * SR) + 1e-30));
            System.out.printf("keys %s: tail %.1f dB%n", names[k], tails[k]);
        }
        assertTrue("Dry rings", tails[0] < -120);
        assertTrue("the Keys reverb does not ring", tails[1] > -60);
        assertTrue("the Keys delay does not repeat", tails[2] > -60);
        // old songs: Dry, Room, Echo, Chorus at 46 %
        int[][] want = {{0, 0, 0}, {0, 46, 0}, {0, 15, 46}, {1, 11, 0}};
        for (int fx = 0; fx < 4; fx++) {
            Music m = new Music();
            m.effectsFrom(fx, 46);
            assertEquals(want[fx][0] == 1, m.chorus);
            assertEquals(want[fx][1], m.rev);
            assertEquals(want[fx][2], m.dly);
        }
        // saved and read back
        Music m = new Music();
        m.chorus = true;
        m.rev = 33;
        m.dly = 21;
        m.revMachine = 0;
        m.dlyMachine = 1;
        Music back = Music.from(m.save());
        assertTrue(back.chorus);
        assertEquals(33, back.rev);
        assertEquals(21, back.dly);
        assertEquals(0, back.revMachine);
        assertEquals(1, back.dlyMachine);
        // a song saved before the Keys had their own effects: its Echo comes back as the delay
        int[] old = java.util.Arrays.copyOf(m.save(), 803);
        old[6] = 2;
        old[15] = 50;
        back = Music.from(old);
        assertEquals(50, back.dly);
        assertEquals(16, back.rev);
    }
}
