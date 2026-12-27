package hr.sedam.music;

import android.graphics.RectF;
import java.util.Arrays;

/** Drums screen: 8 pads, the selected pad's 16 steps, sample strip, and the Master / 303 / Pekara dialogs. */
final class DrumPanel {
    static final int BACK = 68;
    static final int BEATS = 11;
    static final int BUS = 62;
    static final int[] COLOR = {Panel.PINK, Panel.PEACH, Panel.YELLOW, Panel.MINT, Panel.SKY, Panel.LILAC, 0xFFF8B5DC, 0xFFACD6C4};
    static final int D = 70;
    static final int DTOGGLE = 83;
    static final int EDIT = 64;
    static final int HOME_SAMPLE = 15;
    static final int KITS = 61;
    static final int KTOGGLE = 82;
    static final int LOAD = 63;
    static final int MIXER = 9;
    static final int MUTE = 65;
    static final int OVEN = 14;
    static final int PADS = 10;
    static final int RECORD = 13;
    static final int RESET = 12;
    static final int SHUFFLE = 66;
    static final int STR = 79;
    static final int SWITCH = 60;
    static final int WIPE = 67;
    int from;
    final Panel p;
    int padAt;
    int paint;
    int prevPages;
    int prevSwing;
    int prevUsed;
    int[] previous;
    int selected;
    int brush = 1;
    int touch = -1;
    /** Warm key: the pointer holding it, where it went down, the amount then, and whether it was dragged. */
    static final int WARM = 84;
    int warmID = -1;
    float warmX;
    int warmFrom;
    boolean warmMoved;

    DrumPanel(Panel panel) {
        this.p = panel;
    }

    void icon(int pad, float x, float y) {
        int i2;
        if (pad == 0) {
            this.p.disk(x, y, 13.0f, Panel.INK);
            this.p.disk(x, y, 10.0f, COLOR[pad]);
            this.p.arc(x, y, 7.0f, 160.0f, 103.0f, 2.0f, Panel.INK);
            this.p.disk(x + 4.0f, y + 4.0f, 3.0f, Panel.INK);
            return;
        }
        if (pad == 1) {
            this.p.box(x - 13.0f, y - 4.0f, x + 13.0f, y + 9.0f, 4.0f, Panel.INK);
            float f3 = y - 1.0f;
            float f4 = 5.0f + y;
            this.p.box(x - 11.0f, f3, x + 11.0f, f4, 1.0f, COLOR[pad]);
            for (int i3 = -1; i3 < 2; i3++) {
                float f5 = x + (i3 * 7);
                this.p.line(f5, f3, f5, f4, 1.8f, Panel.INK);
            }
            float f6 = y - 7.0f;
            this.p.line(x - 12.0f, y - 12.0f, x - 2.0f, f6, 2.0f, Panel.INK);
            this.p.line(x + 3.0f, f6, x + 12.0f, y - 13.0f, 2.0f, Panel.INK);
            return;
        }
        if (pad == 2) {
            i2 = 3;
        } else {
            if (pad != 3) {
                if (pad == 4) {
                    int i4 = 0;
                    for (int i5 = 3; i4 < i5; i5 = i5) {
                        float f7 = ((i4 * 8) + x) - 8.0f;
                        float f8 = f7 - 2.0f;
                        float f9 = f7 + 2.0f;
                        this.p.line(f8, y - 9.0f, f9, y, 3.5f, Panel.INK);
                        this.p.line(f9, y, f8, y + 9.0f, 3.5f, Panel.INK);
                        i4++;
                    }
                    return;
                }
                if (pad != 5) {
                    if (pad == 6) {
                        this.p.cv.save();
                        this.p.cv.rotate(32.0f, x, y);
                        this.p.box(x - 8.0f, y - 13.0f, x + 8.0f, y + 13.0f, 7.0f, Panel.INK);
                        this.p.box(x - 6.0f, y - 5.0f, x + 6.0f, y + 5.0f, 1.0f, COLOR[pad]);
                        for (int i6 = -1; i6 < 2; i6++) {
                            this.p.disk((i6 * 4) + x, y, 1.2f, Panel.INK);
                        }
                        this.p.cv.restore();
                        return;
                    }
                    int length = Panel.SIGNS.length;
                    for (int i7 = 0; i7 < length; i7++) {
                        float f10 = (Panel.SIGNS[i7] * 8) + x;
                        float f11 = f10 - 6.0f;
                        float f12 = f10 + 6.0f;
                        this.p.box(f11, y - 6.0f, f12, y + 8.0f, 3.0f, Panel.INK);
                        float f13 = y - 9.0f;
                        this.p.line(f11, f13, f12, f13, 2.0f, Panel.INK);
                        this.p.line(f10, y - 3.0f, f10, y + 4.0f, 1.5f, COLOR[pad]);
                    }
                    return;
                }
                float f14 = y + 5.0f;
                this.p.arc(x, f14, 10.0f, 180.0f, 180.0f, 2.0f, Panel.INK);
                float f15 = x + 13.0f;
                this.p.line(x - 13.0f, f14, f15, f14, 3.3f, Panel.INK);
                this.p.line(x + 2.0f, y - 7.0f, f15, y - 14.0f, 3.0f, Panel.INK);
                return;
            }
            i2 = 3;
        }
        this.p.line(x, y - 11.0f, x, y + 11.0f, 2.0f, Panel.INK);
        float f16 = y + 12.0f;
        this.p.line(x - 8.0f, f16, x + 8.0f, f16, 2.0f, Panel.INK);
        float f17 = x - 12.0f;
        float f18 = y + 2.0f;
        float f19 = x + 12.0f;
        this.p.line(f17, f18, f19, f18, 3.3f, Panel.INK);
        this.p.line(f17, y - (pad == 2 ? i2 : 6), f19, y - (pad == 2 ? i2 : 11), 3.3f, Panel.INK);
    }

    void pads(int step) {
        float markY;
        RectF key;
        int i2;
        int i3;
        Beat beat = this.p.song.beat;
        float padW = (this.p.W - 25.0f) / 8.0f;
        int pad = 0;
        while (pad < 8) {
            float x = (pad * padW) + 16.0f;
            boolean chosen = this.selected == pad;
            RectF r = this.p.rect[pad + 70];
            r.set(x, 71.0f, (x + padW) - 7.0f, 155.0f);
            if (chosen) {
                this.p.box(x - 2.5f, 68.5f, r.right + 2.5f, r.bottom + 2.5f, 17.0f, Panel.INK);
            }
            this.p.key(r, beat.muted(pad) ? 0xFFDDCFCB : COLOR[pad], chosen, 15.0f, 7.0f);
            float cx = r.centerX();
            float top = chosen ? 74.0f : 71.0f;
            int number = pad + 1;
            float numberX = x + 9.0f;
            float numberY = top + 15.0f;
            this.p.left("" + number, numberX, numberY, 12.0f, Panel.INK, this.p.bold, 19.0f);
            boolean hit = step >= 0 && !beat.muted(pad) && !beat.drumOff() && beat.gain[pad] > 0 && beat.drumVol > 0 && beat.steps[((this.p.drumPage * 128) + (pad * 16)) + step] > 0;
            int hitColor = Panel.WHITE;
            if (hit) {
                markY = numberY;
                key = r;
                this.p.snack.face(cx, top + 19.0f, 0.79f, pad, true);
                hitColor = Panel.WHITE;
                this.p.star(key.right - 13.0f, markY, 6.0f, Panel.WHITE);
            } else {
                markY = numberY;
                key = r;
                icon(pad, cx, 22.0f + top);
            }
            if (beat.muted(pad)) {
                this.p.text("×", key.right - 13.0f, markY, 19.0f, Panel.INK, this.p.heavy, 15.0f);
            } else if (!hit) {
                this.p.disk(key.right - 13.0f, markY, 4.0f, 0x58403649);
            }
            this.p.text(Beat.LABEL[pad], cx, top + 48.0f, 17.0f, Panel.INK, this.p.heavy, key.width() - 12.0f);
            float stepW = (key.width() - 18.0f) / 16.0f;
            for (int s = 0; s < 16; s++) {
                int velocity = beat.steps[(this.p.drumPage * 128) + (pad * 16) + s];
                float sx = numberX + (s * stepW);
                Panel pen = this.p;
                float base = top + 70.0f;
                float barTop = base - (velocity == 0 ? 3.0f : velocity / 14.0f);
                float sx1 = (sx + stepW) - 1.0f;
                pen.box(sx, barTop, sx1, base, 1.0f, velocity == 0 ? 0x44423649 : step == s ? hitColor : Panel.INK);
            }
            pad = number;
        }
    }

    void wave() {
        Beat beat = this.p.song.beat;
        Sample sample = beat.sound(this.selected);
        float right = this.p.W * 0.335f;
        this.p.box(16.0f, 163.0f, right, 224.0f, 13.0f, Panel.LINE);
        this.p.box(18.0f, 165.0f, right - 2.0f, 222.0f, 11.0f, Panel.DARK);
        this.p.left(!this.p.app.files.ready || this.p.app.files.busy == this.selected ? "Working…" : sample == null ? "No sound" : sample.name, 28.0f, 180.0f, 15.0f, Panel.WHITE, this.p.heavy, right - 108.0f);
        this.p.text(sample == null ? "" : (sample.frames() / 48) + " ms", right - 45.0f, 180.0f, 12.0f, Panel.MINT, this.p.mono, 66.0f);
        if (sample != null) {
            float barW = (right - 43.0f) / sample.peaks.length;
            for (int k = 0; k < sample.peaks.length; k++) {
                float h = (sample.peaks[k] * 13.0f) + 0.8f;
                float bx = (k * barW) + 29.0f;
                this.p.box(bx, 205.0f - h, Math.max(1.0f, 0.68f * barW) + bx, h + 205.0f, 1.0f, COLOR[this.selected]);
            }
        }
        float x0 = right + 9.0f;
        float cellW = ((this.p.W - x0) - 9.0f) / 6.0f;
        float keyW = cellW - 7.0f;
        this.p.small(63, x0, 164.0f, keyW, 58.0f, "Import", Panel.MINT, false);
        this.p.small(64, x0 + cellW, 164.0f, keyW, 58.0f, "Settings", Panel.WHITE, false);
        this.p.small(65, x0 + (2.0f * cellW), 164.0f, keyW, 58.0f, beat.muted(this.selected) ? "Unmute" : "Mute", beat.muted(this.selected) ? Panel.PINK : Panel.WHITE, beat.muted(this.selected));
        RectF swing = this.p.rect[66];
        float x4 = x0 + (4.0f * cellW);
        swing.set((3.0f * cellW) + x0, 164.0f, x4 - 7.0f, 222.0f);
        this.p.key(swing, Panel.SKY, false, 11.0f, 5.0f);
        float textW = cellW - 15.0f;
        this.p.text("Swing", swing.centerX(), 180.0f, 14.0f, Panel.INK, this.p.bold, textW);
        this.p.text(Math.round(((beat.swing * 100.0f) / 24.0f) + 50.0f) + "%", swing.centerX(), 202.0f, 18.0f, Panel.INK, this.p.heavy, textW);
        this.p.small(67, x4, 164.0f, keyW, 58.0f, "Clear", Panel.WHITE, false);
        this.p.small(68, x0 + (cellW * 5.0f), 164.0f, keyW, 58.0f, "Undo", this.previous == null ? 0xFFEADACB : Panel.PEACH, false);
    }

    void draw(int step) {
        int page = step < 0 ? -1 : step / 16;
        if (this.p.followDrums && this.touch < 0 && page >= 0) {
            this.p.drumPage = page;
        }
        this.p.drumPage = this.p.selectedPage(true);
        this.p.pageStrip(true, page, 407.0f);
        int now = page == this.p.drumPage ? step % 16 : -1;
        this.p.frame(9.0f, 63.0f, this.p.W - 9.0f, 231.0f, 0xFFFFE7EB);
        this.p.frame(9.0f, 236.0f, this.p.W - 9.0f, 285.0f, Panel.FROST);
        pads(now);
        wave();
        Beat beat = this.p.song.beat;
        this.p.stepFrame(291.0f, 109.0f);
        int cell = 0;
        while (cell < 16) {
            float y = ((cell / 8) * 51) + 298;
            int value = beat.steps[(this.p.drumPage * 128) + (this.selected * 16) + cell];
            boolean on = value > 0;
            RectF key = this.p.stepKey(cell, y, 44.0f, on ? COLOR[this.selected] : 0, cell == now);
            this.p.text("" + ((this.p.drumPage * 16) + cell + 1), key.centerX(), y + (on ? 15 : 21), on ? 19.0f : 17.0f, on ? Panel.INK : Panel.WHITE, this.p.heavy, key.width() - 18.0f);
            if (on) {
                int dot = -1;
                while (dot <= 1) {
                    float dx = dot * 11;
                    this.p.box((key.centerX() + dx) - 4.0f, y + 29.0f, key.centerX() + dx + 4.0f, y + 34.0f, 2.0f, dot == -1 || ((dot == 0 && value >= 80) || (dot == 1 && value > 108)) ? Panel.INK : 0x34423649);
                    dot++;
                }
            }
            cell++;
        }
        float w = this.p.W;
        float brushW = (w - 100.0f) * 0.151f;
        this.p.left("Hit", 17.0f, 260.0f, 16.0f, Panel.DIM, this.p.heavy, 62.0f);
        int b = 0;
        while (b < 3) {
            this.p.small(b + 79, (b * brushW) + 83.0f, 241.0f, brushW - 6.0f, 39.0f, Beat.BRUSH[b], b == this.brush ? COLOR[this.selected] : Panel.WHITE, b == this.brush);
            b++;
        }
        float x0 = (brushW * 3.0f) + 90.0f;
        float cellW = ((w - x0) - 10.0f) / 4.0f;
        float sepX = x0 - 6.0f;
        this.p.line(sepX, 243.0f, sepX, 278.0f, 1.5f, 0xFFC7B5CA);
        float keyW = cellW - 6.0f;
        this.p.small(61, x0, 241.0f, keyW, 39.0f, "Rhythm", Panel.YELLOW, false);
        warmKey(beat, x0 + cellW, keyW);
        this.p.small(82, x0 + (cellW * 2.0f), 241.0f, keyW, 39.0f, beat.keyOff() ? "1  Keys OFF" : "1  Keys ON", beat.keyOff() ? Panel.FOG : Panel.SKY, !beat.keyOff());
        this.p.small(83, x0 + (cellW * 3.0f), 241.0f, keyW, 39.0f, beat.drumOff() ? "2  Drums OFF" : "2  Drums ON", beat.drumOff() ? Panel.FOG : Panel.MINT, !beat.drumOff());
    }

    /** Warm: drag sideways for more or less, tap to switch it off and on (to compare). */
    void warmKey(Beat beat, float x, float keyW) {
        RectF r = this.p.rect[WARM];
        r.set(x, 241.0f, x + keyW, 280.0f);
        boolean on = beat.warmOn;
        this.p.key(r, on ? Panel.PEACH : Panel.FOG, this.warmID >= 0, 11.0f, 5.0f);
        float lift = this.warmID >= 0 ? 2.0f : 0.0f;
        this.p.text(on ? "Warm  " + beat.warm + "%" : "Warm  OFF", r.centerX(), 256.0f + lift, 16.0f, Panel.INK, this.p.heavy, keyW - 12.0f);
        float left = r.left + 12.0f;
        float right = r.right - 12.0f;
        this.p.box(left, 268.0f + lift, right, 272.0f + lift, 2.0f, 0x55423649);
        if (on) {
            this.p.box(left, 268.0f + lift, left + (right - left) * beat.warm / 100.0f, 272.0f + lift, 2.0f, 0xFFD9603B);
        }
    }

    void dragWarm(float x) {
        float dx = x - this.warmX;
        if (!this.warmMoved && Math.abs(dx) < 9.0f) {
            return;
        }
        this.warmMoved = true;
        Beat beat = this.p.song.beat;
        beat.warmOn = true;
        beat.warm = Math.max(0, Math.min(100, this.warmFrom + Math.round(dx * 100.0f / (this.p.rect[WARM].width() * 1.5f))));
        this.p.update();
    }

    void liftWarm() {
        this.warmID = -1;
        if (!this.warmMoved) {
            this.p.song.beat.warmOn = !this.p.song.beat.warmOn;
        }
        this.p.update();
        this.p.save();
    }

    void remember() {
        this.previous = (int[]) this.p.song.beat.steps.clone();
        this.prevSwing = this.p.song.beat.swing;
        this.prevPages = this.p.song.beat.pages;
        this.prevUsed = this.p.song.beat.used;
    }

    void restore() {
        if (this.previous == null) {
            return;
        }
        int[] steps = this.previous;
        int swing = this.prevSwing;
        int pages = this.prevPages;
        int used = this.prevUsed;
        remember();
        this.p.song.beat.pages = pages;
        this.p.song.beat.used = used;
        this.p.drumPage = this.p.selectedPage(true);
        this.p.song.beat.steps = steps;
        this.p.song.beat.swing = swing;
    }

    void touch(int pointer, float x, float y) {
        Beat beat = this.p.song.beat;
        int pad = this.p.find(70, 8, x, y);
        if (pad >= 0) {
            this.selected = pad - 70;
            this.p.save();
            this.p.app.audition(this.selected);
            this.p.invalidate();
            return;
        }
        int cell = this.p.find(40, 16, x, y);
        if (cell >= 0 && this.touch == -1) {
            this.touch = pointer;
            this.from = cell - 40;
            this.padAt = this.selected + (this.p.drumPage * 8);
            remember();
            int strength = Beat.STRENGTH[this.brush];
            int index = (this.padAt * 16) + this.from;
            int[] steps = beat.steps;
            int value = beat.steps[index] != strength ? strength : 0;
            this.paint = value;
            steps[index] = value;
            this.p.update();
            return;
        }
        if (this.p.rect[WARM].contains(x, y) && this.warmID < 0) {
            this.warmID = pointer;
            this.warmX = x;
            this.warmFrom = beat.warm;
            this.warmMoved = false;
            this.p.invalidate();
            return;
        }
        int picked = this.p.find(79, 3, x, y);
        if (picked >= 0) {
            this.brush = picked - 79;
            this.p.invalidate();
            return;
        }
        if (this.p.rect[64].contains(x, y)) {
            this.p.menu = 10;
        } else if (this.p.rect[61].contains(x, y)) {
            this.p.menu = 11;
        } else {
            if (this.p.rect[63].contains(x, y)) {
                this.p.app.pick(this.selected);
                return;
            }
            if (this.p.rect[65].contains(x, y)) {
                beat.mute ^= 1 << this.selected;
            } else if (this.p.rect[66].contains(x, y)) {
                remember();
                beat.swing = (beat.swing + 1) % 5;
            } else if (this.p.rect[67].contains(x, y)) {
                remember();
                int first = (this.p.drumPage * 128) + (this.selected * 16);
                Arrays.fill(beat.steps, first, first + 16, 0);
            } else if (this.p.rect[68].contains(x, y)) {
                restore();
            } else if (this.p.rect[82].contains(x, y)) {
                beat.soloOff ^= 1;
            } else if (this.p.rect[83].contains(x, y)) {
                beat.soloOff ^= 2;
            }
        }
        if (this.p.menu == 0) {
            this.p.update();
            this.p.save();
        } else {
            this.p.invalidate();
        }
    }

    void move(int pointer, float x, float y) {
        int cell;
        if (pointer != this.touch || (cell = this.p.find(40, 16, x, y) - 40) < 0 || cell == this.from) {
            return;
        }
        int base = this.padAt * 16;
        if (cell / 8 == this.from / 8) {
            Arrays.fill(this.p.song.beat.steps, Math.min(this.from, cell) + base, base + Math.max(this.from, cell) + 1, this.paint);
        } else {
            this.p.song.beat.steps[base + cell] = this.paint;
        }
        this.from = cell;
        this.p.update();
    }

    void meter(float x, float y, float width, String label, float db, int color) {
        this.p.left(label, x, y, 15.0f, Panel.INK, this.p.heavy, 86.0f);
        float cellW = (width - 159.0f) / 22.0f;
        int k = 0;
        while (k < 22) {
            float kf = k;
            k++;
            this.p.box(94.0f + x + (kf * cellW), y - 6.0f, (k * cellW) + 92.0f + x, y + 6.0f, 2.0f, db > (24.0f * kf) / 22.0f ? color : 0xFFE6CBB7);
        }
        this.p.text((db > 0.45f ? "−" : "") + Math.round(db) + " dB", (x + width) - 29.0f, y, 14.0f, Panel.INK, this.p.heavy, 60.0f);
    }

    void dialog(float x, float top, float width) {
        int i;
        int i2;
        int i3;
        Engine engine;
        int i4;
        Beat beat;
        int i5;
        int i6;
        Beat beat2;
        int i7;
        int i8;
        boolean drumOff;
        int i9;
        Beat beat3 = this.p.song.beat;
        Engine engine2 = this.p.app.speaker == null ? null : this.p.app.speaker.engine;
        if (this.p.menu == 9) {
            this.p.small(130, (x + width) - 220.0f, top - 56.0f, 102.0f, 42.0f, this.p.song.run ? "Stop" : "Play", Panel.MINT, this.p.song.run);
        }
        switch (this.p.menu) {
            case 6:
                String[] strArr = this.p.sampler ? new String[]{"Eight bites", "Load takes a file, 6 s from the microphone or Marmalade. Bitey finds", "the hits, the tempo and where the music moves, and cuts 8 bites on them.", "Play", "Tap a face, then steps; tap a step again to take it off. Faces are pads:", "play them with your fingers. Settings: the bite's level, pitch, tone, space.", "In time", "On: bites follow the song's tempo and keep their pitch. Off: as recorded.", "Drag across the waveform for a filter sweep; let go and it opens again.", "Hold keeps the filter where you leave it; tap the waveform to open it."} : new String[]{"Rhythm", "Pick a pad, then tap or drag across the steps. + and − turn a page", "on or off; its letter opens it. Hold a page: the one you see is copied in.", "Your sample", "Import replaces the selected pad. At most the first six seconds are used.", "Settings: level, pan, decay, tone, reverb, delay, pitch. Mute silences it.", "Warm and Master", "Warm makes every pad mellow, each by its sound. Drag it; tap to compare.", "Master colours the mix and picks the song's reverb and delay.", "Turn Keys off below to play them live. The arrow saves WAV or MIDI."};
                int i10 = 0;
                while (i10 < strArr.length) {
                    boolean z = i10 % 3 == 0 && i10 < 9;
                    this.p.left(strArr[i10], x, top + 14.0f + (i10 * 27) + ((i10 / 3) * 9), z ? 19.0f : 16.0f, z ? 0xFFA24166 : Panel.INK, z ? this.p.heavy : this.p.medium, width - 48.0f);
                    i10++;
                }
                break;
            case 9:
                this.p.options(Beat.COLORS, beat3.mode, 100, 3, top, 46.0f);
                float f4 = x - 10.0f;
                float f5 = x + width;
                float f6 = f5 - 38.0f;
                this.p.frame(f4, top + 54.0f, f6, top + 211.0f, Panel.BEIGE);
                i = 2;
                i2 = 1;
                i3 = 4;
                engine = engine2;
                i4 = 0;
                beat = beat3;
                if (beat3.mode == 0) {
                    this.p.left("Clean output. Warm or Dusty add their character.", x, top + 74.0f, 16.0f, Panel.DIM, this.p.bold, width - 56.0f);
                    this.p.rect[150].setEmpty();
                } else {
                    this.p.slide(0, top + 74.0f, "Amount", beat3.amount);
                }
                this.p.slide(i3, top + 110.0f, "Body", beat.body);
                this.p.slide(i2, top + 146.0f, "Pump", beat.pump);
                // the rack: which reverb and which delay the whole song sends to; a tap moves to the next machine
                i5 = 3;
                i6 = i4;
                beat2 = beat;
                i7 = i;
                i8 = i2;
                float half = (f6 - f4 - 30.0f) / 2.0f;
                rackKey(123, f4 + 10.0f, top + 172.0f, half, "Reverb", Rack.REVERBS[beat.reverbMachine()]);
                rackKey(124, f4 + 20.0f + half, top + 172.0f, half, "Delay", Rack.DELAYS[beat.delayMachine()]);
                this.p.frame(f4, top + 218.0f, f6, top + 353.0f, 0xFFEBE6F4);
                int i11 = i6;
                while (i11 < i5) {
                    if (i11 == 0) {
                        drumOff = beat2.keyOff();
                    } else {
                        drumOff = i11 == i8 ? beat2.drumOff() : this.p.song.bites.mute;
                    }
                    if (i11 == 0) {
                        i9 = beat2.keyVol;
                    } else {
                        i9 = i11 == i8 ? beat2.drumVol : this.p.song.bites.gain;
                    }
                    int i12 = i11 == 0 ? Panel.SKY : i11 == i8 ? Panel.PINK : Panel.YELLOW;
                    int i13 = i11 == i7 ? 5 : i11 + 2;
                    float f7 = top + 243.0f + (i11 * 42);
                    int i14 = drumOff ? 0xFF82778E : Panel.DARK;
                    int i15 = i8;
                    int i16 = i7;
                    Beat beat4 = beat2;
                    int i17 = i5;
                    this.p.left(i11 == 0 ? "1  Keys" : i11 == i8 ? "2  Drums" : "3  Bitey", x, f7, 16.0f, i14, this.p.heavy, 86.0f);
                    RectF rectF = this.p.rect[i13 + 150];
                    rectF.set(x + 95.0f, f7 - 19.0f, f5 - 191.0f, f7 + 19.0f);
                    float knobX = rectF.left + ((rectF.width() * i9) / 100.0f);
                    this.p.line(rectF.left, f7, rectF.right, f7, 8.0f, 0xFFC7BBD5);
                    this.p.line(rectF.left, f7, knobX, f7, 8.0f, i14);
                    this.p.disk(knobX, f7, 12.0f, i14);
                    this.p.disk(knobX, f7, 10.0f, i12);
                    this.p.text(i9 + "%", f5 - 151.0f, f7, 15.0f, i14, this.p.heavy, 53.0f);
                    Panel panel2 = this.p;
                    int i18 = i11 + 120;
                    float f8 = f5 - 119.0f;
                    float f9 = f7 - 18.0f;
                    String str3 = drumOff ? "OFF" : "ON";
                    if (drumOff) {
                        i12 = Panel.WHITE;
                    }
                    panel2.small(i18, f8, f9, 72.0f, 36.0f, str3, i12, !drumOff);
                    i11++;
                    i7 = i16;
                    i8 = i15;
                    beat2 = beat4;
                    i5 = i17;
                }
                break;
            case 10:
            case 13: {
                // one channel: a drum pad (10) or a bite (13); the same seven settings
                boolean pad = this.p.menu == 10;
                int which = pad ? this.selected : this.p.snack.selected;
                Sample sample = pad ? beat3.samples[which] : null;
                String name = pad ? (sample == null ? Beat.LABEL[which] : sample.name) : "Bite " + (which + 1);
                int level = pad ? beat3.gain[which] : this.p.song.bites.level[which];
                int pitch = pad ? beat3.pitch[which] : this.p.song.bites.pitch[which];
                Strips strips = pad ? beat3.strips : this.p.song.bites.strips;
                float f10 = width - 48.0f;
                this.p.left(name, x, top + 8.0f, 18.0f, Panel.INK, this.p.heavy, f10);
                this.p.half(0, 0, top + 52.0f, "Level", level, level + "%");
                this.p.half(1, 1, top + 52.0f, "Pan", strips.pan[which], Strips.panText(strips.pan[which]));
                this.p.half(2, 0, top + 100.0f, "Decay", strips.decay[which], strips.decay[which] + "%");
                this.p.half(3, 1, top + 100.0f, "Tone", strips.tone[which], Strips.toneText(strips.tone[which]));
                this.p.half(4, 0, top + 148.0f, "Reverb", strips.rev[which], strips.rev[which] + "%");
                this.p.half(5, 1, top + 148.0f, "Delay", strips.dly[which], strips.dly[which] + "%");
                this.p.left("Pitch   " + (pitch > 0 ? "+" : "") + pitch + " semitones", x, top + 192.0f, 16.0f, Panel.INK, this.p.bold, f10);
                this.p.options(new String[]{"−12", "−1", "0", "+1", "+12"}, -1, 100, 5, top + 212.0f, 48.0f);
                this.p.options(pad ? new String[]{"Listen", "Import", "Kit sound"} : new String[]{"Listen", "Reset"}, -1, 120, pad ? 3 : 2, top + 272.0f, 50.0f);
                break;
            }
            case 11:
                this.p.options(Beat.KITS, -1, 100, 3, top, 58.0f);
                this.p.left("A rhythm changes every page that is on. Samples stay on the pads.", x, top + 159.0f, 16.0f, Panel.DIM, this.p.bold, width - 48.0f);
                break;
            case 12:
                this.p.left("Replace the sample on pad " + (this.selected + 1) + " with the kit sound?", x, top + 13.0f, 17.0f, Panel.INK, this.p.bold, width - 47.0f);
                this.p.options(new String[]{"Cancel", "Restore"}, -1, 100, 2, top + 54.0f, 56.0f);
                break;
            case 14:
                this.p.deck.menu(x, top, width);
                break;
            case 15:
                this.p.options(new String[]{"File", "Microphone  6 s", "Marmalade"}, -1, 100, 3, top + 6.0f, 62.0f);
                this.p.left("Bitey finds the hits and the tempo, cuts 8 bites and lays them out.", x, top + 101.0f, 15.0f, Panel.DIM, this.p.bold, width - 48.0f);
                break;
        }
    }

    /** A dialog slider moved: index is the slider (see the dialogs), value is 0–100. */
    void slide(int index, int value) {
        Beat beat = this.p.song.beat;
        if (this.p.menu == 10 || this.p.menu == 13) { // pad or bite settings
            boolean pad = this.p.menu == 10;
            int which = pad ? this.selected : this.p.snack.selected;
            Strips strips = pad ? beat.strips : this.p.song.bites.strips;
            if (index == 0) {
                if (pad) {
                    beat.gain[which] = value;
                } else {
                    this.p.song.bites.level[which] = value;
                }
            } else {
                // pan and tone snap to the middle near it
                int middle = (index == 1 || index == 3) && Math.abs(value - 50) <= 2 ? 50 : value;
                int[][] all = {null, strips.pan, strips.decay, strips.tone, strips.rev, strips.dly};
                all[index][which] = middle;
            }
        } else if (index == 0) { // Master: the colour's amount
            beat.amount = value;
        } else if (index == 1) {
            beat.pump = value;
        } else if (index == 2) {
            beat.keyVol = value;
        } else if (index == 4) {
            beat.body = value;
        } else if (index == 5) {
            this.p.song.bites.gain = value;
        } else {
            beat.drumVol = value;
        }
    }

    /** A key in the Master dialog that names a rack machine and moves to the next one on a tap. */
    private void rackKey(int index, float x, float y, float w, String label, String machine) {
        RectF r = this.p.rect[index];
        r.set(x, y, x + w, y + 32.0f);
        this.p.key(r, Panel.WHITE, false, 11.0f, 4.0f);
        float cy = r.centerY() - 1.0f;
        this.p.text(label, r.centerX() - w * 0.2f, cy, 15.0f, Panel.DIM, this.p.bold, w * 0.4f);
        this.p.text(machine + "  ›", r.centerX() + w * 0.14f, cy, 17.0f, Panel.INK, this.p.heavy, w * 0.5f);
    }

    void choose(int hit) {
        Beat beat = this.p.song.beat;
        int option = hit - 100;
        if (hit == 130 && this.p.menu == 9) {
            this.p.transport();
            return;
        }
        if (this.p.menu == 14) { // a part of the song
            this.p.deck.choose(option);
            return;
        }
        if (this.p.menu == 15) { // Load a sound into Bitey
            this.p.close();
            if (option == 0) {
                this.p.app.pick(8);
            } else if (option == 1) {
                this.p.app.mic.tap();
            } else if (option == 2) {
                this.p.app.files.install(8, null);
            }
            return;
        }
        if (this.p.menu == 9) {
            if (hit == 120 || hit == 121) {
                beat.soloOff ^= 1 << (hit - 120);
            } else if (hit == 122) {
                this.p.song.bites.mute = !this.p.song.bites.mute;
            } else if (hit == 123) {
                beat.reverb = (beat.reverbMachine() + 1) % 3;
            } else if (hit == 124) {
                beat.delay = (beat.delayMachine() + 1) % 3;
            } else if (option >= 0 && option < Beat.COLORS.length) {
                beat.mode = option;
            }
        }
        if (this.p.menu == 11) {
            remember();
            beat.preset(option);
            this.p.close();
        }
        if (this.p.menu == 10) {
            if (hit == 120) {
                this.p.app.audition(this.selected);
                return;
            }
            if (hit == 121) {
                this.p.close();
                this.p.app.pick(this.selected);
                return;
            } else {
                if (hit == 122) {
                    this.p.close();
                    this.p.menu = 12;
                    this.p.invalidate();
                    return;
                }
                beat.pitch[this.selected] = option != 2 ? Math.max(-12, Math.min(12, beat.pitch[this.selected] + new int[]{-12, -1, 0, 1, 12}[option])) : 0;
            }
        }
        if (this.p.menu == 13) { // bite settings
            Bites bites = this.p.song.bites;
            int which = this.p.snack.selected;
            if (hit == 120) {
                this.p.app.taste(Bites.cell(which));
                return;
            }
            if (hit == 121) {
                bites.level[which] = 80;
                bites.pitch[which] = 0;
                bites.strips.pan[which] = 50;
                bites.strips.decay[which] = 100;
                bites.strips.tone[which] = 50;
                bites.strips.rev[which] = 0;
                bites.strips.dly[which] = 0;
            } else if (option >= 0 && option < 5) {
                bites.pitch[which] = option != 2 ? Math.max(-12, Math.min(12, bites.pitch[which] + new int[]{-12, -1, 0, 1, 12}[option])) : 0;
            }
        }
        if (this.p.menu == 12) {
            this.p.close();
            if (option == 1 && this.p.app.files.ready && this.p.app.files.busy < 0) {
                this.p.app.files.install(this.selected, null);
            }
        }
        this.p.update();
        this.p.save();
    }
}
