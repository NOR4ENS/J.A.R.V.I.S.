package local.jarvis.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.os.SystemClock;

/** Voice level display. The service exposes only a single current level, never samples. */
final class Pulse extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] bars = {5, 13, 24, 15, 34, 19, 26, 13, 5};
    private final float[] levels = new float[bars.length];
    private final Shader halo = new RadialGradient(0, 0, 159,
        new int[]{0x1641fce1, 0x0f26b4dd, 0x1a28cfcf, 0x0025c1cb},
        new float[]{0, .46f, .61f, 1}, Shader.TileMode.CLAMP);
    private final Shader core = new RadialGradient(0, -22, 106,
        new int[]{0xff103642, 0xff0a202e, 0xff0d3940},
        new float[]{0, .74f, 1}, Shader.TileMode.CLAMP);
    private final Shader light = new SweepGradient(0, 0,
        new int[]{0xffb1ffed, 0xff229fbb, 0xff486ee4, 0xff56ddff, 0xff61f9d6, 0xffb1ffed}, null);
    private final Shader waveform = new LinearGradient(-48, 0, 48, 0,
        new int[]{0xff50b4ff, 0xff81fcff, 0xffa7ffe9, 0xff46e3c9}, null, Shader.TileMode.CLAMP);

    Pulse(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private void ring(Canvas canvas, float radius, float width, int color) {
        paint.setStrokeWidth(width);
        paint.setColor(color);
        canvas.drawCircle(0, 0, radius, paint);
    }

    private void arc(Canvas canvas, float r, float start, float sweep, float width) {
        paint.setStrokeWidth(width);
        canvas.drawArc(-r, -r, r, r, start, sweep, false, paint);
    }

    protected void onDraw(Canvas c) {
        boolean live = Ear.running;
        boolean motion = live && ValueAnimator.areAnimatorsEnabled() && isShown()
            && getWindowVisibility() == VISIBLE;
        float time = motion ? (SystemClock.uptimeMillis() % 36000) / 1000f : 0;
        float volume = motion ? Ear.level : 0;
        float scale = Math.min(getWidth() / 306f, getHeight() / 266f);
        if (scale <= 0) return;
        int save = c.save();
        c.translate(getWidth() / 2f, getHeight() / 2f);
        c.scale(scale, scale);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(halo);
        paint.setAlpha(live ? 255 : 212);
        c.drawCircle(0, 0, 159, paint);
        paint.setAlpha(255);
        paint.setShader(core);
        c.drawCircle(0, 0, 81, paint);
        paint.setShader(null);

        // The two side traces recede into the edges rather than clipping a circle on narrow phones.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        float edge = getWidth() / (2 * scale);
        for (int n = 0; n < 21; n++) {
            float x = 123 + 4 * n;
            if (x >= edge) break;
            float fade = Math.max(0, 1 - (x - 123) / (edge - 122));
            float half = .55f + fade * (1.5f + 6 * (1 + (float)Math.sin(n * .69 + time * 3)))
                * (.3f + .55f * (float)Math.abs(Math.cos(n * 1.9)) + volume);
            paint.setColor(0xff60c7db);
            paint.setAlpha((int)(145 * fade));
            paint.setStrokeWidth(1.3f);
            c.drawLine(x, -half, x, half, paint);
            c.drawLine(-x, -half, -x, half, paint);
        }
        ring(c, 116, .65f, 0x4639899d);
        ring(c, 99, .8f, 0x6051a9bd);
        ring(c, 86, .6f, 0x805aace3);
        ring(c, 76, .7f, 0x443ececf);

        c.save();
        c.rotate(-time * 10);
        for (int i = 0; i < 120; i++) {
            boolean major = i % 10 == 0;
            paint.setColor(major ? 0xff77dbc7 : i % 2 == 0 ? 0x9c449db5 : 0x69327c98);
            paint.setStrokeWidth(major ? 1.7f : 1.1f);
            c.drawLine(0, -110, 0, major ? -103 : -107, paint);
            c.rotate(3);
        }
        c.restore();
        c.save();
        c.rotate(time * 20);
        paint.setShader(light);
        paint.setAlpha(85);
        arc(c, 93, 0, 360, 5);
        paint.setAlpha(live ? 255 : 196);
        for (int i = 0; i < 3; i++) {
            arc(c, 93, 10 + i * 120, 80, 3.6f);
            arc(c, 93, 97 + i * 120, 16, 3.6f);
            arc(c, 93, 120 + i * 120, 1, 3.6f);
        }
        paint.setAlpha(165);
        arc(c, 116, -83, 43, 1.7f);
        arc(c, 116, 97, 43, 1.7f);
        paint.setShader(null);
        for (int i = 0; i < 4; i++) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(i % 2 == 0 ? 0xff7efce1 : 0xff70caff);
            c.drawCircle(0, -116, 2.5f, paint);
            c.rotate(90);
        }
        c.restore();
        paint.setStyle(Paint.Style.STROKE);
        paint.setShader(light);
        paint.setAlpha(live ? 215 : 130);
        paint.setStrokeWidth(1.5f);
        c.drawCircle(0, 0, 81, paint);

        paint.setShader(waveform);
        for (int j = 0; j < bars.length; j++) {
            float x = (j - 4) * 11;
            float input = volume * (10 + 18 * (float)Math.abs(Math.sin(time * 8 + j * 1.6)));
            levels[j] = motion ? levels[j] * .65f + input * .35f : 0;
            float y = Math.min(49, levels[j] + bars[j] *
                (motion ? .86f + .16f * (float)Math.sin(time * 3.5 + j * 1.3) : 1));
            paint.setStrokeWidth(13);
            paint.setAlpha(17);
            c.drawLine(x, -y, x, y, paint);
            paint.setStrokeWidth(5.7f);
            paint.setAlpha(255);
            c.drawLine(x, -y, x, y, paint);
        }
        paint.setShader(null);
        c.restoreToCount(save);
        if (motion) postInvalidateDelayed(48);
    }
}
