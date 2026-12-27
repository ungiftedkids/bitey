package hr.sedam.music

import android.os.Looper
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream

/** Plays the default song through the real engine and checks it makes sound; writes app/build/demo.wav (attached to the release). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DemoTest {
    @Test fun demo() {
        val a = Robolectric.buildActivity(Main::class.java).setup().get()
        val looper = shadowOf(Looper.getMainLooper())
        val deadline = System.currentTimeMillis() + 60000
        while ((!a.files.ready || Ivory.notes == null || Ivory.tines == null) && System.currentTimeMillis() < deadline) { looper.idle(); Thread.sleep(50) }
        check(a.files.ready) { "samples did not load" }
        // the kit is sampled into the drum machine (and warmed) on the worker: the app's own sound
        while (a.panel.song.beat.hot == null && System.currentTimeMillis() < deadline) { a.panel.update(); looper.idle(); Thread.sleep(50) }
        check(a.panel.song.beat.sound(0) !== a.panel.song.beat.samples[0]) { "the drums are not through the machine" }

        // Chords, drums and pads all sound
        val e = Engine(48000)
        val m = Music(a.panel.song); m.run = true; e.input = m.ready()
        val buf = FloatArray(384)
        var peak = 0f
        for (b in 0 until 1000) { e.render(buf, 192); for (x in buf) { check(!x.isNaN()); peak = maxOf(peak, kotlin.math.abs(x)) } }
        check(peak in 0.2f..1f) { "song peak $peak" }
        // Stop: the tails ring out, then the engine rests (computes nothing, plays exact silence); a pad wakes it
        val stopped = Music(m); stopped.run = false; stopped.live = -1; e.input = stopped.ready()
        var rest = -1
        for (b in 0 until 4000) { e.render(buf, 192); if (rest < 0 && buf.all { it == 0f }) rest = b }
        check(rest in 0 until 3000) { "the engine did not come to rest after Stop" }
        println("at rest %.1f s after Stop".format(rest * 192 / 48000.0))
        e.drums.audition(0)
        var woke = 0f
        for (b in 0 until 20) { e.render(buf, 192); for (x in buf) woke = maxOf(woke, kotlin.math.abs(x)) }
        check(woke > 0.01f) { "a pad did not wake the engine" }
        val d = Engine(48000)
        d.input = Music(a.panel.song).ready()
        for (pad in 0 until 8) {
            d.drums.audition(pad)
            var padPeak = 0f
            for (b in 0 until 60) { d.render(buf, 192); for (x in buf) padPeak = maxOf(padPeak, kotlin.math.abs(x)) }
            check(padPeak > 0.01f) { "pad $pad is silent" }
        }

        // one balance that plays anywhere (not tuned to any device): each octave of the app's own mix, 60 Hz-8 kHz,
        // within 3 dB of the long-term spectrum of finished records (no muddy low-mids, no hollow mids, no hats on top)
        balance(a.panel.song, 3.0)

        // Bitey: load Marmalade like a user, its bites play on the steps in time with the song
        a.files.install(8, null)
        val loadDeadline = System.currentTimeMillis() + 20000
        while (a.files.busy >= 0 && System.currentTimeMillis() < loadDeadline) { looper.idle(); Thread.sleep(50) }
        check(a.panel.song.bites.notes()) { "Bitey has no steps after loading" }
        val g = Engine(48000)
        val gm = Music(a.panel.song); gm.run = true; g.input = gm.ready()
        var bitePeak = 0f
        for (b in 0 until 1500) { g.render(buf, 192); bitePeak = maxOf(bitePeak, kotlin.math.abs(g.bites.l)) }
        check(bitePeak > 0.05f) { "Bitey is silent: $bitePeak" }

        // with a whole loop on top (itself a full mix, evened by Balance when loaded) the mix may lean, a little
        balance(a.panel.song, 5.0)

        val out = File(System.getProperty("user.dir"), "build/demo.wav")
        BufferedOutputStream(FileOutputStream(out)).use { Export.wav(Music(a.panel.song), it) }
        check(out.length() > 100_000) { "demo.wav too short" }
    }

    /** Renders 12 s of the song and checks each octave from 60 Hz to 8 kHz is within {@code within} dB of the balance. */
    private fun balance(song: Music, within: Double) {
        val t = Engine(48000)
        val m = Music(song); m.run = true; t.input = m.ready()
        val buf = FloatArray(384)
        val pcm = ShortArray(48000 * 12 * 2)
        for (b in 0 until pcm.size / 384) { t.render(buf, 192); for (i in 0 until 384) pcm[b * 384 + i] = Sample.quant(buf[i]) }
        val dev = Balance.deviation(Balance.octaves(pcm))
        println("octaves 60 Hz-8 kHz against the balance: " + (1..7).joinToString(" ") { "%+.1f".format(dev[it]) })
        for (band in 1..7) check(kotlin.math.abs(dev[band]) <= within) { "octave from ${Balance.EDGES[band]} Hz is ${"%+.1f".format(dev[band])} dB off the balance" }
        // stereo: the low end in the middle (bass and kick mono), the whole mix wide but not falling apart in mono
        val mid = ShortArray(pcm.size)
        val side = ShortArray(pcm.size)
        var ll = 0.0; var rr = 0.0; var lr = 0.0
        for (k in 0 until pcm.size / 2) {
            val l = pcm[2 * k].toInt(); val r = pcm[2 * k + 1].toInt()
            mid[2 * k] = ((l + r) / 2).toShort(); mid[2 * k + 1] = mid[2 * k]
            side[2 * k] = ((l - r) / 2).toShort(); side[2 * k + 1] = side[2 * k]
            ll += l.toDouble() * l; rr += r.toDouble() * r; lr += l.toDouble() * r
        }
        val mo = Balance.octaves(mid); val so = Balance.octaves(side)
        val corr = lr / Math.sqrt(ll * rr)
        val low = so[1] - mo[1]
        println("stereo: correlation %.2f, sides under the middle 60-120 Hz %.1f dB".format(corr, -low))
        check(low < -20.0) { "the low end is not in the middle: sides only ${"%.1f".format(-low)} dB under it" }
        check(corr in 0.3..0.95) { "stereo correlation ${"%.2f".format(corr)}: too ${if (corr > 0.95) "narrow" else "wide"}" }
    }
}
