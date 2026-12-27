package hr.sedam.music

import android.os.Looper
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders every screen and every menu on the JVM into screenshots/. Run: ./gradlew recordRoborazziDebug */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w891dp-h411dp-land-xxhdpi")
class ScreenshotTest {
    /** Fills the browser by hand (no real folders on the JVM): a place, its folders, and sounds read from assets. */
    private fun browse(p: Panel, target: Int, place: String, folders: Array<String>, sounds: Array<Pair<String, String>>) {
        val b = p.browser
        b.open(target)
        b.generation++ // the real listing of the JVM's empty folders is dropped
        val tree = android.net.Uri.parse("content://bitey.test/tree/" + place)
        b.places.add(1, Browser.Place(tree.toString(), "Samples", tree))
        b.places.add(2, Browser.Place("content://bitey.test/tree/Download", "Download", android.net.Uri.parse("content://bitey.test/tree/Download")))
        b.place = b.places[if (place == "Samples") 1 else 2]
        b.path.clear()
        if (place == "Samples") b.path.add(arrayOf("kit2", "Lofi Kit 2"))
        val list = ArrayList<Browser.Entry>()
        for (f in folders) list.add(Browser.Entry(f, null, f, true, 0, false))
        for ((name, asset) in sounds) {
            val path = if (asset.isEmpty()) "src/main/assets/Marmalade.wav" else "src/main/assets/kit/$asset.wav"
            val sample = java.io.FileInputStream(path).use { Sample.wav(it, name) }
            val e = Browser.Entry(name, android.net.Uri.parse("file:///$name"), name, false, 1000, asset.isNotEmpty())
            e.info = Browser.read(sample, name)
            list.add(e)
        }
        list.forEachIndexed { i, e -> e.index = i }
        b.entries = list
        b.message = ""
        val chosen = list.first { !it.folder }
        b.selected = chosen
        b.playing = chosen
        b.playingUntil = Long.MAX_VALUE
    }

    @Test fun screens() {
        val a = Robolectric.buildActivity(Main::class.java).setup().get()
        val p = a.panel
        val looper = shadowOf(Looper.getMainLooper())
        val deadline = System.currentTimeMillis() + 20000
        while (!a.files.ready && System.currentTimeMillis() < deadline) { looper.idle(); Thread.sleep(50) }
        looper.idle()
        fun shot(name: String) { p.invalidate(); looper.idle(); p.captureRoboImage("../screenshots/$name.png") }
        fun mode(drums: Boolean, sampler: Boolean, pattern: Boolean = false, song: Boolean = false) { p.close(); p.drums = drums; p.sampler = sampler; p.pattern = pattern; p.tape = song }

        mode(false, false); shot("1_keys")
        mode(false, false, pattern = true); shot("1_keys_pattern")
        mode(true, false); shot("2_drums")
        mode(false, true); shot("3_bitey")
        // Load Marmalade like a user would: analysed, fitted, laid out on the steps
        a.files.install(8, null)
        val loadDeadline = System.currentTimeMillis() + 20000
        while (a.files.busy >= 0 && System.currentTimeMillis() < loadDeadline) { looper.idle(); Thread.sleep(50) }
        check(p.song.bites.chop != null) { "Bitey sound was not analysed" }
        p.snack.selected = 2
        shot("3_bitey_loaded")
        // a new song tempo stretches the bites again
        p.song.bpm = 120; p.update()
        val fitDeadline = System.currentTimeMillis() + 20000
        while (p.song.bites.fit?.bpm != 120 && System.currentTimeMillis() < fitDeadline) { looper.idle(); Thread.sleep(50) }
        check(p.song.bites.fit?.bpm == 120) { "Bitey did not follow the tempo" }
        p.song.bpm = 90; p.update()
        val names = arrayOf("", "sound", "key", "tempo", "style", "effects", "help", "save", "rhythm", "master",
            "pad_settings", "drum_rhythm", "restore_kit", "bite_settings", "part", "load_sound")
        for (m in 1..15) {
            if (m == 14) continue // a part's menu: shown on the Song screen below
            mode(m == 8 || m == 10 || m == 11 || m == 12, m == 13 || m == 15)
            p.menu = m
            shot("menu_%02d_%s".format(m, names[m]))
        }
        // two songs saved on the phone, Song 2 open: the Open list
        Songs.store(a.filesDir, 1, p.song.save(), 0, false)
        Songs.store(a.filesDir, 2, p.song.save(), 0, false)
        a.getSharedPreferences("studio", 0).edit().putInt("slot", 2).commit()
        mode(false, false); p.menu = 16; shot("menu_16_open_song")
        // the sample browser for Pad 2 (Snare), in a folder of the player's: two folders, five sounds read from the kit
        mode(true, false); p.box2.selected = 1
        browse(p, 1, "Samples", arrayOf("Drums 90 bpm", "One shots"),
            arrayOf("snare_dusty_01.wav" to "Snare", "snare_rim_tight.wav" to "Rim", "clap_room.wav" to "Clap", "kick_soft_boom.wav" to "Kick", "hat_closed.wav" to "Hat"))
        shot("menu_17_browser")
        // for Bitey: loops first, the selected one playing
        mode(false, true)
        browse(p, 8, "Download", arrayOf(), arrayOf("Marmalade.wav" to "", "dusty keys 84.wav" to "", "Perc.wav" to "Perc", "Shake.wav" to "Shake"))
        shot("menu_17_browser_bitey")
        p.box2.selected = 0
        mode(true, false); p.menu = 6; shot("menu_06_help_drums")
        mode(false, true); p.menu = 6; shot("menu_06_help_bitey")

        // Song: empty, then three bounced parts (B quieter on the drums, C at another tempo), playing in B
        mode(false, false, song = true); shot("4_song_empty")
        val first = Tape.bounce(Music(p.song), 1L)
        val b = Music(p.song); java.util.Arrays.fill(b.beat.steps, 128, 512, 0)
        val c = Music(p.song); c.bpm = 100
        p.song.tape = Tape.EMPTY.add(first).add(Tape.bounce(b, 2L)).add(Tape.bounce(c, 3L))
        shot("4_song")
        val engine = a.speaker.engine
        a.speaker.running = false; Thread.sleep(300) // hold the audio thread still: the playhead is set by hand
        p.song.run = true; p.song.part = 0
        engine.cueShown = p.song.cue; engine.tapePlaying = true
        engine.tapeShown = p.song.tape.starts[1] + p.song.tape.parts[1].frames * 0.4
        shot("4_song_playing")
        p.song.run = false; p.song.part = -1
        p.menu = 6; shot("menu_06_help_song")
        p.menu = 7; shot("menu_07_save_song")
        p.deck.chosen = 1; p.menu = 14; shot("menu_14_part")
    }
}
