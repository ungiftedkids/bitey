package hr.sedam.music;

import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import java.io.File;
import java.util.ArrayList;

/**
 * Song screen: the song as a tape of bounced parts (A, B, C…), then the loop now on the steps; Bounce puts the
 * loop on the end of the song, New part empties the steps on Keys, Drums and Bitey (sounds, key and tempo stay),
 * Undo takes back the last of these. Tap a part to play the song from there; drag a part to move it (a yellow
 * line shows where it lands); hold it and let go for its menu: Edit steps (its steps come back onto the screens),
 * Copy (a second one right after it) or Delete (Undo puts it back).
 * Play (top bar) plays the song from the start and rolls on into the loop.
 */
final class SongPanel {
    static final int BOUNCE = 91;
    static final int FRESH = 92;
    static final int BACK = 93;
    static final int LOOP = 97;
    static final int CORAL = 0xFFFF8F86;
    static final int[] COLOR = {Panel.SKY, Panel.PINK, Panel.YELLOW, Panel.MINT, Panel.LILAC, Panel.PEACH};
    /** Longest song in parts (A–Z). */
    static final int PARTS = 26;

    /** One step that Undo can take back. */
    static final class Step {
        static final int BOUNCED = 0;
        static final int CLEARED = 1;
        static final int BROUGHT = 2;
        static final int COPIED = 3;
        static final int DELETED = 4;
        static final int MOVED = 5;
        final int kind;
        final long id;
        final int[] state;
        /** A deleted (or moved) part and where it was, to put it back. */
        Tape.Part part;
        int at;

        Step(int kind, long id, int[] state) {
            this.kind = kind;
            this.id = id;
            this.state = state;
        }
    }

    final Panel p;
    final ArrayList<Step> undo = new ArrayList<>();
    final RectF[] parts = new RectF[PARTS];
    boolean bouncing;
    int holdID = -1;
    int holdPart = -1;
    boolean held;
    /** Where the finger came down, where it is, and whether it is dragging the part (to move it). */
    private float downX;
    private float downY;
    float dragX;
    float dragY;
    boolean dragging;
    /** The part the menu is open for. */
    int chosen = -1;
    final Runnable hold = new Runnable() {
        @Override
        public final void run() {
            // held long enough: the part lifts; let go now and its menu opens, drag it and it moves
            SongPanel.this.held = true;
            SongPanel.this.p.invalidate();
        }
    };

    SongPanel(Panel panel) {
        this.p = panel;
        for (int i = 0; i < PARTS; i++) {
            this.parts[i] = new RectF();
        }
    }

    static String letter(int part) {
        return "" + (char) ('A' + Math.min(part, 25));
    }

    static String time(int frames) {
        int seconds = Math.round(frames / (float) Tape.RATE);
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    static String bars(int ticks) {
        float bars = ticks / 1920.0f;
        String count = bars == Math.round(bars) ? "" + Math.round(bars) : String.format(java.util.Locale.US, "%.1f", bars);
        return count + (bars == 1.0f ? " bar" : " bars");
    }

    void draw(Engine engine) {
        Panel p = this.p;
        Tape tape = p.song.tape;
        int n = Math.min(PARTS, tape.parts.length);
        float W = p.W;

        // the tape
        p.frame(9.0f, 63.0f, W - 9.0f, 222.0f, Panel.SOCKET);
        String info = n == 0 ? "empty" : n + (n == 1 ? " part" : " parts") + "  ·  " + bars(totalTicks(tape)) + "  ·  " + time(tape.length());
        float songW = p.measure("Song", 16.0f, p.heavy);
        p.left("Song", 27.0f, 86.0f, 16.0f, Panel.WHITE, p.heavy, 80.0f);
        p.left("·  " + info, 27.0f + songW + 10.0f, 86.0f, 14.0f, Panel.QUIET, p.bold, W * 0.5f);
        String then = "then your loop  →";
        float thenW = p.measure(then, 13.0f, p.bold);
        p.left(then, W - 27.0f - thenW, 86.0f, 13.0f, Panel.QUIET, p.bold, thenW + 2.0f);

        float top = 102.0f;
        float bottom = 210.0f;
        float ghostW = Math.min(170.0f, (W - 50.0f) * 0.18f);
        float x0 = 22.0f;
        float x1 = W - 22.0f - ghostW - 8.0f;
        float gap = 6.0f;
        boolean showing = engine != null && engine.cueShown == p.song.cue && p.song.run;
        double at = showing ? engine.tapeShown : -1.0;
        if (n == 0) {
            p.text("Make a loop, then Bounce: it lands here.", (x0 + x1) / 2.0f, 144.0f, 16.0f, Panel.QUIET, p.heavy, x1 - x0 - 20.0f);
            p.text("Then New part for the next one, and Bounce again.", (x0 + x1) / 2.0f, 170.0f, 14.0f, 0xFF9F97B0, p.bold, x1 - x0 - 20.0f);
        } else {
            float available = x1 - x0 - gap * (n - 1);
            float least = Math.min(34.0f, available / n);
            float extra = available - least * n;
            float total = Math.max(1, tape.length());
            float x = x0;
            for (int k = 0; k < n; k++) {
                Tape.Part part = tape.parts[k];
                float w = least + extra * part.frames / total;
                RectF r = this.parts[k];
                r.set(x, top, x + w, bottom);
                boolean pressed = this.holdPart == k && this.holdID >= 0;
                int color = COLOR[k % COLOR.length];
                if (pressed && this.held && !this.dragging) {
                    // held: it lifts (yellow edge); let go for its menu, or drag it to move it
                    p.box(r.left - 3.0f, r.top - 3.0f, r.right + 3.0f, r.bottom + 3.0f, 13.0f, Panel.YELLOW);
                }
                p.box(r.left, r.top + (pressed ? 2.0f : 0.0f), r.right, r.bottom, 11.0f, pressed ? p.shade(color, 0.85f) : color);
                p.left(letter(k), r.left + 10.0f, top + 17.0f, 17.0f, Panel.INK, p.heavy, w - 14.0f);
                if (w > 64.0f) {
                    String label = part.bars() + (part.bpm != p.song.bpm ? "  ·  " + part.bpm + " bpm" : "");
                    p.left(label, r.left + 10.0f, top + 38.0f, 12.0f, Panel.INK, p.bold, w - 18.0f);
                }
                wave(part, r.left + 8.0f, r.right - 8.0f, top + 52.0f, bottom - 10.0f);
                if (at >= 0.0 && at >= tape.starts[k] && (at < tape.starts[k + 1] || k == n - 1)) {
                    float f = (float) Math.min(1.0, (at - tape.starts[k]) / Math.max(1, part.frames));
                    float px = r.left + w * f;
                    p.line(px, top - 4.0f, px, bottom + 4.0f, 2.5f, Panel.WHITE);
                    p.disk(px, top - 5.0f, 5.0f, Panel.WHITE);
                }
                x += w + gap;
            }
        }

        // a part being moved: it follows the finger, a yellow line shows where it lands
        if (this.dragging && this.holdPart >= 0 && this.holdPart < n) {
            int to = target(this.dragX);
            float lineX = to >= n ? this.parts[n - 1].right + gap / 2.0f : this.parts[to].left - gap / 2.0f;
            if (to != this.holdPart && to != this.holdPart + 1) {
                p.box(lineX - 3.0f, top - 8.0f, lineX + 3.0f, bottom + 8.0f, 3.0f, Panel.YELLOW);
            }
            RectF r = this.parts[this.holdPart];
            float w = Math.max(90.0f, r.width());
            float lx = Math.max(4.0f, Math.min(W - 4.0f - w, this.dragX - w / 2.0f));
            float ly = top + 34.0f;
            int color = COLOR[this.holdPart % COLOR.length];
            p.box(lx - 3.0f, ly - 3.0f, lx + w + 3.0f, ly + (bottom - top) + 3.0f, 13.0f, Panel.YELLOW);
            p.box(lx, ly, lx + w, ly + (bottom - top), 11.0f, color);
            p.left(letter(this.holdPart), lx + 10.0f, ly + 17.0f, 17.0f, Panel.INK, p.heavy, w - 14.0f);
            p.left("moving", lx + 10.0f, ly + 38.0f, 12.0f, Panel.INK, p.bold, w - 18.0f);
        }

        // the loop now on the steps, after the song
        RectF ghost = p.rect[LOOP];
        ghost.set(W - 22.0f - ghostW, top, W - 22.0f, bottom);
        float loopAt = engine != null && p.song.run && !engine.tapePlaying ? engine.loopShown : -1.0f;
        if (loopAt >= 0.0f) {
            p.box(ghost.left, ghost.top, ghost.right, ghost.bottom, 11.0f, 0xFF3F4F55);
        }
        p.ink.setStyle(Paint.Style.STROKE);
        p.ink.setStrokeWidth(2.2f);
        p.ink.setColor(Panel.MINT);
        p.ink.setPathEffect(new DashPathEffect(new float[]{7.0f, 5.0f}, 0.0f));
        p.cv.drawRoundRect(ghost.left + 1.0f, ghost.top + 1.0f, ghost.right - 1.0f, ghost.bottom - 1.0f, 11.0f, 11.0f, p.ink);
        p.ink.setPathEffect(null);
        p.left("Loop", ghost.left + 12.0f, top + 18.0f, 17.0f, Panel.MINT, p.heavy, ghostW - 20.0f);
        boolean notes = p.song.hasNotes();
        p.left(notes ? "now on the steps" : "no steps yet", ghost.left + 12.0f, top + 41.0f, 12.0f, Panel.QUIET, p.bold, ghostW - 20.0f);
        if (notes) {
            p.left(bars(p.song.total()), ghost.left + 12.0f, top + 60.0f, 12.0f, Panel.QUIET, p.bold, ghostW - 20.0f);
        }
        if (loopAt >= 0.0f) {
            float px = ghost.left + 6.0f + (ghostW - 12.0f) * loopAt;
            p.line(px, top + 72.0f, px, bottom - 8.0f, 2.5f, Panel.MINT);
        }

        // Bounce, New part, Undo
        float y0 = 234.0f;
        float y1 = 362.0f;
        float span = W - 18.0f;
        RectF bounce = p.rect[BOUNCE];
        bounce.set(9.0f, y0, 9.0f + span * 0.40f - 6.0f, y1);
        RectF fresh = p.rect[FRESH];
        fresh.set(bounce.right + 12.0f, y0, 9.0f + span * 0.70f - 6.0f, y1);
        RectF back = p.rect[BACK];
        back.set(fresh.right + 12.0f, y0, W - 9.0f, y1);
        p.key(bounce, this.bouncing ? 0xFFF0B0AA : CORAL, this.bouncing, 14.0f, 6.0f);
        float bx = bounce.centerX();
        String title = this.bouncing ? "Bouncing…" : "Bounce";
        float titleW = p.measure(title, 32.0f, p.heavy);
        if (!this.bouncing) {
            p.disk(bx - titleW / 2.0f - 8.0f, 288.0f, 7.0f, Panel.INK);
        }
        p.text(title, bx + (this.bouncing ? 0.0f : 8.0f), 288.0f, 32.0f, Panel.INK, p.heavy, bounce.width() - 50.0f);
        String sub = notes ? "puts the loop (" + bars(p.song.total()) + ") on the end of the song" : "put some steps in the loop first";
        p.text(sub, bx, 324.0f, 13.0f, Panel.INK, p.bold, bounce.width() - 24.0f);

        p.key(fresh, Panel.FROST, false, 14.0f, 6.0f);
        p.text("New part", fresh.centerX(), 278.0f, 26.0f, Panel.INK, p.heavy, fresh.width() - 24.0f);
        p.text("clears the steps on Keys, Drums, Bitey", fresh.centerX(), 312.0f, 12.0f, Panel.DIM, p.bold, fresh.width() - 22.0f);
        p.text("sounds, key and tempo stay", fresh.centerX(), 331.0f, 12.0f, Panel.DIM, p.bold, fresh.width() - 22.0f);

        String what = undoText();
        p.key(back, what == null ? Panel.FOG : 0xFFE9DFD2, false, 14.0f, 6.0f);
        p.text("Undo", back.centerX(), 284.0f, 26.0f, what == null ? 0xFFA79BAE : Panel.INK, p.heavy, back.width() - 24.0f);
        p.text(what == null ? "nothing to take back" : what, back.centerX(), 320.0f, 12.0f, Panel.DIM, p.bold, back.width() - 22.0f);

        p.left("Tap a part: play from there   ·   Drag a part: move it   ·   Hold a part: edit, copy, delete   ·   Tap Loop: just the loop", 16.0f, 388.0f, 13.0f, Panel.FOG, p.bold, W - 32.0f);
        p.left("In the background: tails ring over into the next part  ·  the song stays on the phone  ·  the arrow saves the whole song", 16.0f, 412.0f, 12.0f, 0xFF9F97B0, p.bold, W - 32.0f);
    }

    /** The part's waveform in the box: loudest level per column, dark on its colour. */
    void wave(Tape.Part part, float left, float right, float top, float bottom) {
        float mid = (top + bottom) / 2.0f;
        float half = (bottom - top) / 2.0f;
        int columns = Math.max(2, (int) ((right - left) / 4.0f));
        float colW = (right - left) / columns;
        for (int c = 0; c < columns; c++) {
            int a = c * Tape.PEAKS / columns;
            int b = Math.max(a + 1, (c + 1) * Tape.PEAKS / columns);
            float peak = 0.0f;
            for (int k = a; k < b && k < Tape.PEAKS; k++) {
                peak = Math.max(peak, part.peaks[k]);
            }
            float h = Math.max(1.0f, peak * half);
            float x = left + c * colW;
            this.p.box(x + 0.5f, mid - h, x + Math.max(1.5f, colW - 1.5f), mid + h, 1.0f, 0x99423649);
        }
    }

    static int totalTicks(Tape tape) {
        int ticks = 0;
        for (Tape.Part part : tape.parts) {
            ticks += part.ticks;
        }
        return ticks;
    }

    /** What Undo takes back now, or null. */
    String undoText() {
        Tape tape = this.p.song.tape;
        if (!this.undo.isEmpty()) {
            Step step = this.undo.get(this.undo.size() - 1);
            if (step.kind == Step.BOUNCED || step.kind == Step.COPIED) {
                for (int k = 0; k < tape.parts.length; k++) {
                    if (tape.parts[k].id == step.id) {
                        return "takes part " + letter(k) + " off the song";
                    }
                }
            } else if (step.kind == Step.DELETED) {
                return "puts part " + letter(step.at) + " back";
            } else if (step.kind == Step.MOVED) {
                return "puts the moved part back in its place";
            } else {
                return step.kind == Step.CLEARED ? "brings the cleared steps back" : "puts your steps back";
            }
        }
        return null;
    }

    void tap(int pointer, float x, float y) {
        Panel p = this.p;
        if (p.rect[BOUNCE].contains(x, y)) {
            bounce();
            return;
        }
        if (p.rect[FRESH].contains(x, y)) {
            fresh();
            return;
        }
        if (p.rect[BACK].contains(x, y)) {
            back();
            return;
        }
        if (p.rect[LOOP].contains(x, y)) {
            p.play(-1);
            return;
        }
        int n = Math.min(PARTS, p.song.tape.parts.length);
        for (int k = 0; k < n; k++) {
            if (this.parts[k].contains(x, y) && this.holdID < 0) {
                this.holdID = pointer;
                this.holdPart = k;
                this.held = false;
                this.dragging = false;
                this.downX = x;
                this.downY = y;
                this.dragX = x;
                this.dragY = y;
                p.postDelayed(this.hold, 450L);
                p.invalidate();
                return;
            }
        }
    }

    /** The finger on a part moved: past a few pixels it drags the part (to move it). */
    void move(int pointer, float x, float y) {
        if (pointer != this.holdID) {
            return;
        }
        this.dragX = x;
        this.dragY = y;
        if (!this.dragging && Math.hypot(x - this.downX, y - this.downY) > 14.0) {
            this.dragging = true;
            this.p.removeCallbacks(this.hold);
        }
        if (this.dragging) {
            this.p.invalidate();
        }
    }

    /** Where a part dropped at {@code x} lands: before part k (k = n: at the end). */
    int target(float x) {
        int n = Math.min(PARTS, this.p.song.tape.parts.length);
        for (int k = 0; k < n; k++) {
            if (x < this.parts[k].centerX()) {
                return k;
            }
        }
        return n;
    }

    /** A finger lifted: a short tap plays the song from that part; held, its menu opens; dragged, it moves. */
    void lift(int pointer) {
        if (pointer != this.holdID) {
            return;
        }
        this.p.removeCallbacks(this.hold);
        int part = this.holdPart;
        boolean wasHeld = this.held;
        boolean wasDragging = this.dragging;
        float x = this.dragX;
        this.holdID = -1;
        this.holdPart = -1;
        this.held = false;
        this.dragging = false;
        int n = this.p.song.tape.parts.length;
        if (part >= 0 && part < n) {
            if (wasDragging) {
                moveTo(part, target(x));
            } else if (wasHeld) {
                this.chosen = part;
                this.p.menu = 14;
            } else {
                this.p.play(part);
            }
        }
        this.p.invalidate();
    }

    void cancel() {
        this.p.removeCallbacks(this.hold);
        this.holdID = -1;
        this.holdPart = -1;
        this.held = false;
        this.dragging = false;
    }

    /** Moves part {@code from} to land before part {@code to} (n = the end); Undo puts it back. */
    void moveTo(int from, int to) {
        Music song = this.p.song;
        if (to == from || to == from + 1) {
            return;
        }
        Tape.Part part = song.tape.parts[from];
        int place = to > from ? to - 1 : to;
        Step step = new Step(Step.MOVED, part.id, null);
        step.part = part;
        step.at = from;
        this.undo.add(step);
        song.tape = song.tape.without(part.id).insert(place, part);
        keep();
        this.p.update();
        this.p.app.toast("Part " + letter(from) + " moved: it is " + letter(place) + " now.");
    }

    /** Bounces the loop on the worker, then puts it on the end of the song. */
    void bounce() {
        Panel p = this.p;
        Main app = p.app;
        Music song = p.song;
        if (this.bouncing) {
            return;
        }
        if (!app.files.ready || app.files.busy >= 0) {
            app.toast("Wait until the sound is ready.");
            return;
        }
        if (!song.hasNotes()) {
            app.toast("The loop is empty: put some steps in first.");
            return;
        }
        if ((Ivory.wantsIvory(song.patch) && Ivory.notes == null) || (Ivory.wantsTines(song.patch) && Ivory.tines == null)) {
            app.toast("The piano is loading. Try again in a moment.");
            return;
        }
        if (song.tape.parts.length >= PARTS || song.tape.length() + song.frames(Tape.RATE) > Tape.MAX) {
            app.toast("The song is full (" + (song.tape.parts.length >= PARTS ? PARTS + " parts" : "5 minutes") + ").");
            return;
        }
        final Music copy = new Music(song);
        if (copy.beat.samples[0] == null && app.files.current != null) {
            copy.beat.samples = app.files.current.clone();
        }
        if (copy.bites.sample == null) {
            copy.bites.sample = app.files.bite;
        }
        final long id = System.currentTimeMillis();
        final File dir = Tape.folder(app.getFilesDir());
        this.bouncing = true;
        p.invalidate();
        SampleFiles.worker.execute(new Runnable() {
            @Override
            public final void run() {
                Tape.Part made = null;
                try {
                    made = Tape.bounce(copy, id);
                    Tape.store(dir, made);
                } catch (Exception e) {
                    made = null;
                }
                final Tape.Part part = made;
                SongPanel.this.p.app.runOnUiThread(new Runnable() {
                    @Override
                    public final void run() {
                        SongPanel.this.bounced(part);
                    }
                });
            }
        });
    }

    void bounced(Tape.Part part) {
        this.bouncing = false;
        if (this.p.app.isDestroyed()) {
            return;
        }
        if (part == null) {
            this.p.app.toast("The bounce did not work.");
            this.p.invalidate();
            return;
        }
        Music song = this.p.song;
        song.tape = song.tape.add(part);
        this.undo.add(new Step(Step.BOUNCED, part.id, null));
        keep();
        this.p.update();
        this.p.app.toast("Part " + letter(song.tape.parts.length - 1) + " on the song: " + part.bars() + ".");
    }

    /** New part: empty steps everywhere; sounds, chords A–D, key, tempo and pages stay. */
    void fresh() {
        Music song = this.p.song;
        this.undo.add(new Step(Step.CLEARED, 0L, song.save()));
        song.clearSteps();
        this.p.update();
        this.p.save();
        this.p.app.toast("Fresh steps for the next part.");
    }

    /** The menu of a part held down. */
    void menu(float x, float top, float width) {
        Panel p = this.p;
        p.options(new String[]{"Edit steps", "Copy", "Delete"}, -1, 100, 3, top, 58.0f);
        p.left("Edit brings its steps back to change them, then Bounce it again.", x, top + 92.0f, 15.0f, Panel.DIM, p.bold, width - 48.0f);
        p.left("Copy puts a second one right after it. Undo takes any of these back.", x, top + 118.0f, 15.0f, Panel.DIM, p.bold, width - 48.0f);
    }

    void choose(int option) {
        this.p.close();
        if (option == 0) {
            bringBack();
        } else if (option == 1) {
            copy();
        } else if (option == 2) {
            delete();
        }
        this.p.invalidate();
    }

    /** A second copy of the chosen part right after it (a new file, the same sound). */
    void copy() {
        Music song = this.p.song;
        int k = this.chosen;
        if (k < 0 || k >= song.tape.parts.length) {
            return;
        }
        Tape.Part part = song.tape.parts[k];
        if (song.tape.parts.length >= PARTS || song.tape.length() + part.frames > Tape.MAX) {
            this.p.app.toast("The song is full (" + (song.tape.parts.length >= PARTS ? PARTS + " parts" : "5 minutes") + ").");
            return;
        }
        long id = Math.max(System.currentTimeMillis(), newest(song.tape) + 1);
        Tape.Part twin = new Tape.Part(part.pcm, part.frames, part.ticks, part.bpm, part.state, id);
        song.tape = song.tape.insert(k + 1, twin);
        this.undo.add(new Step(Step.COPIED, id, null));
        store(twin);
        keep();
        this.p.update();
        this.p.app.toast("Part " + letter(k) + " copied: the copy is " + letter(k + 1) + ".");
    }

    /** Takes the chosen part off the song (Undo puts it back). */
    void delete() {
        Music song = this.p.song;
        int k = this.chosen;
        if (k < 0 || k >= song.tape.parts.length) {
            return;
        }
        Tape.Part part = song.tape.parts[k];
        Step step = new Step(Step.DELETED, part.id, null);
        step.part = part;
        step.at = k;
        this.undo.add(step);
        song.tape = song.tape.without(part.id);
        keep();
        this.p.update();
        this.p.app.toast("Part " + letter(k) + " taken off the song. Undo puts it back.");
    }

    private static long newest(Tape tape) {
        long id = 0L;
        for (Tape.Part part : tape.parts) {
            id = Math.max(id, part.id);
        }
        return id;
    }

    /** Writes a part's file on the worker (a copy, or a deleted part put back). */
    void store(final Tape.Part part) {
        final File dir = Tape.folder(this.p.app.getFilesDir());
        SampleFiles.worker.execute(new Runnable() {
            @Override
            public final void run() {
                try {
                    Tape.store(dir, part);
                } catch (Exception e) {
                    // kept in memory; it is written again with the next change
                }
            }
        });
    }

    /** Edit steps: the chosen part's steps, chords and sound come back onto the screens (Undo puts yours back). */
    void bringBack() {
        int k = this.chosen;
        Music song = this.p.song;
        if (k < 0 || k >= song.tape.parts.length) {
            return;
        }
        this.undo.add(new Step(Step.BROUGHT, 0L, song.save()));
        song.take(Music.from(song.tape.parts[k].state));
        this.p.rebuild();
        this.p.update();
        this.p.save();
        this.p.app.toast("The steps of part " + letter(k) + " are back on the screens.");
    }

    void back() {
        Music song = this.p.song;
        String message = null;
        if (!this.undo.isEmpty()) {
            Step step = this.undo.remove(this.undo.size() - 1);
            if (step.kind == Step.BOUNCED || step.kind == Step.COPIED) {
                song.tape = song.tape.without(step.id);
                keep();
                message = "Part taken off the song.";
            } else if (step.kind == Step.DELETED) {
                song.tape = song.tape.insert(step.at, step.part);
                store(step.part);
                keep();
                message = "Part " + letter(step.at) + " is back.";
            } else if (step.kind == Step.MOVED) {
                song.tape = song.tape.without(step.id).insert(step.at, step.part);
                keep();
                message = "Part " + letter(step.at) + " is back in its place.";
            } else if (step.kind == Step.CLEARED) {
                song.stepsFrom(Music.from(step.state));
                message = "The steps are back.";
            } else {
                song.take(Music.from(step.state));
                this.p.rebuild();
                message = "Your steps are back.";
            }
        } else {
            // nothing done since the app started: Undo never deletes a part on its own (hold it: Delete)
            if (!song.tape.isEmpty()) {
                this.p.app.toast("Nothing to take back. To delete a part, hold it.");
            }
            return;
        }
        this.p.update();
        this.p.save();
        this.p.app.toast(message);
    }

    /** Saves the order of the parts on the phone (and drops the files of parts taken off). */
    void keep() {
        final Tape tape = this.p.song.tape;
        final File dir = Tape.folder(this.p.app.getFilesDir());
        SampleFiles.worker.execute(new Runnable() {
            @Override
            public final void run() {
                try {
                    Tape.order(dir, tape);
                } catch (Exception e) {
                    // the song in memory is still right; the next change writes the order again
                }
            }
        });
    }

    /** How to use the Song screen (the help dialog on this screen). */
    void help(float x, float top, float width) {
        Panel p = this.p;
        String[] help = {"Song", "Make a loop on Keys, Drums and Bitey. Bounce puts it on the end of the song,", "chords, drums and bites together. Tap Bounce again to play it twice.",
                "Next part", "New part empties the steps; sounds, key and tempo stay. Make the next loop", "and Bounce it: it joins the song, the tails ringing over the seam.",
                "Listening", "Play plays the song from the start and rolls on into your loop. Tap a part", "to start there; drag a part to move it; hold one and let go to edit, copy or delete it."};
        int extra = 0;
        for (int row = 0; row < help.length; row++) {
            boolean heading = row % 3 == 0;
            if (heading && row > 0) {
                extra += 11;
            }
            p.left(help[row], x, extra + 11.0f + top + (row * 25), heading ? 18.0f : 16.0f, heading ? 0xFFA24166 : Panel.INK, heading ? p.heavy : p.medium, width - 48.0f);
        }
    }
}
