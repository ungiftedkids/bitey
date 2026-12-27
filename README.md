# Bitey

Chords, drums and a sampler for an Android phone. Warm, mellow, lo-fi, and few buttons.

<img src="docs/bitey.jpg" width="800" alt="Bitey: Keys with its joystick, the sampler with eight faces, and a yellow pad with a bite out of it">

- **Keys**: seven chords of one key, so they always fit together, and a stick that turns a chord into its seventh, ninth, sus or minor. 22 sounds, a pattern of up to 64 steps
- **Drums**: eight pads and up to 64 steps. A sound of your own is made to fit the kit when you load it
- **Bitey**: load any sound or record six seconds. It finds the hits and the tempo, cuts eight bites and keeps them in time
- **Song**: bounce a loop, change it, bounce again. The parts stand in a row and you can move them
- Out as a WAV of the song or the loop, or the loop as MIDI

Android 8 or newer. No account, no ads, no internet permission. **[Get the app, watch the film](https://ungiftedkids.github.io/#bitey)** ·
**[Manual](docs/MANUAL.md)** · **[All of the playground](https://ungiftedkids.github.io/)**

<img src="docs/drums.png" width="400" alt="Drums: eight pads and their steps"> <img src="docs/song.png" width="400" alt="Song: three parts in a row and the loop after them">

## What is where

Plain Java, one View, no libraries. All in `app/src/main/java/hr/sedam/music/`:

- `Engine`, `Voice`, `Ivory`, `Drums`, `Bites`: the clock, the chords, the two sampled pianos, the pads, the sampler's bites
- `Chop`, `Stretch`: finds the hits, the tempo and where the harmony moves; puts the bites on the song's grid
- `Machine`, `Warm`, `Desk`, `Rack`, `Master`: the 12-bit machines everything goes through, the drums' warmth, the mixing desk, reverb and delay, the three colours
- `Tape`: the song. `Panel`, `DrumPanel`, `SnackPanel`, `SongPanel`, `Browser`: the screens. `Main`: Android

## Build

    ./gradlew assembleRelease            # sdk.dir in local.properties
    ./gradlew recordRoborazziDebug       # the tests on a PC: every screen drawn, every sound played and measured

`keystore.properties` (file, alias, password) names your own signing key. It is not in the source.

## Licence

MPL-2.0. The piano is [Salamander Grand Piano](https://github.com/Tonejs/audio/tree/master/salamander) by Alexander Holm, CC BY 3.0, resampled, trimmed and levelled for Bitey.
Font: Nunito, SIL Open Font License. See `app/src/main/assets/CREDITS.txt`.
