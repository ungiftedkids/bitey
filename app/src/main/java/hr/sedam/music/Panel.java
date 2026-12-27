package hr.sedam.music;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.os.SystemClock;
import android.view.DisplayCutout;
import android.view.MotionEvent;
import android.view.View;
import hr.sedam.music.Music;
import java.io.File;
import java.util.Arrays;

/**
 * The whole UI as one View: top bar, the Tipke screen (chord display, knobs, A–D slots, joystick, 7 keys),
 * the pattern sequencer, the page strip, the dialogs listed in {@link #TITLE}, touch handling and saving to prefs.
 * The Drums and Bitey screens are drawn by {@link DrumPanel} and {@link SnackPanel} with this panel's pen.
 * Every touch target is a rect[]; the int constants below that are not colours name its index ranges
 * (SLOT 20–23, PAD 30–36, CELL 40–55 steps, NAV 56–59 tabs, PAGES 86–89, Song 91–97, SELECT 100+ dialog options,
 * SLIDE 150+).
 */
final class Panel extends Pen {
    static final int BEIGE = 0xFFFFEED7;
    static final int BLUE = 0xFFA4DCFF;
    static final int CASE = 0xFF2E293B;
    static final int CELL = 40;
    static final int DARK = 0xFF312C40;
    static final int DIM = 0xFF70576B;
    static final int FILL = 8;
    static final int FOCUS = 0xFFFFDF69;
    static final int FOG = 0xFFE6DFE9;
    static final int FOLLOW = 90;
    static final int FROST = 0xFFF9F4ED;
    static final int FX = 5;
    static final int GRID = 11;
    static final int HELP = 6;
    static final int HOME = 12;
    static final int INK = 0xFF423649;
    static final int KEY = 2;
    static final int LENGTH = 14;
    static final int LILAC = 0xFFC7B5EE;
    static final int LINE = 0xFF4C3B53;
    static final int LOCK = 9;
    static final int MINT = 0xFF94DDC4;
    static final int MODE = 120;
    static final int NAV = 56;
    static final int OCT = 130;
    static final int OUT = 7;
    static final int PAD = 30;
    static final int PAGES = 86;
    static final int PAPER = 0xFFFFF1DC;
    static final int PEACH = 0xFFFFB789;
    static final int PINK = 0xFFF8AEC3;
    static final int PLAY = 10;
    static final int QUIET = 0xFFC7BED6;
    static final int RES = 13;
    static final int REST = 17;
    static final int RIM = 0xFF72657F;
    static final int ROSE = 0xFFDF6C92;
    static final int SELECT = 100;
    static final int SKY = 0xFFA5DAF4;
    static final int SLIDE = 150;
    static final int SLOT = 20;
    static final int SOCKET = 0xFF423A52;
    static final int SOUND = 1;
    static final int SPEED = 140;
    static final int STYLE = 4;
    static final int SWING = 15;
    static final int TEMPO = 3;
    static final int UNDO = 16;
    static final int WHITE = 0xFFFFFCF4;
    static final int YELLOW = 0xFFFFDA82;
    float W;
    final Main app;
    int armed;
    final Typeface bold;
    final DrumPanel box2;
    Music.Chord[] chords;
    float cx;
    float cy;
    boolean dragStick;
    int drawCell;
    int drawID;
    int drawVal;
    int drawnMenu;
    int drumPage;
    boolean drums;
    boolean followDrums;
    boolean followKeys;
    boolean fromRim;
    final Typeface heavy;
    boolean hold;
    int joy;
    int joyID;
    long joyTime;
    float jx;
    float jy;
    int keyPage;
    int last;
    final Typeface medium;
    int menu;
    final Typeface mono;
    float ox;
    float oy;
    int pad;
    int padID;
    int paint;
    boolean pattern;
    final SharedPreferences prefs;
    long pressedAt;
    int[] previous;
    final RectF[] rect;
    final Runnable releaseTap;
    /** Another song is being opened: touches and saves wait for the app to start again on it. */
    boolean opening;
    /** Drums: a page held for 450 ms gets a copy of the page that was showing (held on itself: the next page). */
    final Runnable pageCopy = this::copyPage;
    int pageHoldID = -1;
    int pageHoldFrom;
    int pageHoldTo;
    boolean pageHoldNew;
    boolean sampler;
    float scale;
    int slider;
    int sliderID;
    final SnackPanel snack;
    /** The Song screen (tab 4) and whether it is showing. */
    final SongPanel deck;
    /** The sample browser (menu 17). */
    final Browser browser;
    boolean tape;
    final Music song;
    float split;
    float startX;
    float startY;
    int sticky;
    final RectF surface;
    static final int[] SIGNS = {-1, 1};
    static final int[] TINT = {PINK, MINT, YELLOW, LILAC, PEACH, SKY};
    static final int[] KEYCOLOR = {0xFFFFF6E5, PINK, 0xFFFFF6E5, MINT, 0xFFFFF6E5, LILAC, 0xFFFFF6E5};
    static final String[] JOY = {"", "M / m", "7", "maj7", "9", "sus4", "sus2", "dim", "aug"};
    static final String[] TITLE = {"", "Choose a sound", "Key and scale", "Tempo", "Playing style", "Keys effects", "How to play", "Save the mix", "Choose a rhythm", "Master", "Pad settings", "Drum rhythm", "Restore kit sound", "Bite settings", "Part", "Load a sound", "Open a song", "Choose a sound"};
    static final String[] DIV = {"1/4", "1/8", "1/16"};
    static final String[] GATE = {"Legato", "Full", "Short"};

    Panel(Main main) {
        super(main);
        this.padID = -1;
        this.joyID = -1;
        this.pad = -1;
        this.armed = -1;
        this.releaseTap = new Runnable() { // from class: hr.sedam.music.Panel$$ExternalSyntheticLambda0
            @Override // java.lang.Runnable
            public final void run() {
                Panel.this.endShortTap();
            }
        };
        this.W = 960.0f;
        this.scale = 1.0f;
        this.cx = 149.0f;
        this.cy = 315.0f;
        this.paint = 1;
        this.drawID = -1;
        this.drawCell = -1;
        this.slider = -1;
        this.sliderID = -1;
        this.mono = Typeface.create("monospace", 1);
        this.rect = new RectF[170];
        this.surface = new RectF();
        this.chords = new Music.Chord[70];
        this.followKeys = true;
        this.followDrums = true;
        this.app = main;
        this.prefs = main.getSharedPreferences("studio", 0);
        this.bold = font(800);
        this.medium = font(700);
        this.heavy = font(1000);
        Music music = new Music();
        music.beat.groove(0);
        int[] saved = snapshot(music);
        for (int i = 0; i < saved.length; i++) {
            saved[i] = this.prefs.getInt("s" + i, saved[i]);
        }
        this.song = restore(saved);
        this.box2 = new DrumPanel(this);
        this.snack = new SnackPanel(this);
        this.deck = new SongPanel(this);
        this.browser = new Browser(this);
        this.box2.selected = this.prefs.getInt("selectedDrum", 0);
        this.hold = this.prefs.getBoolean("hold", false);
        for (int n = 0; n < this.rect.length; n++) {
            this.rect[n] = new RectF();
        }
        rebuild();
        setBackgroundColor(CASE);
        setFocusable(true);
        setFocusableInTouchMode(true);
        requestFocus();
        setContentDescription("Bitey: chords, drums and a sampler");
    }

    Typeface font(int weight) {
        Typeface face = new Typeface.Builder(this.app.getAssets(), "Nunito.ttf").setFontVariationSettings("'wght' " + weight).build();
        return face == null ? Typeface.DEFAULT_BOLD : face;
    }

    static int[] snapshot(Music music) {
        return music.save();
    }

    static Music restore(int[] saved) {
        return Music.from(saved);
    }

    void save() {
        if (this.opening) {
            return; // another song is being put in place: the prefs are already its
        }
        int[] saved = snapshot(this.song);
        SharedPreferences.Editor editor = this.prefs.edit();
        for (int i = 0; i < saved.length; i++) {
            editor.putInt("s" + i, saved[i]);
        }
        editor.putInt("selectedDrum", this.box2.selected).putBoolean("hold", this.hold).apply();
    }

    void rebuild() {
        for (int degree = 0; degree < 7; degree++) {
            for (int dir = 0; dir <= 8; dir++) {
                int code = (degree * 10) + dir;
                this.chords[code] = this.song.chord(code);
            }
        }
    }

    void playIcon(float x, float y, float r, int color) {
        if (this.song.run) {
            box(x - r, y - r, x + r, y + r, 3.0f, color);
            return;
        }
        this.path.reset();
        float left = x - (0.7f * r);
        this.path.moveTo(left, y - r);
        this.path.lineTo(x + r, y);
        this.path.lineTo(left, y + r);
        this.path.close();
        fill(color);
        this.cv.drawPath(this.path, this.ink);
    }

    void cat(float x, float y, boolean singing, float level) {
        this.cv.save();
        this.cv.translate(x, y - Math.min(5.0f, 10.0f * level));
        int color = singing ? YELLOW : PINK;
        for (int side : SIGNS) {
            this.path.reset();
            this.path.moveTo(side * 25, -3.0f);
            this.path.lineTo(side * 23, -21.0f);
            float earX = side * 19;
            this.path.quadTo(side * 22, -24.0f, earX, -22.0f);
            this.path.lineTo(side * 6, -12.0f);
            this.path.close();
            fill(color);
            this.cv.drawPath(this.path, this.ink);
            line(side * 20, -16.0f, earX, -12.0f, 3.0f, ROSE);
        }
        box(-26.0f, -14.0f, 26.0f, 19.0f, 15.0f, color);
        boolean blink = SystemClock.uptimeMillis() % 3340 < 128;
        for (int side : SIGNS) {
            if (blink || (this.hold && side == 1)) {
                int eye = side * 12;
                line(eye - 3, 1.0f, eye + 3, 1.0f, 2.7f, DARK);
            } else {
                float eyeX = side * 12;
                box(eyeX - 2.2f, -4.0f, eyeX + 2.2f, 4.0f, 2.2f, DARK);
            }
            int cheek = side * 17;
            box(cheek - 4, 5.0f, cheek + 4, 9.0f, 2.0f, ROSE);
        }
        float sparkle = 6.0f;
        if (singing) {
            disk(0.0f, 6.0f, 5.0f, DARK);
            box(-3.0f, 6.0f, 3.0f, 10.0f, 2.0f, ROSE);
        } else {
            arc(-3.0f, 4.0f, 3.0f, 8.0f, 165.0f, 1.8f, DARK);
            arc(3.0f, 4.0f, 3.0f, 8.0f, 165.0f, 1.8f, DARK);
        }
        if (!singing) {
            sparkle = 4.0f;
        }
        star(-31.0f, -17.0f, sparkle, WHITE);
        star(29.0f, 13.0f, 4.0f, WHITE);
        star(33.0f, -9.0f, 3.0f, YELLOW);
        this.cv.restore();
    }

    /** Which screen shows: 0 Keys, 1 Drums, 2 Bitey, 3 Song. */
    int screen() {
        return this.tape ? 3 : this.sampler ? 2 : this.drums ? 1 : 0;
    }

    /** Top bar: the four screens (Keys, Drums, Bitey, Song), tempo, Master, Play, help and export. */
    void topBar() {
        int screen = screen();
        float tabsEnd = this.W * 0.53f;
        float tabW = (tabsEnd - 10.0f) / 4.0f;
        for (int tab = 0; tab < 4; tab++) {
            int tint = tab == 0 ? BLUE : tab == 1 ? PINK : tab == 2 ? YELLOW : MINT;
            boolean active = tab == screen;
            float x = (tab * tabW) + 10.0f;
            RectF r = this.rect[tab + NAV];
            r.set(x, 8.0f, (x + tabW) - 6.0f, 55.0f);
            box(x, 8.0f, r.right, 55.0f, 11.0f, active ? tint : RIM);
            if (!active) {
                box(x + 1.5f, 9.5f, r.right - 1.5f, 53.5f, 10.0f, SOCKET);
            }
            float dotX = x + 22.0f;
            disk(dotX, 31.0f, 12.0f, active ? DARK : tint);
            text("" + (tab + 1), dotX, 31.0f, 15.0f, active ? tint : DARK, this.heavy, 18.0f);
            String label = tab == 0 ? (this.pattern ? "‹ Keys" : "Keys") : tab == 1 ? "Drums" : tab == 2 ? "Bitey" : "Song";
            text(label, ((x + 34.0f) + r.right) / 2.0f, 31.0f, 18.0f, active ? DARK : WHITE, this.heavy, r.width() - 44.0f);
            boolean muted = tab == 0 ? this.song.beat.keyOff() : tab == 1 ? this.song.beat.drumOff() : tab == 2 && this.song.bites.mute;
            if (muted) {
                line(x + 37.0f, 47.0f, r.right - 8.0f, 47.0f, 3.0f, 0xFFDB4D60);
            }
        }
        float cellW = ((this.W - tabsEnd) - 108.0f) / 3.0f;
        float cellX = tabsEnd + 8.0f;
        float keyW = cellW - 6.0f;
        small(3, cellX, 8.0f, keyW, 47.0f, this.song.bpm + " bpm", FROST, false);
        small(62, cellX + cellW, 8.0f, keyW, 47.0f, "Master", LILAC, false);
        RectF play = this.rect[10];
        play.set(cellX + (2.0f * cellW), 8.0f, (cellX + (cellW * 3.0f)) - 6.0f, 55.0f);
        key(play, this.song.run ? PINK : MINT, this.song.run, 11.0f, 5.0f);
        float iconY = this.song.run ? 32.0f : 30.0f;
        if (!this.song.run && this.tape && !this.song.tape.isEmpty()) {
            // "Play song": the icon and the words centred together
            float room = play.width() - 44.0f;
            float size = 18.0f * Math.min(1.0f, room / measure("Play song", 18.0f, this.heavy));
            float wordsW = measure("Play song", size, this.heavy);
            float left = play.centerX() - (wordsW + 22.0f) / 2.0f;
            playIcon(left + 7.0f, iconY, 7.0f, DARK);
            text("Play song", left + 22.0f + wordsW / 2.0f, iconY, size, DARK, this.heavy, wordsW + 2.0f);
        } else {
            playIcon(play.centerX() - 25.0f, iconY, 7.0f, DARK);
            text(this.song.run ? "Stop" : "Play", 10.0f + play.centerX(), iconY, 18.0f, DARK, this.heavy, play.width() - 38.0f);
        }
        float helpX = this.W - 100.0f;
        small(6, helpX, 8.0f, 41.0f, 47.0f, "?", FROST, false);
        small(7, helpX + 47.0f, 8.0f, 43.0f, 47.0f, "", FROST, false);
        float arrowX = helpX + 68.0f;
        line(arrowX, 20.0f, arrowX, 34.0f, 2.6f, INK);
        line(arrowX - 6.0f, 28.0f, arrowX, 34.0f, 2.6f, INK);
        line(arrowX + 6.0f, 28.0f, arrowX, 34.0f, 2.6f, INK);
        line(arrowX - 9.0f, 40.0f, arrowX + 9.0f, 40.0f, 2.6f, INK);
    }

    /** Chord name display with the level meter and the cat. */
    void brand(int code, boolean playing, float level) {
        float right = this.split - 6.0f;
        frame(9.0f, 63.0f, right, 187.0f, SOCKET);
        box(16.0f, 70.0f, right - 7.0f, 180.0f, 10.0f, 0xFF211E30);
        Music.Chord shown = this.chords[code];
        left(this.armed >= 0 ? "CHOOSE CHORD  " + ((char) (this.armed + 65)) : "BITEY   /   01", 29.0f, 86.0f, 13.0f, this.armed >= 0 ? YELLOW : BLUE, this.heavy, right - 110.0f);
        left(shown.name, 27.0f, 118.0f, 36.0f, MINT, this.heavy, right - 107.0f);
        left(shown.tones, 29.0f, 148.0f, 15.0f, WHITE, this.mono, right - 98.0f);
        float barW = (right - 113.0f) / 20.0f;
        for (int bar = 0; bar < 20; bar++) {
            boolean dark = bar >= (37.0f * level) + 1.0f;
            box((bar * barW) + 29.0f, 164.0f, ((bar + 1) * barW) + 27.0f, 169.0f, 1.8f, dark ? 0xFF514960 : bar < 15 ? MINT : YELLOW);
        }
        cat(right - 54.0f, 125.0f, playing, level);
    }

    /** The four knobs: sound, key, playing style, effect. Tapping one opens its dialog. */
    void controls() {
        String[] values = {Music.PATCH[this.song.patch], this.song.keyName(), Music.STYLE[this.song.style], this.song.effectName()};
        int[] positions = {this.song.patch, this.song.key, this.song.style, Math.max(this.song.rev, this.song.dly)};
        int[] ranges = {Music.PATCH.length - 1, 11, 4, 100};
        String[] labels = {"SOUND", "KEY", "PLAYING", "EFFECT"};
        float x = this.split + 8.0f;
        float cellW = ((this.W - 12.0f) - x) / 4.0f;
        frame(this.split, 63.0f, this.W - 9.0f, 139.0f, FROST);
        for (int k = 0; k < 4; k++) {
            float cx = x + 26.0f;
            float right = x + cellW;
            this.rect[k < 2 ? k + 1 : k + 2].set(x, 67.0f, right, 135.0f); // SOUND, KEY, STYLE, FX
            if (k > 0) {
                line(x, 75.0f, x, 127.0f, 1.3f, 0xFFCFBFCD);
            }
            int tint = TINT[k];
            float sweep = (positions[k] * 252.0f) / ranges[k];
            disk(cx, 104.0f, 17.0f, 0xFFBE988E);
            arc(cx, 101.0f, 20.0f, 144.0f, 252.0f, 1.8f, 0xFFBA998E);
            arc(cx, 101.0f, 20.0f, 144.0f, sweep, 2.7f, LINE);
            disk(cx, 101.0f, 16.0f, LINE);
            disk(cx, 101.0f, 14.4f, shade(tint, 0.84f));
            disk(cx, 99.0f, 13.0f, tint);
            double angle = Math.toRadians(sweep + 144.0f);
            float dx = (float) Math.cos(angle);
            float dy = (float) Math.sin(angle);
            line((dx * 4.0f) + cx, (dy * 4.0f) + 99.0f, cx + (dx * 10.0f), 99.0f + (dy * 10.0f), 3.7f, INK);
            float labelX = x + 52.0f;
            float labelW = cellW - 58.0f;
            left(labels[k], labelX, 89.0f, 12.0f, DIM, this.heavy, labelW);
            left(values[k], labelX, 111.0f, 18.0f, INK, this.heavy, labelW);
            x = right;
        }
    }

    /** One A–D slot key with its chord name. */
    void slot(int slot, RectF r, boolean pressed, boolean playing) {
        int tint = TINT[slot];
        key(r, pressed ? tint : WHITE, pressed, 10.0f, 5.0f);
        float y = r.centerY() + (pressed ? 1 : -2);
        float badgeLeft = r.left + 8.0f;
        float badgeTop = y - 13.0f;
        float badgeRight = 33.0f + r.left;
        float badgeBottom = y + 13.0f;
        if (pressed) {
            tint = INK;
        }
        box(badgeLeft, badgeTop, badgeRight, badgeBottom, 7.0f, tint);
        text("" + ((char) (slot + 65)), 20.5f + r.left, y, 15.0f, pressed ? WHITE : INK, this.heavy, 19.0f);
        text((this.pattern || this.armed != slot) ? this.chords[this.song.seq[slot]].name : "Set", r.centerX() + 13.0f, y, 20.0f, INK, this.heavy, r.width() - 50.0f);
        if (playing) {
            box(r.left + 8.0f, r.bottom - 8.0f, r.right - 8.0f, r.bottom - 4.0f, 2.0f, DARK);
        }
    }

    /** Slots A–D on the Tipke screen; tap one, then a key, to store a chord in it. */
    void palette(int playing) {
        frame(this.split, 145.0f, this.W - 9.0f, 211.0f, 0xFFE2D9ED);
        float cellW = ((this.W - 17.0f) - this.split) / 4.0f;
        for (int slot = 0; slot < 4; slot++) {
            RectF r = this.rect[slot + SLOT];
            r.set(this.split + 8.0f + (slot * cellW), 152.0f, ((this.split + 8.0f) + ((slot + 1) * cellW)) - 8.0f, 204.0f);
            slot(slot, r, slot == this.armed || slot == playing, slot == playing);
        }
    }

    /** Joystick ring: eight chord qualities around the stick; a locked direction shows a padlock. */
    void stick(int code) {
        float radius = Math.min(120.0f, (this.split / 2.0f) - 17.0f);
        float y = this.cy;
        float shadowY = y + 3.0f;
        float outer = radius + 3.0f;
        disk(this.cx, shadowY, outer, 0xFFD0AC9E);
        disk(this.cx, y, outer, LINE);
        disk(this.cx, y, 1.3f + radius, 0xFFE6CDBC);
        this.tmp.set((this.cx - radius) + 3.0f, (y - radius) + 3.0f, (this.cx + radius) - 3.0f, (y + radius) - 3.0f);
        int base = (code / 10) * 10;
        boolean minor = this.chords[base].name.endsWith("m") || this.chords[base].name.endsWith("dim");
        for (int dir = 1; dir <= 8; dir++) { // 8 joystick directions, 1 = up, clockwise
            int angle = (dir - 3) * 45;
            double rad = (angle * 3.141592653589793d) / 180.0d;
            float dx = (float) Math.cos(rad);
            float dy = (float) Math.sin(rad);
            fill(this.joy == dir ? TINT[(dir + 2) % 6] : dir % 2 == 1 ? WHITE : 0xFFFAE6D9);
            this.cv.drawArc(this.tmp, angle - 21.9f, 43.8f, true, this.ink);
            float labelR = radius - 28.0f;
            String label = JOY[dir];
            if (dir == 1) {
                label = minor ? "maj" : "min";
            }
            if (dir == 3 || dir == 7) {
                label = this.chords[base + dir].name.substring(Music.pitch(this.chords[base].bass).length());
            }
            text(label, this.cx + (dx * labelR), y + (labelR * dy), 17.0f, INK, this.heavy, (dir == 3 || dir == 7) ? 47.0f : 54.0f);
            if (this.joy == dir) {
                float dotR = radius - 10.0f;
                disk(this.cx + (dx * dotR), (dy * dotR) + y, 3.3f, INK);
            }
        }
        disk(this.cx, y, 0.548f * radius, LINE);
        disk(this.cx, y, 0.53f * radius, 0xFFB69AA3);
        disk(this.cx, shadowY, radius * 0.486f, 0xFF997F91);
        float knobX = this.cx + this.jx;
        float knobY = y + this.jy;
        disk(knobX, knobY + 6.0f, 39.0f, 0xFF735966);
        float rimY = knobY + 2.0f;
        disk(knobX, rimY, 39.0f, LINE);
        disk(knobX, rimY, 37.0f, 0xFFCE7188);
        disk(knobX, knobY - 3.0f, 36.0f, 0xFFFFD6DA);
        float capY = knobY - 1.0f;
        disk(knobX, capY, 35.0f, PINK);
        arc(knobX, capY, 26.0f, 201.0f, 46.0f, 3.8f, 0xFFFFE2DF);
        if (this.sticky != 0 && this.joyID < 0) {
            float lockY = knobY - 6.0f;
            arc(knobX, lockY, 7.0f, 180.0f, 180.0f, 3.4f, INK);
            box(knobX - 11.0f, lockY, knobX + 11.0f, knobY + 11.0f, 4.0f, INK);
            disk(knobX, knobY, 2.0f, PINK);
            line(knobX, knobY, knobX, knobY + 5.0f, 2.0f, PINK);
            return;
        }
        for (int gx = -1; gx <= 1; gx++) {
            for (int gy = -1; gy <= 1; gy++) {
                disk((gx * 8) + knobX, (gy * 8) + knobY, 2.1f, 0xFFBB607B);
            }
        }
    }

    /** The seven chord keys (degrees 1–7), Hold and the Pattern key. */
    void keyboard(int code, boolean playing) {
        frame(this.split, 217.0f, this.W - 9.0f, 456.0f, BEIGE);
        float keyW = ((this.W - this.split) - 18.0f) / 4.0f;
        for (int k = 0; k < 7; k++) {
            float x = this.split + 9.0f + (k * 0.5f * keyW);
            float y = k % 2 != 1 ? 340.0f : 225.0f;
            RectF r = this.rect[k + PAD];
            r.set(x, y, (x + keyW) - 8.0f, 107.0f + y); // rect[PAD + k]
            boolean down = playing && code / 10 == k;
            int shown = down ? code : (k * 10) + this.joy;
            key(r, down ? YELLOW : KEYCOLOR[k], down, 14.0f, 8.0f);
            float top = y + (down ? 6.0f : 0.0f);
            float numberY = top + 21.0f;
            text("" + (k + 1), x + 21.0f, numberY, 15.0f, INK, this.bold, 20.0f);
            disk(r.right - 19.0f, numberY, 5.0f, 0x44463449);
            if (down) {
                disk(r.right - 19.0f, numberY, 5.0f, INK);
                disk(r.right - 19.0f, numberY, 3.0f, WHITE);
            }
            text(this.chords[shown].name, r.centerX(), top + 48.0f, 32.0f, INK, this.heavy, r.width() - 12.0f);
            text(this.chords[shown].tones, r.centerX(), top + 80.0f, 14.0f, DIM, this.bold, r.width() - 14.0f);
        }
        float halfW = keyW / 2.0f;
        float holdX = this.split + 9.0f + ((halfW - 8.0f) / 2.0f);
        RectF holdKey = this.rect[9];
        holdKey.set(this.split + 9.0f, 225.0f, ((this.split + 9.0f) + halfW) - 8.0f, 332.0f);
        key(holdKey, this.hold ? YELLOW : WHITE, this.hold, 13.0f, 6.0f);
        disk(holdX, 264.0f, 16.0f, INK);
        disk(holdX, 264.0f, 13.0f, this.hold ? YELLOW : WHITE);
        disk(holdX, 264.0f, 7.0f, this.hold ? DARK : 0xFFB4A2B3);
        text("Hold", holdX, 303.0f, 16.0f, INK, this.heavy, holdKey.width() - 6.0f);
        RectF patternKey = this.rect[11];
        patternKey.set(((this.W - 17.0f) - halfW) + 8.0f, 225.0f, this.W - 17.0f, 332.0f);
        key(patternKey, SKY, false, 13.0f, 6.0f);
        for (int cell = 0; cell < 16; cell++) {
            float cellX = (patternKey.centerX() - 16.0f) + ((cell % 4) * 8);
            float cellY = ((cell / 4) * 8) + 247;
            box(cellX, cellY, cellX + 6.0f, cellY + 6.0f, 1.6f, this.song.grid[(selectedPage(false) * 16) + cell] > 0 ? DARK : 0xFF6FA4C5);
        }
        text("Pattern", patternKey.centerX(), 303.0f, 16.0f, DARK, this.heavy, patternKey.width() - 6.0f);
    }

    void small(int index, float x, float y, float w, float h, String label, int color, boolean pressed) {
        RectF r = this.rect[index];
        r.set(x, y, x + w, y + h);
        key(r, color, pressed, 11.0f, 5.0f);
        text(label, r.centerX(), r.centerY() + (pressed ? 1 : -2), 17.0f, INK, this.heavy, w - 11.0f);
    }

    int selectedPage(boolean drumPage) {
        int pages;
        if (this.sampler) {
            pages = this.song.bites.pages;
        } else {
            Music music = this.song;
            pages = drumPage ? music.beat.pages : music.pages;
        }
        int page = this.sampler ? this.snack.page : drumPage ? this.drumPage : this.keyPage;
        return ((1 << page) & pages) == 0 ? Integer.numberOfTrailingZeros(pages) : page;
    }

    /** A drum page held: the page that was showing is copied into it and it plays (Undo takes it back). */
    void copyPage() {
        if (this.pageHoldID < 0 || !this.drums) {
            return;
        }
        this.pageHoldID = -1;
        Beat beat = this.song.beat;
        int from = this.pageHoldFrom;
        int to = this.pageHoldTo == from ? from + 1 : this.pageHoldTo;
        if (to > 3) {
            this.app.toast("D is the last page. Hold another page to copy " + (char) (from + 65) + " into it.");
            return;
        }
        if (!this.pageHoldNew) {
            this.box2.remember();
        }
        System.arraycopy(beat.steps, from * 128, beat.steps, to * 128, 128);
        beat.pages |= 1 << to;
        beat.used |= beat.pages;
        this.drumPage = to;
        if (this.song.run) {
            this.followDrums = false;
        }
        performHapticFeedback(0);
        this.app.toast("Page " + (char) (from + 65) + " copied to " + (char) (to + 65) + ".");
        update();
        save();
        invalidate();
    }

    /** Page strip A–D under a sequencer: a letter shows that page, + / − switches it on or off. */
    void pageStrip(boolean drumPage, int playing, float top) {
        int pages = this.sampler ? this.song.bites.pages : drumPage ? this.song.beat.pages : this.song.pages;
        boolean follow = this.sampler ? this.snack.follow : drumPage ? this.followDrums : this.followKeys;
        int shown = selectedPage(drumPage);
        float cellW = (this.W - 236.0f) / 4.0f;
        for (int page = 0; page < 4; page++) {
            boolean on = (pages & (1 << page)) != 0;
            boolean selected = page == shown;
            float x = page * cellW + 10.0f;
            RectF r = this.rect[page + PAGES];
            r.set(x, top, x + cellW - 6.0f, top + 49.0f);
            float y = r.centerY();
            float signX = r.right - 20.0f;
            box(x, top, r.right, r.bottom, 10.0f, on ? TINT[page] : RIM);
            if (!selected) {
                box(x + 1.6f, top + 1.6f, r.right - 1.6f, r.bottom - 1.6f, 9.0f, on ? 0xFF594F68 : SOCKET);
            }
            int fg = selected ? DARK : on ? WHITE : QUIET;
            text("" + (char) (page + 65), x + 18.0f, y, 20.0f, on && !selected ? TINT[page] : fg, this.heavy, 21.0f);
            int first = page * 16;
            text((first + 1) + "–" + (first + 16), r.centerX() - 5.0f, y, 15.0f, fg, this.bold, r.width() - 76.0f);
            if (on && Integer.bitCount(pages) <= 1) {
                check(signX, y, fg);
            } else {
                float sepX = signX - 20.0f;
                line(sepX, y - 14.0f, sepX, y + 14.0f, 1.3f, selected ? 0x66403549 : RIM);
                line(signX - 5.0f, y, signX + 5.0f, y, 2.5f, fg);
                if (!on) {
                    line(signX, y - 5.0f, signX, y + 5.0f, 2.5f, fg);
                }
            }
            if (playing == page) {
                box(x + 10.0f, r.bottom - 7.0f, r.right - 44.0f, r.bottom - 3.0f, 2.0f, selected ? DARK : FOCUS);
            }
        }
        small(FOLLOW, cellW * 4.0f + 10.0f, top, 108.0f, 49.0f, follow ? "✓  Follow" : "Follow", follow ? MINT : WHITE, follow);
        text(Integer.bitCount(pages) * 16 + " steps", this.W - 63.0f, top + 24.0f, 16.0f, WHITE, this.heavy, 99.0f);
    }

    void stepFrame(float top, float height) {
        float bottom = height + top;
        frame(9.0f, top, this.W - 9.0f, bottom, SOCKET);
        line(this.W / 2.0f, top + 9.0f, this.W / 2.0f, bottom - 9.0f, 1.5f, 0xFFAC9EB7);
    }

    RectF stepKey(int step, float top, float height, int color, boolean now) {
        int column = step % 8;
        float cellW = (this.W - 40.0f) / 8.0f;
        float x = (column * cellW) + 17.0f + (column >= 4 ? 12 : 0);
        RectF r = this.rect[step + 40];
        r.set(x, top, (cellW + x) - 6.0f, top + height);
        if (now) {
            box(x - 3.0f, top - 3.0f, r.right + 3.0f, r.bottom + 3.0f, 11.0f, FOCUS);
        }
        if (color == 0) {
            int beat = step % 4;
            box(x, top, r.right, r.bottom, 8.0f, beat == 0 ? 0xFF95869F : 0xFF746984);
            box(x + 1.3f, top + 1.3f, r.right - 1.3f, r.bottom - 1.3f, 7.0f, beat == 0 ? 0xFF685A77 : 0xFF514860);
        } else {
            key(r, color, false, 9.0f, 4.0f);
        }
        if (now) {
            float dotY = 12.0f + top;
            disk(r.right - 13.0f, dotY, 6.0f, DARK);
            disk(r.right - 13.0f, dotY, 4.0f, FOCUS);
        }
        return r;
    }

    boolean pageTap(float x, float y) {
        int hit = find(86, 4, x, y);
        if (this.rect[90].contains(x, y)) {
            if (this.sampler) {
                this.snack.follow = !this.snack.follow;
            } else if (this.drums) {
                this.followDrums = !this.followDrums;
            } else {
                this.followKeys = !this.followKeys;
            }
            invalidate();
            return true;
        }
        if (hit < 0) {
            return false;
        }
        if (this.drawID >= 0 || this.box2.touch >= 0 || this.snack.touch >= 0) {
            return true;
        }
        int page = hit - 86;
        selectedPage(this.drums);
        int pages = this.sampler ? this.song.bites.pages : this.drums ? this.song.beat.pages : this.song.pages;
        int bit = 1 << page;
        boolean adding = (pages & bit) == 0;
        if (adding || (x >= this.rect[hit].right - 40.0f && Integer.bitCount(pages) > 1)) {
            if (pages == bit) {
                this.app.toast("Keep one page on.");
                return true;
            }
            if (this.sampler) {
                this.snack.remember();
                this.song.bites.toggle(page);
            } else if (this.drums) {
                this.box2.remember();
                this.song.beat.toggle(page);
            } else {
                this.previous = snapshot(this.song);
                this.song.toggle(page);
            }
            if (!adding) {
                page = selectedPage(this.drums);
            }
        }
        if (this.sampler) {
            this.snack.page = page;
            if (this.song.run) {
                this.snack.follow = false;
            }
        } else if (this.drums) {
            this.drumPage = page;
            if (this.song.run) {
                this.followDrums = false;
            }
        } else {
            this.keyPage = page;
            if (this.song.run) {
                this.followKeys = false;
            }
        }
        save();
        update();
        return true;
    }

    /** Tipke pattern screen: A–D slots to paint with, pattern settings and 16 steps of the shown page. */
    void sequencer(int step, int slotNow, float fraction) {
        int page = step < 0 ? -1 : step / 16;
        if (this.followKeys && this.drawID < 0 && page >= 0) {
            this.keyPage = page;
        }
        this.keyPage = selectedPage(false);
        pageStrip(false, page, 407.0f);
        int now = page == this.keyPage ? step % 16 : -1;
        float innerW = this.W - 34.0f;
        frame(9.0f, 63.0f, this.W - 9.0f, 142.0f, 0xFFE6DEEE);
        float cellW = (innerW + 6.0f) / 6.0f;
        for (int slot = 0; slot < 4; slot++) {
            RectF r = this.rect[slot + SLOT];
            r.set((slot * cellW) + 17.0f, 71.0f, (((slot + 1) * cellW) + 17.0f) - 6.0f, 134.0f);
            slot(slot, r, this.paint == slot + 1, slotNow == slot);
        }
        float w = cellW - 6.0f;
        small(17, (cellW * 4.0f) + 17.0f, 71.0f, w, 63.0f, "Rest", this.paint == 5 ? PEACH : WHITE, this.paint == 5);
        small(8, (cellW * 5.0f) + 17.0f, 71.0f, w, 63.0f, "Presets", YELLOW, false);
        frame(9.0f, 148.0f, this.W - 9.0f, 212.0f, FROST);
        float knobW = (innerW - 103.0f) / 4.0f;
        left("Pattern", 19.0f, 170.0f, 18.0f, DARK, this.heavy, 93.0f);
        left((this.song.chordTicks() / 1920) + " × 4/4", 20.0f, 191.0f, 14.0f, DIM, this.bold, 90.0f);
        float knobW6 = knobW - 6.0f;
        small(13, 126.0f, 156.0f, knobW6, 48.0f, "Step  " + DIV[this.song.division], SKY, false);
        small(14, knobW + 126.0f, 156.0f, knobW6, 48.0f, "Gate  " + GATE[this.song.gate], WHITE, false);
        small(15, (2.0f * knobW) + 126.0f, 156.0f, knobW6, 48.0f, "Swing  " + Math.round(((this.song.swing * 100.0f) / 24.0f) + 50.0f) + "%", WHITE, false);
        small(16, (knobW * 3.0f) + 126.0f, 156.0f, knobW6, 48.0f, "Undo", this.previous != null ? MINT : FOG, false);
        stepFrame(218.0f, 182.0f);
        for (int cell = 0; cell < 16; cell++) {
            float y = ((cell / 8) * 86) + 226;
            int index = (this.keyPage * 16) + cell;
            int value = this.song.grid[index]; // 0 empty, 1–4 slot A–D, 5 rest
            RectF key = stepKey(cell, y, 79.0f, value == 0 ? 0 : value == 5 ? PEACH : TINT[value - 1], now == cell);
            left("" + (index + 1), key.left + 9.0f, y + 15.0f, 14.0f, value == 0 ? WHITE : DARK, this.bold, 25.0f);
            if (value > 0 && value < 5) {
                text("" + (char) (value + 64), key.right - 29.0f, y + 14.0f, 14.0f, INK, this.heavy, 18.0f);
            }
            String label = value == 5 ? "×" : value == 0 ? "–" : this.chords[this.song.seq[value - 1]].name;
            text(label, key.centerX(), y + 43.0f, 22.0f, value == 0 ? QUIET : INK, this.heavy, key.width() - 10.0f);
            if (now == cell) {
                box(key.left + 8.0f, y + 65.0f, ((key.width() - 18.0f) * fraction) + key.left + 9.0f, y + 69.0f, 2.0f, value == 0 ? FOCUS : INK);
            }
        }
    }

    void options(String[] labels, int selected, int first, int columns, float top, float height) {
        float cellW = (this.surface.width() - 39.0f) / columns;
        int k = 0;
        while (k < labels.length) {
            boolean on = k == selected;
            small(first + k, ((k % columns) * cellW) + this.surface.left + 23.0f, top + ((k / columns) * (height + 8.0f)), cellW - 8.0f, height, labels[k], on ? PINK : WHITE, on);
            k++;
        }
    }

    /** The Sound menu: four families in four columns, each name over the middle of its keys. */
    void sounds(float x, float top, float width) {
        float cellW = (this.surface.width() - 39.0f) / 4.0f;
        for (int f = 0; f < 4; f++) {
            float cx = this.surface.left + 23.0f + f * cellW;
            text(Music.FAMILY[f], cx + (cellW - 8.0f) / 2.0f, top + 5.5f, 12.0f, DIM, this.heavy, cellW - 12.0f);
            for (int k = Music.FAMILY_START[f]; k < Music.FAMILY_START[f + 1]; k++) {
                int row = k - Music.FAMILY_START[f];
                float y = top + 20.0f + row * 50.0f;
                boolean on = k == this.song.patch;
                small(100 + k, cx, y, cellW - 8.0f, 42.0f, Music.PATCH[k], on ? PINK : WHITE, on);
            }
        }
        left("22 instruments, each with its own attack, body and air.", x, top + 330.0f, 15.0f, DIM, this.bold, width - 48.0f);
    }

    /** A key of the Keys effects: its name, and below it what a tap does. */
    void effectKey(int index, float x, float y, float w, String label, String under, boolean on) {
        RectF r = this.rect[index];
        r.set(x, y, x + w, y + 64.0f);
        key(r, on ? PINK : WHITE, on, 11.0f, 5.0f);
        float lift = on ? 1.0f : -2.0f;
        text(label, r.centerX(), r.centerY() - 9.0f + lift, 18.0f, INK, this.heavy, w - 14.0f);
        text(under, r.centerX(), r.centerY() + 15.0f + lift, 12.0f, DIM, this.bold, w - 14.0f);
    }

    void slide(int index, float y, String label, int percent) {
        float x0 = this.surface.left + 22.0f;
        float x1 = this.surface.right - 22.0f;
        left(label, x0 + 2.0f, y, 17.0f, INK, this.heavy, 92.0f);
        RectF r = this.rect[index + 150];
        r.set(x0 + 95.0f, y - 19.0f, x1 - 56.0f, y + 19.0f);
        float knobX = r.left + ((r.width() * percent) / 100.0f);
        line(r.left, y, r.right, y, 8.0f, 0xFFDFC5B7);
        line(r.left, y, knobX, y, 8.0f, LINE);
        disk(knobX, y, 12.0f, LINE);
        disk(knobX, y, 10.0f, TINT[index]);
        text(percent + "%", x1 - 19.0f, y, 15.0f, INK, this.bold, 49.0f);
    }

    /** A slider in one of two columns (0 left, 1 right) of a dialog, with its value written as {@code shown}. */
    void half(int index, int column, float y, String label, int percent, String shown) {
        float colW = (this.surface.width() - 44.0f) / 2.0f;
        float x0 = this.surface.left + 22.0f + column * (colW + 8.0f);
        float x1 = x0 + colW - 8.0f;
        left(label, x0 + 2.0f, y, 16.0f, INK, this.heavy, 62.0f);
        RectF r = this.rect[index + 150];
        r.set(x0 + 80.0f, y - 19.0f, x1 - 66.0f, y + 19.0f);
        float knobX = r.left + ((r.width() * percent) / 100.0f);
        line(r.left, y, r.right, y, 8.0f, 0xFFDFC5B7);
        line(r.left, y, knobX, y, 8.0f, LINE);
        disk(knobX, y, 12.0f, LINE);
        disk(knobX, y, 10.0f, TINT[index]);
        text(shown, x1 - 28.0f, y, 14.0f, INK, this.bold, 60.0f);
    }

    /** The band a dialog's title stands in: as wide as the dialog, straight below. */
    void header(RectF s) {
        box(s.left + 3.0f, s.top + 3.0f, s.right - 3.0f, s.top + 62.0f, 16.0f, 0xFFE4DCEF);
        box(s.left + 3.0f, s.top + 32.0f, s.right - 3.0f, s.top + 62.0f, 0.0f, 0xFFE4DCEF);
        box(s.left + 3.0f, s.top + 61.0f, s.right - 3.0f, s.top + 62.3f, 0.0f, 0xFFB5A6BF);
    }

    void dialog() {
        if (this.menu == Browser.MENU) {
            this.browser.draw();
            return;
        }
        this.cv.drawColor(0xAE201A2C);
        float width = Math.min(this.W - 40.0f, 632.0f);
        float halfH = new int[]{0, 430, 376, 354, 245, 452, 422, 340, 264, 434, 424, 269, 199, 424, 236, 204, 400}[this.menu] / 2.0f;
        if (this.menu == 16) {
            // as tall as the list of songs
            int rows = Math.max(1, (Math.min(Songs.list(this.app.getFilesDir()).length, 10) + 1) / 2);
            halfH = (128.0f + rows * 58.0f) / 2.0f;
        }
        this.surface.set((this.W - width) / 2.0f, 232.0f - halfH, (this.W + width) / 2.0f, halfH + 232.0f);
        float x = this.surface.left + 24.0f;
        float titleY = this.surface.top + 33.0f;
        box(this.surface.left - 2.0f, this.surface.top - 2.0f, this.surface.right + 2.0f, 5.0f + this.surface.bottom, 20.0f, LINE);
        box(this.surface.left, this.surface.top, this.surface.right, this.surface.bottom, 19.0f, FROST);
        header(this.surface);
        left(this.menu == 14 ? "Part " + SongPanel.letter(this.deck.chosen) : TITLE[this.menu], x, titleY, 25.0f, INK, this.heavy, width - 120.0f);
        // the × ends where the keys below it end
        disk(this.surface.right - 43.0f, titleY, 19.0f, PINK);
        text("×", this.surface.right - 43.0f, titleY - 1.0f, 29.0f, INK, this.heavy, 28.0f);
        float top = this.surface.top + 71.0f;
        if (this.menu == 6 && this.tape) {
            this.deck.help(x, top, width);
            return;
        }
        if (this.menu < 9 && (this.menu != 6 || (!this.drums && !this.sampler))) {
            switch (this.menu) {
                case 1:
                    sounds(x, top, width);
                    break;
                case 2:
                    options(Music.N, this.song.key, 100, 6, top, 46.0f);
                    options(Music.MODE, this.song.mode, 120, 3, top + 115.0f, 46.0f);
                    options(new String[]{"Octave −1", "Octave 0", "Octave +1"}, this.song.oct + 1, 130, 3, top + 231.0f, 49.0f);
                    break;
                case 3:
                    text(this.song.bpm + " bpm", this.W / 2.0f, top + 22.0f, 32.0f, INK, this.heavy, width - 48.0f);
                    options(new String[]{"−10", "−1", "+1", "+10"}, -1, 140, 4, top + 59.0f, 58.0f);
                    options(new String[]{"72", "84", "90", "110", "120", "128"}, -1, 100, 6, top + 131.0f, 57.0f);
                    options(new String[]{this.taps >= 2 ? "Tap  ·  " + this.taps + " taps" : "Tap the beat here"}, -1, 144, 1, top + 197.0f, 58.0f);
                    break;
                case 4:
                    options(Music.STYLE, this.song.style, 100, 3, top, 67.0f);
                    break;
                case 5:
                    float third = (width - 48.0f - 16.0f) / 3.0f;
                    effectKey(100, x, top, third, "Chorus", this.song.chorus ? "on  ·  tap for off" : "off  ·  tap for on", this.song.chorus);
                    effectKey(101, x + third + 8.0f, top, third, "Reverb  ·  " + Rack.REVERBS[this.song.revMachine] + " ›", "Plate › Hall › Spring", false);
                    effectKey(102, x + (third + 8.0f) * 2.0f, top, third, "Delay  ·  " + Rack.DELAYS[this.song.dlyMachine] + " ›", "Digital › Bucket › Tape", false);
                    slide(0, top + 104.0f, "Tone", this.song.tone);
                    slide(1, top + 152.0f, "Reverb", this.song.rev);
                    slide(2, top + 200.0f, "Delay", this.song.dly);
                    slide(3, top + 248.0f, "Bass", this.song.bass);
                    small(140, x, top + 280.0f, width - 48.0f, 46.0f, "Master  ·  " + Beat.COLORS[this.song.beat.mode], LILAC, false);
                    left("The Keys' own reverb and delay. The Master's reverb and delay stay for Drums and Bitey only.", x, top + 350.0f, 14.0f, DIM, this.bold, width - 48.0f);
                    break;
                case 6:
                    String[] help = {"Playing", "Press a key or slide between keys. HOLD keeps the chord.", "Joystick", "Pull from the centre to change a chord for a moment. Tap a label to lock", "that direction, tap the centre to free it. Try 1 and down-right for Am9.", "Chords and pattern", "Tap A–D, then a key for a new chord. For a variation, lock a direction first.", "Below, turn pages on with + or off with −. A letter shows that page.", "Follow moves the view with the music. The arrow saves the whole cycle."};
                    int extra = 0;
                    for (int row = 0; row < help.length; row++) {
                        boolean heading = row == 0 || row == 2 || row == 5;
                        if (heading && row > 0) {
                            extra += 11;
                        }
                        left(help[row], x, extra + 11.0f + top + (row * 25), heading ? 18.0f : 16.0f, heading ? 0xFFA24166 : INK, heading ? this.heavy : this.medium, width - 48.0f);
                    }
                    float w = width - 48.0f;
                    left("Bitey 0.9   ·   Salamander Grand Piano, Alexander Holm", x, top + 280.0f, 14.0f, DIM, this.bold, w);
                    left("CC BY 3.0   ·   stereo samples, trimmed and adapted   ·   Nunito OFL", x, top + 302.0f, 14.0f, DIM, this.bold, w);
                    break;
                case 7:
                    float lineW = width - 48.0f;
                    if (!this.song.tape.isEmpty()) {
                        options(new String[]{"Song  ·  WAV", "Loop  ·  WAV", "Loop  ·  MIDI"}, -1, 100, 3, top, 65.0f);
                        int parts = this.song.tape.parts.length;
                        left("Song  ·  " + parts + (parts == 1 ? " part" : " parts") + "  ·  " + SongPanel.time(this.song.tape.end) + "   ·   Loop  ·  " + (this.song.total() / 1920) + " × 4/4  ·  " + this.song.bpm + " BPM", x, top + 92.0f, 16.0f, INK, this.bold, lineW);
                        left("WAV includes the master. MIDI carries the loop's chords, drums and bites.", x, top + 122.0f, 16.0f, DIM, this.bold, lineW);
                        songKeys(top + 154.0f);
                        break;
                    }
                    options(new String[]{"WAV  ·  48 kHz", "MIDI  ·  note"}, -1, 100, 2, top, 65.0f);
                    left("WAV includes the master. MIDI carries the chords, drums and bites.", x, top + 92.0f, 16.0f, INK, this.bold, lineW);
                    left("Whole cycle  ·  " + (this.song.total() / 1920) + " × 4/4  ·  " + this.song.bpm + " BPM", x, top + 122.0f, 16.0f, DIM, this.bold, lineW);
                    songKeys(top + 154.0f);
                    break;
                case 8:
                    options(new String[]{"Four chords", "Bounce", "Offbeat", "Shuffle", "Clear active"}, -1, 100, 3, top, 58.0f);
                    left("Undo brings the old pattern back.", x, top + 154.0f, 16.0f, DIM, this.bold, width - 48.0f);
                    break;
            }
            return;
        }
        if (this.menu == 16) {
            songList(x, top, width);
            return;
        }
        this.box2.dialog(x, top, width);
    }

    /** Save menu: the song as a new song on the phone, or another one opened. */
    void songKeys(float top) {
        int slot = this.prefs.getInt("slot", -1);
        boolean any = Songs.list(this.app.getFilesDir()).length > 0;
        options(new String[]{"Save as new song", any ? "Open a song  ›" : "Open a song"}, -1, 110, 2, top, 58.0f);
        if (slot >= 0) {
            left("This is " + Songs.name(slot) + ". It is kept as you play.", this.surface.left + 24.0f, top + 82.0f, 15.0f, DIM, this.bold, this.surface.width() - 48.0f);
        } else {
            left("Your song is kept as you play. Save it as a new song to keep this version.", this.surface.left + 24.0f, top + 82.0f, 15.0f, DIM, this.bold, this.surface.width() - 48.0f);
        }
    }

    int[] listed = new int[0];

    /** Open a song: the saved songs, the last changed first (the open one marked). */
    void songList(float x, float top, float width) {
        File files = this.app.getFilesDir();
        int[] ids = Songs.list(files);
        this.listed = Arrays.copyOf(ids, Math.min(ids.length, 10));
        int slot = this.prefs.getInt("slot", -1);
        String[] labels = new String[this.listed.length];
        int selected = -1;
        java.text.SimpleDateFormat when = new java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale.UK);
        for (int i = 0; i < labels.length; i++) {
            labels[i] = Songs.name(this.listed[i]) + "  ·  " + when.format(new java.util.Date(Songs.changed(files, this.listed[i])));
            if (this.listed[i] == slot) {
                selected = i;
            }
        }
        if (labels.length == 0) {
            left("No saved songs yet. Save as new song keeps one.", x, top + 20.0f, 16.0f, INK, this.bold, width - 48.0f);
            return;
        }
        options(labels, selected, 100, 2, top, 50.0f);
        left("The song you play now is kept first, nothing is lost.", x, top + ((labels.length + 1) / 2) * 58.0f + 22.0f, 15.0f, DIM, this.bold, width - 48.0f);
    }

    /** Copies the song being played into a new song on the phone. */
    void saveAs() {
        final File files = this.app.getFilesDir();
        final int[] state = snapshot(this.song);
        final int drum = this.box2.selected;
        final boolean held = this.hold;
        SampleFiles.worker.execute(() -> {
            try {
                final int id = Songs.fresh(files);
                Songs.store(files, id, state, drum, held);
                this.app.runOnUiThread(() -> {
                    this.prefs.edit().putInt("slot", id).apply();
                    this.app.toast("Saved as " + Songs.name(id) + ".");
                    invalidate();
                });
            } catch (Exception e) {
                this.app.runOnUiThread(() -> this.app.toast("The song could not be saved."));
            }
        });
    }

    /** Keeps the song being played, puts song {@code id} in its place and starts the app again on it. */
    void openSong(final int id) {
        final int slot = this.prefs.getInt("slot", -1);
        if (id == slot) {
            this.app.toast(Songs.name(id) + " is the one you play.");
            return;
        }
        if (this.app.files.busy >= 0 || !this.app.files.ready || this.deck.bouncing) {
            this.app.toast("One moment, still working on a sound.");
            return;
        }
        stop();
        final File files = this.app.getFilesDir();
        final int[] state = snapshot(this.song);
        final int drum = this.box2.selected;
        final boolean held = this.hold;
        this.opening = true;
        this.app.toast("Opening " + Songs.name(id) + "…");
        SampleFiles.worker.execute(() -> {
            try {
                boolean kept = slot >= 0 && Songs.slot(files, slot).isDirectory();
                final int keep = kept ? slot : Songs.fresh(files);
                Songs.store(files, keep, state, drum, held);
                final Songs.State next = Songs.bring(files, id);
                this.app.runOnUiThread(() -> {
                    SharedPreferences.Editor editor = this.prefs.edit();
                    for (int i = 0; i < next.state.length; i++) {
                        editor.putInt("s" + i, next.state[i]);
                    }
                    editor.putInt("selectedDrum", next.drum).putBoolean("hold", next.hold).putInt("slot", id).commit();
                    this.app.toast((kept ? "" : "Your song is kept as " + Songs.name(keep) + ". ") + Songs.name(id) + " is open.");
                    this.app.recreate();
                });
            } catch (Exception e) {
                this.app.runOnUiThread(() -> {
                    this.opening = false;
                    this.app.toast("The song could not be opened.");
                });
            }
        });
    }

    @Override // android.view.View
    public void onDraw(Canvas canvas) {
        float inset;
        super.onDraw(canvas);
        this.cv = canvas;
        if (Build.VERSION.SDK_INT >= 28 && getRootWindowInsets() != null && getRootWindowInsets().getDisplayCutout() != null) {
            DisplayCutout displayCutout = getRootWindowInsets().getDisplayCutout();
            inset = Math.max(displayCutout.getSafeInsetLeft(), displayCutout.getSafeInsetRight());
        } else {
            inset = 0.0f;
        }
        float w = getWidth() - (inset * 2.0f);
        float h = getHeight();
        this.W = Math.max(776.0f, Math.min(1100.0f, (w * 464.0f) / h));
        this.scale = Math.min(w / this.W, h / 464.0f);
        this.ox = (getWidth() - (this.scale * this.W)) / 2.0f;
        this.oy = (getHeight() - (this.scale * 464.0f)) / 2.0f;
        this.split = Math.max(263.0f, Math.min(302.0f, this.W * 0.295f));
        this.cx = (this.split + 3.0f) / 2.0f;
        this.cy = 324.0f;
        canvas.save();
        canvas.translate(this.ox, this.oy);
        canvas.scale(this.scale, this.scale);
        box(0.0f, 0.0f, this.W, 464.0f, 0.0f, CASE);
        topBar();
        Engine engine = this.app.speaker == null ? null : this.app.speaker.engine;
        int drumStep = -1;
        int slotNow = (!this.song.run || engine == null) ? -1 : engine.slot;
        int step = (!this.song.run || engine == null) ? -1 : engine.step;
        float fraction = engine == null ? 0.0f : engine.fraction;
        float peak = engine != null ? engine.peak : 0.0f;
        int playing = this.song.sequence() ? slotNow < 0 ? -1 : this.song.seq[slotNow] : this.song.live;
        int shown = playing >= 0 ? playing : this.armed >= 0 ? this.song.seq[this.armed] : ((this.last / 10) * 10) + this.joy;
        if (this.song.run && this.song.part >= 0 && engine != null && engine.cueShown == this.song.cue && !engine.tapePlaying && !this.song.hasNotes()) {
            // the song has played to its end and the loop after it has no steps: stop
            stop();
        }
        if (this.tape) {
            this.deck.draw(engine);
        } else if (this.sampler) {
            this.snack.draw(engine);
        } else if (this.drums) {
            DrumPanel drumPanel = this.box2;
            if (this.song.run && engine != null) {
                drumStep = engine.drums.step;
            }
            drumPanel.draw(drumStep);
        } else if (this.pattern) {
            sequencer(step, slotNow, fraction);
        } else {
            brand(shown, playing >= 0, peak);
            controls();
            palette(slotNow);
            frame(9.0f, 194.0f, this.split - 6.0f, 456.0f, 0xFFE9D8DA);
            stick(shown);
            keyboard(shown, playing >= 0);
        }
        if (this.menu > 0) {
            dialog();
        }
        this.drawnMenu = this.menu;
        this.cv.restore();
        this.cv = null;
        this.drawnLook = look(engine);
        removeCallbacks(this.watch);
        if (animating(engine, peak)) {
            postDelayed(this.watch, 36L);
        }
    }

    /** Whether the screen may still move by itself (playing, a chord ringing, the mic, a bite lit, a bounce). */
    boolean animating(Engine engine, float peak) {
        return this.song.run || this.song.live >= 0 || peak > 0.003f || this.app.mic.open || (this.sampler && engine != null && engine.bites.lit != 0) || (this.tape && this.deck.bouncing);
    }

    /** What the last frame showed of the engine (see look); a new frame is drawn only when it changes. */
    long drawnLook;

    /**
     * Everything moving that this screen draws from the engine, rounded to what can be seen: the step and slot, the
     * level bar's 37 bars, a playhead in 1/200 steps. The screen used to redraw 28 times a second all the time the
     * song played, even when nothing on it had moved; now it redraws only when something did (less heat).
     */
    long look(Engine engine) {
        if (engine == null) {
            return 0L;
        }
        long h = engine.step * 31L + engine.slot;
        h = h * 31L + (this.song.run ? 1 : 0) + (engine.tapePlaying ? 2 : 0) + engine.cueShown * 4L;
        if (this.tape) {
            h = h * 1009L + (long) (engine.tapeShown / 480.0) + (long) (engine.loopShown * 200.0f) * 7919L;
            h = h * 31L + (this.deck.bouncing ? 1 : 0);
        } else if (this.sampler) {
            h = h * 1009L + engine.bites.lit + engine.bites.step * 257L + (long) (engine.bites.playPos * 200.0f) * 65537L;
            h = h * 31L + (long) (engine.bites.sweep * 200.0f);
        } else if (this.drums) {
            h = h * 31L + engine.drums.step;
        } else if (this.pattern) {
            h = h * 1009L + (long) (engine.fraction * 200.0f);
        } else {
            // the Keys screen: the level's 37 bars and the cat (who sings with the level and blinks)
            h = h * 31L + (long) (engine.peak * 37.0f);
            h = h * 2L + (SystemClock.uptimeMillis() % 3340 < 128 ? 1 : 0);
        }
        return this.app.mic.open ? h ^ android.os.SystemClock.uptimeMillis() : h;
    }

    /** Looks every 36 ms whether the screen has moved; draws only then. */
    final Runnable watch = new Runnable() {
        @Override
        public void run() {
            Engine engine = Panel.this.app.speaker == null ? null : Panel.this.app.speaker.engine;
            if (look(engine) != Panel.this.drawnLook) {
                invalidate();
            } else if (animating(engine, engine == null ? 0.0f : engine.peak)) {
                postDelayed(this, 36L);
            }
        }
    };

    void close() {
        if (this.menu == Browser.MENU) {
            this.browser.closed();
        }
        this.drawnMenu = 0;
        this.menu = 0;
        this.taps = 0;
        this.sliderID = -1;
        this.slider = -1;
        for (int r = 100; r < this.rect.length; r++) {
            this.rect[r].setEmpty();
        }
        save();
        invalidate();
    }

    boolean back() {
        if (this.menu > 0) {
            close();
            return true;
        }
        if (this.app.mic.open) {
            this.app.mic.cancel();
            return true;
        }
        if (this.tape) {
            this.tape = false;
            this.deck.cancel();
            invalidate();
            return true;
        }
        if (this.sampler) {
            this.sampler = false;
            invalidate();
            return true;
        }
        if (this.drums) {
            this.drums = false;
            invalidate();
            return true;
        }
        if (!this.pattern) {
            return false;
        }
        this.pattern = false;
        invalidate();
        return true;
    }

    void update() {
        this.app.update(this.song);
        this.app.files.tune();
        invalidate();
    }

    void stop() {
        SnackPanel snackPanel = this.snack;
        SnackPanel snackPanel2 = this.snack;
        this.box2.touch = -1;
        this.box2.warmID = -1;
        snackPanel2.volID = -1;
        snackPanel.touch = -1;
        snackPanel.lift(-1);
        removeCallbacks(this.releaseTap);
        this.sliderID = -1;
        this.slider = -1;
        this.drawCell = -1;
        this.drawID = -1;
        this.armed = -1;
        this.pad = -1;
        this.joyID = -1;
        this.padID = -1;
        this.joy = 0;
        this.sticky = 0;
        this.jy = 0.0f;
        this.jx = 0.0f;
        this.deck.cancel();
        this.song.run = false;
        this.song.live = -1;
        this.song.part = -1;
        update();
    }

    /** Plays the song from part {@code part} and on into the loop; -1 plays only the loop. */
    void play(int part) {
        boolean song = part >= 0 && !this.song.tape.isEmpty();
        stop();
        if (!song && !this.song.hasNotes()) {
            this.app.toast("Turn on at least one track with steps.");
            return;
        }
        this.song.part = song ? Math.min(part, this.song.tape.parts.length - 1) : -1;
        this.song.cue++;
        this.song.run = true;
        update();
    }

    void modifier(int dir) {
        if (dir != this.joy) {
            this.joy = dir;
            if (this.song.live >= 0) {
                this.song.live = ((this.song.live / 10) * 10) + this.joy;
                this.last = this.song.live;
                update();
            }
        }
        invalidate();
    }

    void moveJoy(float x, float y) {
        float dx = x - this.cx;
        float dy = y - this.cy;
        float dist = (float) Math.hypot(dx, dy);
        if (Math.hypot(x - this.startX, y - this.startY) > 13.0d) {
            this.dragStick = true;
        }
        float k = Math.min(0.56f, 29.0f / Math.max(1.0f, dist));
        this.jx = k * dx;
        this.jy = k * dy;
        modifier(Stick.pick(dx, dy, this.joy));
    }

    void liftJoy() {
        this.joyID = -1;
        if (this.fromRim && !this.dragStick && SystemClock.uptimeMillis() - this.joyTime < 370) {
            this.sticky = this.joy != this.sticky ? this.joy : 0;
        } else {
            this.sticky = 0;
        }
        modifier(this.sticky);
        if (this.joy == 0) {
            this.jy = 0.0f;
            this.jx = 0.0f;
        } else {
            this.jx = ((float) Math.cos(((this.joy - 3) * 3.141592653589793d) / 4.0d)) * 24.0f;
            this.jy = ((float) Math.sin(((this.joy - 3) * 3.141592653589793d) / 4.0d)) * 24.0f;
        }
        invalidate();
    }

    int find(int first, int count, float x, float y) {
        for (int r = first; r < first + count; r++) {
            if (this.rect[r].contains(x, y)) {
                return r;
            }
        }
        return -1;
    }

    void press(int degree, boolean fresh) {
        removeCallbacks(this.releaseTap);
        this.pressedAt = SystemClock.uptimeMillis();
        this.pad = degree;
        int code = (degree * 10) + this.joy;
        if (this.hold && fresh && this.armed < 0 && code == this.song.live) {
            this.song.live = -1;
        } else {
            this.song.trigger++;
            this.song.live = code;
            this.last = code;
            if (this.armed >= 0) {
                this.song.seq[this.armed] = code;
                this.armed = -1;
                save();
            }
        }
        update();
    }

    void endShortTap() {
        if (this.padID >= 0 || this.hold) {
            return;
        }
        this.song.live = -1;
        update();
    }

    void liftPad() {
        this.pad = -1;
        this.padID = -1;
        if (!this.hold) {
            long wait = (this.pressedAt + 75) - SystemClock.uptimeMillis();
            if (wait > 0) {
                postDelayed(this.releaseTap, wait);
                return;
            }
            this.song.live = -1;
        }
        update();
    }

    void moveSlider(float x) {
        RectF r = this.rect[this.slider];
        int value = Math.max(0, Math.min(100, Math.round(((x - r.left) * 100.0f) / r.width())));
        if (this.menu >= 9) {
            this.box2.slide(this.slider - 150, value);
        } else if (this.slider == 150) {
            this.song.tone = value;
        } else if (this.slider == 151) {
            this.song.rev = value;
        } else if (this.slider == 152) {
            this.song.dly = value;
        } else {
            this.song.bass = value;
        }
        update();
    }

    void choose(int pointer, float x, float y) {
        if (!this.surface.contains(x, y) || (x > this.surface.right - 66.0f && y < this.surface.top + 68.0f)) {
            close();
            return;
        }
        int hit = find(100, this.rect.length - 100, x, y);
        if (hit < 0) {
            return;
        }
        int option = hit - 100;
        if (this.menu == 16) {
            if (option >= 0 && option < this.listed.length) {
                int id = this.listed[option];
                close();
                openSong(id);
            }
            return;
        }
        if (this.menu == 7 && (hit == 110 || hit == 111)) {
            if (hit == 110) {
                close();
                saveAs();
            } else if (Songs.list(this.app.getFilesDir()).length == 0) {
                this.app.toast("No saved songs yet. Save as new song keeps one.");
            } else {
                close();
                this.menu = 16;
                invalidate();
            }
            return;
        }
        if (this.menu >= 9) {
            if (hit < 150) {
                this.box2.choose(hit);
                return;
            }
            this.slider = hit;
            this.sliderID = pointer;
            moveSlider(x);
            return;
        }
        switch (this.menu) {
            case 1:
                this.song.patch = option;
                break;
            case 2:
                if (hit >= 130) {
                    this.song.oct = (hit - 130) - 1;
                } else if (hit >= 120) {
                    this.song.mode = hit - 120;
                } else {
                    this.song.key = option;
                }
                rebuild();
                update();
                save();
                return;
            case 3:
                if (hit == 144) {
                    tapTempo();
                    return;
                }
                if (hit >= 140) {
                    this.song.bpm = Math.max(50, Math.min(180, this.song.bpm + new int[]{-10, -1, 1, 10}[hit - 140]));
                    update();
                    save();
                    return;
                }
                this.song.bpm = new int[]{72, 84, 90, 110, 120, 128}[option];
                break;
            case 4:
                this.song.style = option;
                break;
            case 5:
                if (hit == 140) {
                    close();
                    this.menu = 9;
                    invalidate();
                    return;
                } else if (hit >= 150) {
                    this.slider = hit;
                    this.sliderID = pointer;
                    moveSlider(x);
                    return;
                } else {
                    // Chorus on/off; Reverb and Delay: a tap moves to the next machine
                    if (option == 0) {
                        this.song.chorus = !this.song.chorus;
                    } else if (option == 1) {
                        this.song.revMachine = (this.song.revMachine + 1) % Rack.REVERBS.length;
                    } else if (option == 2) {
                        this.song.dlyMachine = (this.song.dlyMachine + 1) % Rack.DELAYS.length;
                    }
                    update();
                    save();
                    invalidate();
                    return;
                }
            case 6:
            default:
                return;
            case 7:
                close();
                stop();
                if (!this.song.tape.isEmpty()) {
                    if (option == 0) {
                        this.app.exportSong();
                    } else {
                        this.app.export(option == 2);
                    }
                    return;
                }
                this.app.export(option == 1);
                return;
            case 8:
                this.previous = snapshot(this.song);
                if (option == 4) {
                    for (int page = 0; page < 4; page++) {
                        if ((this.song.pages & (1 << page)) != 0) {
                            int from = page * 16;
                            Arrays.fill(this.song.grid, from, from + 16, 0);
                        }
                    }
                    stop();
                    break;
                } else {
                    this.song.groove(option);
                    break;
                }
        }
        close();
        update();
    }

    /** Tap tempo: the tempo of the last taps (up to 8); a pause over 2 s starts counting again. */
    final long[] tapTimes = new long[8];
    int taps;

    void tapTempo() {
        long now = android.os.SystemClock.uptimeMillis();
        if (this.taps > 0 && now - this.tapTimes[(this.taps - 1) % 8] > 2000L) {
            this.taps = 0;
        }
        this.tapTimes[this.taps % 8] = now;
        this.taps++;
        int n = Math.min(this.taps, 8);
        if (n >= 2) {
            long first = this.tapTimes[(this.taps - n) % 8];
            double beat = (now - first) / (double) (n - 1);
            int bpm = (int) Math.round(60000.0d / beat);
            // a tap far outside the range: count it half or double
            while (bpm > 180 && bpm / 2 >= 50) {
                bpm /= 2;
            }
            while (bpm < 50 && bpm * 2 <= 180) {
                bpm *= 2;
            }
            this.song.bpm = Math.max(50, Math.min(180, bpm));
            update();
            save();
        }
        invalidate();
    }

    void patternTap(int pointer, float x, float y) {
        if (this.rect[3].contains(x, y)) {
            this.menu = 3;
            invalidate();
            return;
        }
        if (this.rect[8].contains(x, y)) {
            this.menu = 8;
            invalidate();
            return;
        }
        if (this.rect[17].contains(x, y)) {
            this.paint = 5;
            invalidate();
            return;
        }
        int slot = find(20, 4, x, y);
        if (slot >= 0) {
            this.paint = (slot - 20) + 1;
            invalidate();
            return;
        }
        int cell = find(40, 16, x, y);
        if (cell >= 0) {
            this.drawID = pointer;
            this.drawCell = ((this.keyPage * 16) + cell) - 40;
            this.previous = snapshot(this.song);
            int[] grid = this.song.grid;
            int index = this.drawCell;
            int value = this.song.grid[this.drawCell] != this.paint ? this.paint : 0;
            this.drawVal = value;
            grid[index] = value;
            update();
            return;
        }
        if (this.rect[16].contains(x, y)) {
            if (this.previous == null) {
                return;
            }
            Music old = restore(this.previous);
            this.previous = snapshot(this.song);
            this.song.grid = old.grid;
            this.song.pages = old.pages;
            this.song.used = old.used;
            this.keyPage = selectedPage(false);
            this.song.division = old.division;
            this.song.gate = old.gate;
            this.song.swing = old.swing;
            update();
            save();
            return;
        }
        if (this.rect[13].contains(x, y)) {
            this.previous = snapshot(this.song);
            this.song.division = (this.song.division + 1) % 3;
        } else if (this.rect[14].contains(x, y)) {
            this.previous = snapshot(this.song);
            this.song.gate = (this.song.gate + 1) % 3;
        } else {
            if (!this.rect[15].contains(x, y)) {
                return;
            }
            this.previous = snapshot(this.song);
            this.song.swing = (this.song.swing + 1) % 5;
        }
        update();
        save();
    }

    /** Play / Stop: on the Song screen Play plays the song from the start, elsewhere the loop. */
    void transport() {
        if (this.song.run) {
            stop();
            return;
        }
        play(this.tape ? 0 : -1);
    }

    void tap(int pointer, float x, float y) {
        if (this.menu > 0) {
            if (this.menu == Browser.MENU) {
                if (this.drawnMenu == Browser.MENU) {
                    this.browser.down(pointer, x, y);
                }
                return;
            }
            if (this.menu == this.drawnMenu) {
                choose(pointer, x, y);
                return;
            }
            return;
        }
        if (this.app.mic.open) {
            if (this.sampler && this.rect[SnackPanel.LOAD].contains(x, y)) {
                this.app.mic.tap();
                return;
            }
            return;
        }
        int which = 3;
        int tab = find(56, 4, x, y);
        if (tab >= 0) {
            if (!this.pattern) {
                if (tab - 56 == screen()) {
                    return;
                }
            }
            removeCallbacks(this.releaseTap);
            this.song.live = -1;
            this.joyID = -1;
            this.padID = -1;
            this.pad = -1;
            this.armed = -1;
            this.joy = 0;
            this.sticky = 0;
            this.jy = 0.0f;
            this.jx = 0.0f;
            this.sampler = tab == 58;
            this.drums = tab == 57;
            this.tape = tab == 59;
            this.deck.cancel();
            this.pattern = false;
            SnackPanel snackPanel = this.snack;
            SnackPanel snackPanel2 = this.snack;
            this.box2.touch = -1;
            this.box2.warmID = -1;
            snackPanel2.volID = -1;
            snackPanel.touch = -1;
            snackPanel.lift(-1);
            this.drawCell = -1;
            this.drawID = -1;
            save();
            update();
            return;
        }
        if (this.rect[10].contains(x, y)) {
            transport();
            return;
        }
        if (this.rect[62].contains(x, y)) {
            this.menu = 9;
            invalidate();
            return;
        }
        if (this.rect[7].contains(x, y) || this.rect[6].contains(x, y) || this.rect[3].contains(x, y)) {
            if (this.rect[7].contains(x, y)) {
                which = 7;
            } else if (this.rect[6].contains(x, y)) {
                which = 6;
            }
            this.menu = which;
            invalidate();
            return;
        }
        if (this.tape) {
            this.deck.tap(pointer, x, y);
            return;
        }
        int shownPage = this.drumPage;
        int pagesBefore = this.song.beat.pages;
        if ((this.sampler || this.drums || this.pattern) && pageTap(x, y)) {
            int held = find(86, 4, x, y);
            if (this.drums && held >= 0 && this.drawID < 0 && this.box2.touch < 0) {
                this.pageHoldID = pointer;
                this.pageHoldFrom = shownPage;
                this.pageHoldTo = held - 86;
                this.pageHoldNew = this.song.beat.pages != pagesBefore;
                removeCallbacks(this.pageCopy);
                postDelayed(this.pageCopy, 450L);
            }
            return;
        }
        if (this.sampler) {
            this.snack.tap(pointer, x, y);
            return;
        }
        if (this.drums) {
            this.box2.touch(pointer, x, y);
            return;
        }
        if (this.pattern) {
            patternTap(pointer, x, y);
            return;
        }
        int knob = find(1, 7, x, y);
        if (knob >= 0) {
            this.menu = knob;
            invalidate();
            return;
        }
        if (this.rect[11].contains(x, y)) {
            removeCallbacks(this.releaseTap);
            this.song.live = -1;
            this.armed = -1;
            this.pad = -1;
            this.joyID = -1;
            this.padID = -1;
            this.sticky = 0;
            this.joy = 0;
            this.jy = 0.0f;
            this.jx = 0.0f;
            this.pattern = true;
            update();
            return;
        }
        if (this.rect[9].contains(x, y)) {
            this.hold = !this.hold;
            if (this.padID < 0 && !this.hold) {
                this.song.live = -1;
            }
            save();
            update();
            return;
        }
        int slot = find(20, 4, x, y);
        if (slot >= 0) {
            int wasArmed = this.armed;
            int lock = this.sticky;
            removeCallbacks(this.releaseTap);
            this.song.live = -1;
            this.joyID = -1;
            this.pad = -1;
            this.padID = -1;
            modifier(lock);
            update();
            if (lock != 0) {
                double angle = ((lock - 3) * 3.141592653589793d) / 4.0d;
                this.jx = ((float) Math.cos(angle)) * 24.0f;
                this.jy = ((float) Math.sin(angle)) * 24.0f;
            }
            int picked = slot - 20;
            this.armed = wasArmed != picked ? picked : -1;
            invalidate();
            return;
        }
        float dist = (float) Math.hypot(x - this.cx, y - this.cy);
        if (dist < Math.min(124.0f, (this.split / 2.0f) - 13.0f) && this.joyID < 0) {
            this.joyID = pointer;
            this.startX = x;
            this.startY = y;
            this.joyTime = SystemClock.uptimeMillis();
            this.fromRim = dist >= 65.0f;
            this.dragStick = false;
            if (!this.fromRim) {
                this.sticky = 0;
                modifier(0);
            }
            moveJoy(x, y);
            return;
        }
        int pad = find(30, 7, x, y);
        if (pad != -1) {
            this.padID = pointer;
            press(pad - 30, true);
        }
    }

    @Override // android.view.View
    public boolean onTouchEvent(MotionEvent e) {
        if (this.opening) {
            return true;
        }
        int hit;
        int degree;
        int cell;
        int action = e.getActionMasked();
        int index = e.getActionIndex();
        int id = e.getPointerId(index);
        if (action == 0 || action == 5) {
            tap(id, (e.getX(index) - this.ox) / this.scale, (e.getY(index) - this.oy) / this.scale);
        } else if (action == 2) {
            if (this.menu == Browser.MENU) {
                for (int p = 0; p < e.getPointerCount(); p++) {
                    this.browser.move(e.getPointerId(p), (e.getX(p) - this.ox) / this.scale, (e.getY(p) - this.oy) / this.scale);
                }
                return true;
            }
            int sliderAt = e.findPointerIndex(this.sliderID);
            if (sliderAt >= 0 && (this.menu == 5 || this.menu == 10 || this.menu == 9 || this.menu == 13)) {
                moveSlider((e.getX(sliderAt) - this.ox) / this.scale);
            }
            if (this.tape && this.menu == 0) {
                for (int p = 0; p < e.getPointerCount(); p++) {
                    this.deck.move(e.getPointerId(p), (e.getX(p) - this.ox) / this.scale, (e.getY(p) - this.oy) / this.scale);
                }
                return true;
            }
            if (this.menu != 0 || this.app.mic.open || this.tape) {
                return true;
            }
            if (this.sampler) {
                for (int p = 0; p < e.getPointerCount(); p++) {
                    this.snack.move(e.getPointerId(p), (e.getX(p) - this.ox) / this.scale, (e.getY(p) - this.oy) / this.scale);
                }
                return true;
            }
            if (this.drums) {
                int warmAt = e.findPointerIndex(this.box2.warmID);
                if (warmAt >= 0) {
                    this.box2.dragWarm((e.getX(warmAt) - this.ox) / this.scale);
                }
                int drumAt = e.findPointerIndex(this.box2.touch);
                if (drumAt >= 0) {
                    this.box2.move(this.box2.touch, (e.getX(drumAt) - this.ox) / this.scale, (e.getY(drumAt) - this.oy) / this.scale);
                }
                return true;
            }
            if (this.pattern) {
                int drawAt = e.findPointerIndex(this.drawID);
                if (drawAt >= 0 && (cell = find(40, 16, (e.getX(drawAt) - this.ox) / this.scale, (e.getY(drawAt) - this.oy) / this.scale)) >= 0) {
                    int column = cell - 40;
                    if ((this.keyPage * 16) + column != this.drawCell) {
                        int cellIndex = column + (this.keyPage * 16);
                        if (cellIndex / 8 == this.drawCell / 8) {
                            Arrays.fill(this.song.grid, Math.min(cellIndex, this.drawCell), Math.max(cellIndex, this.drawCell) + 1, this.drawVal);
                        } else {
                            this.song.grid[cellIndex] = this.drawVal;
                        }
                        this.drawCell = cellIndex;
                        update();
                    }
                }
                return true;
            }
            int joyAt = e.findPointerIndex(this.joyID);
            if (joyAt >= 0) {
                moveJoy((e.getX(joyAt) - this.ox) / this.scale, (e.getY(joyAt) - this.oy) / this.scale);
            }
            int padAt = e.findPointerIndex(this.padID);
            if (padAt >= 0 && (hit = find(30, 7, (e.getX(padAt) - this.ox) / this.scale, (e.getY(padAt) - this.oy) / this.scale)) >= 0 && (degree = hit - 30) != this.pad) {
                press(degree, false);
            }
        } else if (action == 1 || action == 6) {
            lift(id);
        } else if (action == 3) {
            // the system took the touch (the notification shade, a gesture): every finger is let go, the song plays on;
            // nothing a tap would do happens (a part held does not start, a held filter stays)
            this.deck.cancel();
            this.browser.lift(-1, true);
            this.snack.lift(-1);
            for (int p = 0; p < e.getPointerCount(); p++) {
                lift(e.getPointerId(p));
            }
        }
        return true;
    }

    /** A finger let go (or taken by the system). */
    private void lift(int id) {
        this.deck.lift(id);
        this.browser.lift(id, false);
        if (id == this.pageHoldID) {
            removeCallbacks(this.pageCopy);
            this.pageHoldID = -1;
        }
        if (id == this.snack.touch) {
            this.snack.touch = -1;
            save();
        }
        if (id == this.snack.volID) {
            this.snack.volID = -1;
            save();
        }
        this.snack.lift(id);
        if (id == this.box2.touch) {
            this.box2.touch = -1;
            save();
        }
        if (id == this.box2.warmID) {
            this.box2.liftWarm();
        }
        if (id == this.padID) {
            liftPad();
        }
        if (id == this.joyID) {
            liftJoy();
        }
        if (id == this.drawID) {
            this.drawCell = -1;
            this.drawID = -1;
            save();
        }
        if (id == this.sliderID) {
            this.slider = -1;
            this.sliderID = -1;
            save();
        }
    }
}
