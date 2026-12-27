package hr.sedam.music;

import android.graphics.RectF;
import java.util.Arrays;

/**
 * Bitey screen: the waveform with its real cuts and tempo, the "In time" switch, one Load button
 * (file, microphone or Marmalade), the 8 bites (faces: tap to play, several fingers at once), Undo / Clear /
 * Volume, and 16 steps.
 * Tapping a step puts the selected bite there (a trigger, as on the drum pads); tapping it again takes it off.
 * Dragging paints. Dragging across the waveform sweeps a filter over Bitey (left darker, right thinner); let go
 * and it glides open again, unless Hold is on: then it stays where it was left, a new drag moves it from there,
 * and a tap on the waveform opens it.
 */
final class SnackPanel {
    static final int LOAD = 70;
    static final int SYNC = 71;
    static final int HOLD = 72;
    static final int CLEAR = 94;
    static final int UNDO = 95;
    static final int LEVEL = 96;
    static final int SETTINGS = 98;
    static final int WAVE = 99;

    Bites before;
    int from;
    final Panel p;
    int page;
    int paint;
    int selected;
    int touch = -1;
    int volID = -1;
    /** The finger sweeping the filter, where it came down, and the sweep (-1 low-pass … 0 open … 1 high-pass). */
    int sweepID = -1;
    float sweepFrom;
    float sweep;
    /** Hold: the filter stays where the finger left it. */
    boolean hold;
    /** The sweeping finger has moved (a touch that did not move is a tap: with Hold it opens the filter). */
    private boolean swept;
    boolean follow = true;
    final int[] col = {Panel.PINK, Panel.PEACH, Panel.YELLOW, Panel.MINT, Panel.SKY, Panel.LILAC, 0xFFFAB7DE, 0xFFBAE5B4};

    SnackPanel(Panel panel) {
        this.p = panel;
    }

    void remember() {
        this.before = new Bites(this.p.song.bites);
    }

    void undo() {
        if (this.before == null) {
            return;
        }
        Bites old = this.before;
        Bites now = this.p.song.bites;
        remember();
        now.cells = old.cells;
        now.pages = old.pages;
        now.used = old.used;
        this.page = this.p.selectedPage(false);
    }

    /** A new sound was loaded: its home pattern is on, start from the first page. */
    void loaded() {
        this.selected = 0;
        this.page = 0;
    }

    void face(float x, float y, float size, int mood, boolean eating) {
        this.p.cv.save();
        this.p.cv.translate(x, y);
        this.p.cv.scale(size, size);
        boolean wink = mood == 1 || mood == 4 || mood == 7;
        for (int side : Panel.SIGNS) {
            float eyeX = side * 12;
            if (eating || mood == 3 || (wink && side > 0)) {
                this.p.arc(eyeX, -3.0f, 4.0f, 185.0f, 170.0f, 2.7f, Panel.INK);
            } else if (mood == 5) {
                this.p.disk(eyeX, -4.0f, 6.0f, Panel.INK);
                this.p.disk(eyeX, -4.0f, 3.8f, Panel.WHITE);
                this.p.disk(eyeX + 1.0f, -4.0f, 2.0f, Panel.INK);
            } else if (mood == 6) {
                this.p.line(eyeX - 3.0f, (-5) - side, eyeX + 3.0f, side - 5, 3.0f, Panel.INK);
            } else {
                this.p.box(eyeX - 2.6f, -9.0f, eyeX + 2.6f, 0.0f, 3.0f, Panel.INK);
                this.p.disk(eyeX - 0.6f, -7.0f, 1.0f, Panel.WHITE);
            }
            int cheek = side * 18;
            this.p.box(cheek - 4, 2.0f, cheek + 4, 6.0f, 2.0f, 0xFFED8391);
        }
        if (eating || mood == 2 || mood == 7) {
            this.p.box(-10.0f, 1.0f, 10.0f, eating ? 16.0f : 12.0f, 7.0f, Panel.INK);
            this.p.box(-5.0f, 1.3f, -0.5f, 6.0f, 1.0f, Panel.WHITE);
            this.p.box(0.5f, 1.3f, 5.0f, 6.0f, 1.0f, Panel.WHITE);
            this.p.box(-5.0f, eating ? 10.0f : 8.0f, 5.0f, eating ? 15.0f : 11.0f, 3.0f, Panel.ROSE);
        } else if (mood == 3) {
            this.p.disk(0.0f, 5.0f, 4.0f, Panel.INK);
        } else if (mood == 6) {
            this.p.arc(0.0f, 10.0f, 5.0f, 205.0f, 130.0f, 2.6f, Panel.INK);
        } else {
            this.p.arc(-3.5f, 3.0f, 3.5f, 10.0f, 160.0f, 2.1f, Panel.INK);
            this.p.arc(3.5f, 3.0f, 3.5f, 10.0f, 160.0f, 2.1f, Panel.INK);
        }
        if (mood == 5) {
            this.p.line(-6.0f, -4.0f, 6.0f, -4.0f, 2.0f, Panel.INK);
        }
        this.p.cv.restore();
    }

    void draw(Engine engine) {
        Panel p = this.p;
        Bites bites = p.song.bites;
        int step = engine != null && p.song.run ? engine.bites.step : -1;
        int playingPage = step < 0 ? -1 : step / 16;
        int lit = engine != null ? engine.bites.lit : 0;
        if (this.follow && this.touch < 0 && playingPage >= 0) {
            this.page = playingPage;
        }
        this.page = p.selectedPage(false);
        float W = p.W;
        p.frame(9.0f, 63.0f, W - 9.0f, 230.0f, Panel.BEIGE);
        p.frame(9.0f, 236.0f, W - 9.0f, 285.0f, Panel.FROST);

        float waveRight = W - 196.0f;
        wave(bites, waveRight, lit != 0, lit != 0 ? engine.bites.playPos : 0.0f);
        loadKey(W);

        // the 8 bites
        float faceW = (W - 25.0f) / 8.0f;
        for (int i = 0; i < 8; i++) {
            float x = i * faceW + 16.0f;
            boolean eating = ((lit >> i) & 1) != 0;
            RectF r = p.rect[i + 30];
            r.set(x, 157.0f, x + faceW - 7.0f, 222.0f);
            if (i == this.selected) {
                p.box(x - 2.7f, 154.0f, r.right + 2.7f, 225.0f, 15.0f, Panel.INK);
            }
            p.key(r, this.col[i], eating, 13.0f, 6.0f);
            p.left("" + (i + 1), x + 8.0f, 173.0f, 13.0f, Panel.INK, p.heavy, 15.0f);
            face(r.centerX(), eating ? 193.0f : 189.0f, 1.04f, i, eating);
            if (i == this.selected) {
                p.box(r.centerX() - 14.0f, 208.0f, r.centerX() + 14.0f, 212.0f, 2.0f, Panel.INK);
            }
            if (eating) {
                p.star(r.right - 13.0f, 172.0f, 6.0f, Panel.WHITE);
            }
        }

        // Undo, Clear, Settings (the selected bite's channel), Volume
        float keyW = Math.min(150.0f, (W - 40.0f) * 0.17f);
        p.small(UNDO, 16.0f, 241.0f, keyW, 39.0f, "Undo", this.before != null ? Panel.MINT : Panel.FOG, false);
        p.small(CLEAR, 24.0f + keyW, 241.0f, keyW, 39.0f, "Clear", Panel.WHITE, false);
        p.small(SETTINGS, 32.0f + 2.0f * keyW, 241.0f, keyW, 39.0f, "Settings", Panel.WHITE, false);
        float levelX = 48.0f + 3.0f * keyW;
        p.left("Volume  " + bites.gain + "%", levelX, 260.0f, 15.0f, Panel.INK, p.heavy, 120.0f);
        RectF level = p.rect[LEVEL];
        level.set(levelX + 118.0f, 236.0f, W - 15.0f, 286.0f);
        float x0 = level.left + 10.0f;
        float x1 = level.right - 10.0f;
        float knob = x0 + (x1 - x0) * bites.gain / 100.0f;
        p.line(x0, 260.0f, x1, 260.0f, 6.0f, 0xFFCFB5AB);
        p.line(x0, 260.0f, knob, 260.0f, 6.0f, Panel.INK);
        p.disk(knob, 260.0f, 11.0f, Panel.INK);
        p.disk(knob, 260.0f, 9.0f, Panel.MINT);

        // the steps
        p.stepFrame(291.0f, 109.0f);
        for (int i = 0; i < 16; i++) {
            float y = (i / 8) * 51 + 298;
            int at = this.page * 16 + i;
            int cell = bites.cells[at];
            int bite = cell > 0 ? Bites.bite(cell) : -1;
            RectF r = p.stepKey(i, y, 44.0f, cell > 0 ? this.col[bite] : 0, at == step);
            p.left("" + (at + 1), r.left + 8.0f, y + 13.0f, 13.0f, cell == 0 ? Panel.WHITE : Panel.INK, p.bold, 22.0f);
            if (cell == 0) {
                p.line(r.centerX() - 6.0f, y + 22.0f, r.centerX() + 6.0f, y + 22.0f, 2.4f, Panel.QUIET);
                continue;
            }
            face(r.centerX(), y + 25.0f, 0.62f, bite, false);
        }
        p.pageStrip(false, playingPage, 407.0f);
    }

    /** The dark waveform panel: name, tempo, bars, selected bite, In time switch, the bites with their cuts. */
    void wave(Bites bites, float right, boolean playing, float playPos) {
        Panel p = this.p;
        Sample sample = bites.sample;
        Bites.Cut chop = bites.chop != null && bites.chop.sample == sample ? bites.chop : null;
        p.box(16.0f, 71.0f, right, 150.0f, 15.0f, Panel.DARK);

        String name;
        String info;
        if (p.app.mic.open) {
            name = "Recording";
            info = (p.app.mic.progress / 100) / 10.0f + " s  of 6";
        } else if (p.app.files.busy == 8) {
            name = "Cutting…";
            info = "";
        } else if (sample == null) {
            name = "One moment…";
            info = "";
        } else {
            name = sample.name;
            info = chop == null ? "listening…" : "bite " + (this.selected + 1) + " / 8";
            if (chop != null && chop.map.bpm > 0.0f) {
                int found = Math.round(chop.map.bpm);
                String tempo = bites.sync && found != p.song.bpm ? found + " → " + p.song.bpm + " BPM" : found + " BPM";
                int bars = chop.map.bars;
                info = tempo + "  ·  " + (bars > 0 ? bars + (bars == 1 ? " bar" : " bars") + "  ·  " : "") + info;
            }
        }

        // In time switch
        RectF chip = p.rect[SYNC];
        chip.set(right - 126.0f, 76.0f, right - 9.0f, 99.0f);
        boolean tempo = chop != null && chop.map.bpm > 0.0f;
        if (sample == null || p.app.mic.open || p.app.files.busy == 8) {
            chip.setEmpty();
        } else if (!tempo) {
            p.text(chop == null ? "" : "no steady beat", chip.centerX(), chip.centerY(), 12.0f, Panel.QUIET, p.bold, chip.width());
        } else {
            boolean on = bites.sync;
            p.box(chip.left, chip.top, chip.right, chip.bottom, 11.5f, on ? Panel.MINT : 0xFF4C445C);
            if (on) {
                p.check(chip.left + 16.0f, chip.centerY(), Panel.INK);
            }
            p.text("In time", chip.centerX() + (on ? 8.0f : 0.0f), chip.centerY(), 13.0f, on ? Panel.INK : Panel.QUIET, p.heavy, chip.width() - 32.0f);
        }

        // Hold: the filter stays where it is let go
        RectF lock = p.rect[HOLD];
        if (chop == null || p.app.mic.open || p.app.files.busy == 8) {
            lock.setEmpty();
        } else {
            float r0 = chip.isEmpty() ? right - 9.0f : chip.left - 8.0f;
            lock.set(r0 - 82.0f, 76.0f, r0, 99.0f);
            boolean on = this.hold;
            int ink = on ? Panel.INK : Panel.QUIET;
            p.box(lock.left, lock.top, lock.right, lock.bottom, 11.5f, on ? Panel.YELLOW : 0xFF4C445C);
            float lx = lock.left + 17.0f;
            float ly = lock.centerY();
            p.box(lx - 5.5f, ly - 1.5f, lx + 5.5f, ly + 6.5f, 1.6f, ink);
            p.arc(lx, ly - 2.5f, 3.6f, 180.0f, 180.0f, 1.9f, ink);
            p.line(lx - 3.6f, ly - 2.5f, lx - 3.6f, ly - 1.0f, 1.9f, ink);
            p.line(lx + 3.6f, ly - 2.5f, lx + 3.6f, ly - 1.0f, 1.9f, ink);
            p.text("Hold", lock.centerX() + 9.0f, lock.centerY(), 13.0f, ink, p.heavy, lock.width() - 34.0f);
        }

        float textRight = lock.isEmpty() ? (chip.isEmpty() ? right - 12.0f : chip.left - 10.0f) : lock.left - 10.0f;
        float nameW = Math.min(p.measure(name, 14.0f, p.heavy), (textRight - 29.0f) * 0.45f);
        p.left(name, 29.0f, 87.0f, 14.0f, Panel.WHITE, p.heavy, nameW);
        if (!info.isEmpty()) {
            p.left(info, 29.0f + nameW + 14.0f, 87.0f, 13.0f, Panel.YELLOW, p.heavy, textRight - 43.0f - nameW);
        }

        // bites: peaks coloured by bite, the selected one lit, cut marks on top
        float x0 = 26.0f;
        float x1 = right - 10.0f;
        float width = x1 - x0;
        p.rect[WAVE].set(x0, 100.0f, x1, 150.0f);
        int frames = sample == null ? 1 : sample.frames();
        if (chop != null) {
            int s = this.selected;
            float a = x0 + width * chop.cuts[s] / frames;
            float b = x0 + width * chop.cuts[s + 1] / frames;
            if (b > a) {
                p.box(a, 104.0f, b, 145.0f, 5.0f, 0xFF594862);
            }
        }
        if (sample != null) {
            int n = sample.peaks.length;
            float colW = width / n;
            int bite = 0;
            for (int k = 0; k < n; k++) {
                int frame = (int) ((k + 0.5f) * frames / n);
                while (chop != null && bite < 7 && frame >= chop.cuts[bite + 1]) {
                    bite++;
                }
                float h = sample.peaks[k] * 17.0f + 0.8f;
                float x = x0 + k * colW;
                p.box(x + 0.6f, 125.0f - h, x + Math.max(1.4f, colW - 1.6f), 125.0f + h, 1.0f, chop == null ? Panel.QUIET : this.col[bite]);
            }
        }
        if (chop != null) {
            for (int i = 1; i < 8; i++) {
                if (chop.cuts[i] >= frames || chop.cuts[i] <= chop.cuts[i - 1]) {
                    continue;
                }
                float x = x0 + width * chop.cuts[i] / frames;
                p.line(x, 106.0f, x, 145.0f, 1.3f, Panel.WHITE);
                p.path.reset();
                p.path.moveTo(x - 4.0f, 102.0f);
                p.path.lineTo(x + 4.0f, 102.0f);
                p.path.lineTo(x, 108.0f);
                p.path.close();
                p.fill(Panel.WHITE);
                p.cv.drawPath(p.path, p.ink);
            }
        }
        if (this.sweep != 0.0f) {
            // the filter: the part of the sound it takes away is dimmed (highs on the right, lows on the left)
            float s = Math.abs(this.sweep);
            if (this.sweep < 0.0f) {
                p.box(x1 - width * s, 102.0f, x1, 148.0f, 5.0f, 0xB0201A2C);
            } else {
                p.box(x0, 102.0f, x0 + width * s, 148.0f, 5.0f, 0xB0201A2C);
            }
            String kind = this.sweep < 0.0f ? "Low-pass" : "High-pass";
            boolean held = this.hold && this.sweepID == -1;
            p.text(held ? kind + "  ·  held" : kind, (x0 + x1) / 2.0f, 125.0f, 15.0f, Panel.WHITE, p.heavy, 220.0f);
        }
        if (playing && chop != null) {
            int bite = Math.max(0, Math.min(7, (int) playPos));
            float frac = Math.max(0.0f, Math.min(1.0f, playPos - bite));
            float at = chop.cuts[bite] + frac * (chop.cuts[bite + 1] - chop.cuts[bite]);
            float x = x0 + width * at / frames;
            p.line(x, 102.0f, x, 147.0f, 2.0f, Panel.WHITE);
        }
    }

    /** One Load key: opens the chooser (file, microphone, Marmalade); while recording it stops the take. */
    void loadKey(float W) {
        Panel p = this.p;
        boolean recording = p.app.mic.open;
        RectF r = p.rect[LOAD];
        r.set(W - 188.0f, 72.0f, W - 16.0f, 150.0f);
        p.key(r, recording ? Panel.PINK : Panel.WHITE, recording, 13.0f, 5.0f);
        float x = r.centerX();
        if (recording) {
            p.box(x - 10.0f, 88.0f, x + 10.0f, 108.0f, 3.0f, Panel.INK);
        } else {
            float ax = x - 16.0f;
            p.line(ax, 88.0f, ax, 109.0f, 3.0f, Panel.INK);
            p.line(ax - 7.0f, 95.0f, ax, 88.0f, 3.0f, Panel.INK);
            p.line(ax + 7.0f, 95.0f, ax, 88.0f, 3.0f, Panel.INK);
            float mx = x + 16.0f;
            p.box(mx - 6.0f, 86.0f, mx + 6.0f, 103.0f, 6.0f, Panel.INK);
            p.box(mx - 3.5f, 88.5f, mx + 3.5f, 100.5f, 3.5f, 0xFFEF466E);
            p.arc(mx, 98.0f, 9.5f, 15.0f, 150.0f, 2.4f, Panel.INK);
            p.line(mx, 107.5f, mx, 111.0f, 2.4f, Panel.INK);
        }
        p.text(recording ? "Stop" : "Load", x, 130.0f, 17.0f, Panel.INK, p.heavy, r.width() - 12.0f);
    }

    /**
     * A finger let go: the filter glides open; with Hold it stays, and a tap that did not move opens it.
     * {@code pointer} -1 = every finger is gone (Stop, another screen): a held filter stays too.
     */
    void lift(int pointer) {
        if (pointer == this.sweepID || pointer < 0) {
            boolean tap = pointer >= 0 && !this.swept;
            this.sweepID = -1;
            if (!this.hold || tap) {
                sweep(0.0f);
            } else {
                this.p.invalidate();
            }
        }
    }

    private void sweep(float value) {
        this.sweep = value;
        Main app = this.p.app;
        if (app != null && app.speaker != null && app.speaker.engine != null) {
            app.speaker.engine.bites.sweep = value;
        }
        this.p.invalidate();
    }

    void level(float x) {
        RectF r = this.p.rect[LEVEL];
        this.p.song.bites.gain = Math.max(0, Math.min(100, Math.round(((x - r.left - 10.0f) * 100.0f) / (r.width() - 20.0f))));
        this.p.update();
    }

    /** Next state of a step tapped with the selected bite: a trigger, on or off (another bite's step becomes this one's). */
    int next(int cell) {
        return cell == 0 || Bites.bite(cell) != this.selected ? Bites.cell(this.selected) : 0;
    }

    void tap(int pointer, float x, float y) {
        Bites bites = this.p.song.bites;
        if (this.p.rect[LEVEL].contains(x, y)) {
            this.volID = pointer;
            level(x);
            return;
        }
        if (this.p.rect[WAVE].contains(x, y) && bites.chop != null && this.sweepID == -1) {
            this.sweepID = pointer;
            this.swept = false;
            // a held filter is picked up where it is
            this.sweepFrom = x - this.sweep * this.p.rect[WAVE].width() * 0.6f;
            return;
        }
        int bite = this.p.find(30, 8, x, y);
        if (bite >= 0) {
            this.selected = bite - 30;
            this.p.app.taste(Bites.cell(this.selected));
            this.p.invalidate();
            return;
        }
        int cell = this.p.find(40, 16, x, y);
        if (cell >= 0 && this.touch == -1) {
            remember();
            this.touch = pointer;
            this.from = this.page * 16 + cell - 40;
            this.paint = next(bites.cells[this.from]);
            bites.cells[this.from] = this.paint;
            this.p.update();
            if (this.paint > 0 && !this.p.song.run) {
                this.p.app.taste(this.paint);
            }
            return;
        }
        if (this.p.rect[LOAD].contains(x, y)) {
            this.p.menu = 15;
        } else if (this.p.rect[HOLD].contains(x, y)) {
            this.hold = !this.hold;
            if (!this.hold && this.sweepID == -1) {
                sweep(0.0f);
            }
        } else if (this.p.rect[SYNC].contains(x, y)) {
            if (bites.hasTempo()) {
                bites.sync = !bites.sync;
            }
        } else if (this.p.rect[CLEAR].contains(x, y)) {
            remember();
            Arrays.fill(bites.cells, this.page * 16, this.page * 16 + 16, 0);
        } else if (this.p.rect[UNDO].contains(x, y)) {
            undo();
        } else if (this.p.rect[SETTINGS].contains(x, y)) {
            this.p.menu = 13;
        } else {
            return;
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
        int index;
        if (pointer == this.volID) {
            level(x);
            return;
        }
        if (pointer == this.sweepID) {
            float v = (x - this.sweepFrom) / (this.p.rect[WAVE].width() * 0.6f);
            if (!this.swept && Math.abs(v - this.sweep) < 0.02f) {
                return;
            }
            this.swept = true;
            sweep(Math.max(-1.0f, Math.min(1.0f, Math.abs(v) < 0.04f ? 0.0f : v)));
            return;
        }
        if (this.touch == pointer && (cell = this.p.find(40, 16, x, y) - 40) >= 0 && (index = cell + (this.page * 16)) != this.from) {
            if (index / 8 == this.from / 8) {
                Arrays.fill(this.p.song.bites.cells, Math.min(this.from, index), Math.max(this.from, index) + 1, this.paint);
            } else {
                this.p.song.bites.cells[index] = this.paint;
            }
            this.from = index;
            this.p.update();
        }
    }
}
