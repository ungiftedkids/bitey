package hr.sedam.music;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/**
 * Drawing primitives shared by every screen (Panel, DrumPanel, SnackPanel). All sizes are in the
 * panel's own units (960 wide); {@link #cv} is the canvas of the frame being drawn.
 */
abstract class Pen extends View {
    Canvas cv;
    final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    final Path path = new Path();
    final RectF tmp = new RectF();

    Pen(Context context) {
        super(context);
    }

    void fill(int color) {
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(color);
    }

    /** Rounded rectangle. */
    void box(float left, float top, float right, float bottom, float radius, int color) {
        fill(color);
        cv.drawRoundRect(left, top, right, bottom, radius, radius, ink);
    }

    void disk(float x, float y, float radius, int color) {
        fill(color);
        cv.drawCircle(x, y, radius, ink);
    }

    void line(float x0, float y0, float x1, float y1, float width, int color) {
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(width);
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setColor(color);
        cv.drawLine(x0, y0, x1, y1, ink);
    }

    /** Circle arc around (x, y), angles in degrees clockwise from 3 o'clock. */
    void arc(float x, float y, float radius, float start, float sweep, float width, int color) {
        tmp.set(x - radius, y - radius, x + radius, y + radius);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeWidth(width);
        ink.setColor(color);
        cv.drawArc(tmp, start, sweep, false, ink);
    }

    /** Text vertically centred on y; shrinks to fit maxWidth. */
    void type(String s, float x, float y, float size, int color, Typeface face, boolean centred, float maxWidth) {
        fill(color);
        ink.setTypeface(face);
        ink.setTextSize(size);
        ink.setTextAlign(centred ? Paint.Align.CENTER : Paint.Align.LEFT);
        float width = ink.measureText(s);
        if (width > maxWidth) {
            ink.setTextSize((size * maxWidth) / width);
        }
        cv.drawText(s, x, y - ((ink.ascent() + ink.descent()) * 0.5f), ink);
    }

    float measure(String s, float size, Typeface face) {
        ink.setTypeface(face);
        ink.setTextSize(size);
        return ink.measureText(s);
    }

    void text(String s, float x, float y, float size, int color, Typeface face, float maxWidth) {
        type(s, x, y, size, color, face, true, maxWidth);
    }

    void left(String s, float x, float y, float size, int color, Typeface face, float maxWidth) {
        type(s, x, y, size, color, face, false, maxWidth);
    }

    /** Four-pointed sparkle. */
    void star(float x, float y, float r, int color) {
        path.reset();
        float top = y - r;
        path.moveTo(x, top);
        float dx = 0.16f * r;
        float right = x + dx;
        float dy = 0.14f * r;
        float upper = y - dy;
        path.quadTo(right, upper, x + r, y);
        float lower = dy + y;
        path.quadTo(right, lower, x, y + r);
        float leftX = x - dx;
        path.quadTo(leftX, lower, x - r, y);
        path.quadTo(leftX, upper, x, top);
        fill(color);
        cv.drawPath(path, ink);
    }

    int shade(int color, float k) {
        return Color.rgb((int) (Color.red(color) * k), (int) (Color.green(color) * k), (int) (Color.blue(color) * k));
    }

    /**
     * A raised key: shadow, outline, darker side and the face. A pressed key sinks by part of its depth.
     */
    void key(RectF r, int color, boolean pressed, float radius, float depth) {
        float left = r.left;
        float right = r.right;
        float top = r.top;
        float bottom = r.bottom;
        box(left - 1.0f, top + 2.0f, right + 1.0f, bottom + 3.0f, radius + 1.0f, 0x30634455);
        box(left, top, right, bottom, radius, Panel.LINE);
        float faceTop = pressed ? (0.7f * depth) + top : top + 1.6f;
        float innerLeft = left + 1.6f;
        float innerRight = right - 1.6f;
        float innerRadius = radius - 1.0f;
        box(innerLeft, top + 1.6f, innerRight, bottom - 1.6f, innerRadius, shade(color, 0.79f));
        float lift = pressed ? 0.36f : 1.0f;
        box(innerLeft, faceTop, innerRight, bottom - (lift * depth), innerRadius, Panel.WHITE);
        box(left + 2.3f, faceTop + 2.0f, right - 2.3f, bottom - (depth * lift), radius - 2.0f, color);
    }

    /** Panel background with a 1.6 rim. */
    void frame(float left, float top, float right, float bottom, int color) {
        box(left, top, right, bottom, 14.0f, color == Panel.SOCKET ? Panel.RIM : 0xFFA398AD);
        box(left + 1.6f, top + 1.6f, right - 1.6f, bottom - 1.6f, 12.6f, color);
    }

    void check(float x, float y, int color) {
        float midX = x - 1.0f;
        float midY = y + 3.0f;
        line(x - 4.0f, y, midX, midY, 2.4f, color);
        line(midX, midY, x + 5.0f, y - 4.0f, 2.4f, color);
    }
}
