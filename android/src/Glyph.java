package local.jarvis.app;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Line icons drawn on a common 24-unit grid, independent of the device emoji font. */
final class Glyph extends Drawable {
    private final String name;
    private final int size;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    Glyph(String name, int color, int size) {
        this.name = name;
        this.size = size;
        ink.setColor(color);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(1.8f);
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeJoin(Paint.Join.ROUND);
    }

    public int getIntrinsicWidth() { return size; }
    public int getIntrinsicHeight() { return size; }
    public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    public void setAlpha(int value) { ink.setAlpha(value); invalidateSelf(); }
    public void setColorFilter(ColorFilter filter) { ink.setColorFilter(filter); invalidateSelf(); }

    private void stroke(Canvas c, float... xy) {
        path.rewind();
        path.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i + 1]);
        c.drawPath(path, ink);
    }

    public void draw(Canvas c) {
        Rect b = getBounds();
        int save = c.save();
        c.translate(b.left, b.top);
        c.scale(b.width() / 24f, b.height() / 24f);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(1.8f);
        switch (name) {
        case "wave":
            ink.setStrokeWidth(2.3f);
            stroke(c, 2, 10, 2, 14);
            stroke(c, 7, 5, 7, 19);
            stroke(c, 12, 2, 12, 22);
            stroke(c, 17, 7, 17, 17);
            stroke(c, 22, 10, 22, 14);
            break;
        case "mic":
            c.drawRoundRect(9, 2, 15, 15, 3, 3, ink);
            c.drawArc(5, 5, 19, 19, 0, 180, false, ink);
            stroke(c, 12, 19, 12, 22);
            break;
        case "stop":
            ink.setStyle(Paint.Style.FILL);
            c.drawRoundRect(4.5f, 4.5f, 19.5f, 19.5f, 3, 3, ink);
            break;
        case "play":
            c.drawCircle(12, 12, 9.3f, ink);
            ink.setStyle(Paint.Style.FILL_AND_STROKE);
            ink.setStrokeWidth(1.1f);
            stroke(c, 10, 8.5f, 15.5f, 12, 10, 15.5f, 10, 8.5f);
            break;
        case "moon":
            path.rewind();
            path.moveTo(20.8f, 14.3f);
            path.cubicTo(17, 25, 2.4f, 22, 3.1f, 11.7f);
            path.quadTo(3.5f, 5.3f, 10, 3);
            path.cubicTo(6.5f, 10.5f, 13.5f, 17, 20.8f, 14.3f);
            c.drawPath(path, ink);
            break;
        case "home":
            stroke(c, 3, 10, 12, 2.8f, 21, 10, 21, 20, 20, 21, 15, 21, 15, 14, 9, 14,
                9, 21, 4, 21, 3, 20, 3, 10);
            break;
        case "commands":
            c.drawRoundRect(2.5f, 3, 21.5f, 18, 4, 4, ink);
            stroke(c, 7, 18, 7, 22, 12, 18);
            stroke(c, 7, 8.5f, 17, 8.5f);
            stroke(c, 7, 12.5f, 13, 12.5f);
            break;
        case "pc":
            c.drawRoundRect(2, 3.5f, 22, 17, 2.5f, 2.5f, ink);
            stroke(c, 12, 17, 12, 21);
            stroke(c, 8, 21, 16, 21);
            break;
        case "controls":
            for (int i = 0; i < 3; i++) {
                int y = 5 + i * 7, x = i == 1 ? 16 : 8;
                stroke(c, 3, y, x - 2.4f, y);
                c.drawCircle(x, y, 2.4f, ink);
                stroke(c, x + 2.4f, y, 21, y);
            }
            break;
        case "spark":
            path.rewind();
            path.moveTo(10.5f, 3);
            path.quadTo(11.5f, 11.2f, 19, 13);
            path.quadTo(11.5f, 14, 10.5f, 22);
            path.quadTo(9, 14, 2, 13);
            path.quadTo(9, 11.2f, 10.5f, 3);
            c.drawPath(path, ink);
            stroke(c, 19, 2, 19, 7);
            stroke(c, 16.5f, 4.5f, 21.5f, 4.5f);
            break;
        case "clock":
            c.drawCircle(12, 12, 9, ink);
            stroke(c, 12, 7, 12, 12, 15.5f, 14);
            break;
        case "search":
            c.drawCircle(10.5f, 10.5f, 7, ink);
            stroke(c, 15.5f, 15.5f, 21, 21);
            break;
        case "power":
            stroke(c, 12, 2.5f, 12, 11);
            c.drawArc(3.5f, 4.5f, 20.5f, 21.5f, -53, 286, false, ink);
            break;
        case "apps":
            for (int i = 0; i < 4; i++) {
                int x = 3 + i % 2 * 11, y = 3 + i / 2 * 11;
                c.drawRoundRect(x, y, x + 7, y + 7, 1.5f, 1.5f, ink);
            }
            break;
        case "shield":
            stroke(c, 12, 2, 20, 5, 20, 12, 18, 17, 12, 22, 6, 17, 4, 12, 4, 5, 12, 2);
            stroke(c, 8.5f, 11.5f, 11, 14, 15.5f, 9.5f);
            break;
        case "qr":
            for (int i = 0; i < 3; i++) {
                int x = i == 1 ? 15 : 3, y = i == 2 ? 15 : 3;
                c.drawRect(x, y, x + 6, y + 6, ink);
            }
            stroke(c, 15, 15, 18, 15, 18, 18, 21, 18, 21, 21);
            stroke(c, 15, 19, 15, 21);
            break;
        case "refresh":
            c.drawArc(3.5f, 3.5f, 20.5f, 20.5f, -40, 306, false, ink);
            stroke(c, 14, 7, 19, 7, 19, 2);
            break;
        case "right": stroke(c, 9, 6, 15, 12, 9, 18); break;
        case "down": stroke(c, 6, 9, 12, 15, 18, 9); break;
        case "up": stroke(c, 6, 15, 12, 9, 18, 15); break;
        case "plus": stroke(c, 5, 12, 19, 12); stroke(c, 12, 5, 12, 19); break;
        case "close": stroke(c, 6, 6, 18, 18); stroke(c, 6, 18, 18, 6); break;
        case "dot":
            ink.setStyle(Paint.Style.FILL);
            c.drawCircle(12, 12, 7.5f, ink);
            break;
        }
        c.restoreToCount(save);
    }
}
