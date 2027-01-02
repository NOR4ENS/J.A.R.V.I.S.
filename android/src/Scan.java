package local.jarvis.app;
import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ImageFormat;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.Camera;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** QR reads only from the camera preview. Nothing is saved or uploaded. */
@SuppressWarnings("deprecation")
public final class Scan extends Activity implements SurfaceHolder.Callback, Camera.PreviewCallback {
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy = new AtomicBoolean();
    private SurfaceView view;
    private Guide guide;
    private TextView hint;
    private static final String INSTRUCTION =
        "В Jarvis PC нажмите «Показать QR-код» и поместите код в рамку.";
    private volatile Camera camera;
    private boolean ready, resumed, finished;
    private int w, h;
    private long next;

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** The guide is visual only. Decode the entire camera frame, including the shaded margins. */
    private final class Guide extends View {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shade = new Path(), corner = new Path();
        private final RectF target = new RectF();

        Guide() {
            super(Scan.this);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            float x = width / 2f, y = height / 2f;
            float radius = Math.min(dp(144), .41f * Math.min(width, height));
            float arc = Math.min(dp(16), radius / 4f), length = arc * 2;
            target.set(x - radius, y - radius, x + radius, y + radius);
            shade.reset();
            shade.setFillType(Path.FillType.EVEN_ODD);
            shade.addRect(0, 0, width, height, Path.Direction.CW);
            shade.addRoundRect(target, arc, arc, Path.Direction.CW);
            float left = target.left, top = target.top;
            corner.reset();
            corner.moveTo(left, top + length);
            corner.arcTo(left, top, left + 2 * arc, top + 2 * arc, 180, 90, false);
            corner.lineTo(left + length, top);
        }

        @Override protected void onDraw(Canvas canvas) {
            ink.setStyle(Paint.Style.FILL);
            ink.setColor(Main.BG);
            ink.setAlpha(150);
            canvas.drawPath(shade, ink);
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeCap(Paint.Cap.ROUND);
            ink.setColor(Main.MINT);
            ink.setAlpha(115);
            ink.setStrokeWidth(dp(1));
            float arc = Math.min(dp(16), target.width() / 8);
            canvas.drawRoundRect(target, arc, arc, ink);
            ink.setAlpha(255);
            ink.setStrokeWidth(dp(3));
            canvas.save();
            for (int i = 0; i < 4; i++) {
                canvas.drawPath(corner, ink);
                canvas.rotate(90, target.centerX(), target.centerY());
            }
            canvas.restore();
        }
    }

    public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setStatusBarColor(Main.BG);
        getWindow().setNavigationBarColor(Main.BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(Main.BG);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        TextView title = new TextView(this);
        title.setText("Подключение к ПК");
        title.setTextSize(22);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setTextColor(Main.INK);
        title.setGravity(Gravity.CENTER);
        title.setPadding(dp(16), dp(18), dp(16), dp(6));
        root.addView(title, -1, -2);
        hint = new TextView(this);
        hint.setTextColor(Main.SUB);
        hint.setTextSize(15);
        hint.setGravity(Gravity.CENTER);
        hint.setLineSpacing(dp(2), 1);
        hint.setPadding(dp(22), 0, dp(22), dp(16));
        hint.setText(INSTRUCTION);
        hint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(hint, -1, -2);
        FrameLayout frame = new FrameLayout(this);
        root.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));
        view = new SurfaceView(this);
        frame.addView(view, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        guide = new Guide();
        guide.setVisibility(View.INVISIBLE);
        frame.addView(guide, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        frame.addOnLayoutChangeListener((v, left, top, right, bottom, oldL, oldT, oldR, oldB) -> {
            if (camera != null && (right - left != oldR - oldL || bottom - top != oldB - oldT))
                fitPreview();
        });
        Button back = new Button(this);
        back.setText("Отмена");
        back.setAllCaps(false);
        back.setTextColor(Main.MINT);
        back.setTextSize(16);
        back.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        back.setStateListAnimator(null);
        back.setMinHeight(dp(52));
        back.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(Main.PANEL);
        fill.setCornerRadius(dp(16));
        back.setBackground(new RippleDrawable(
            ColorStateList.valueOf((Main.MINT & 0x00ffffff) | 0x33000000), fill, null));
        back.setOnClickListener(v -> {
            finished = true;
            finish();
        });
        LinearLayout.LayoutParams cancel = new LinearLayout.LayoutParams(-1, -2);
        cancel.setMargins(dp(20), dp(16), dp(20), dp(16));
        root.addView(back, cancel);
        setContentView(root);
        view.getHolder().addCallback(this);
    }

    // Keep the guide inside the actual preview when insets or the hint change the available space.
    private void fitPreview() {
        View frame = (View) view.getParent();
        if (frame.getWidth() == 0 || frame.getHeight() == 0 || h == 0 || w == 0)
            return;
        float scale = Math.min(frame.getWidth() / (float) h, frame.getHeight() / (float) w);
        int width = Math.round(h * scale), height = Math.round(w * scale);
        view.setLayoutParams(new FrameLayout.LayoutParams(width, height, Gravity.CENTER));
        guide.setLayoutParams(new FrameLayout.LayoutParams(width, height, Gravity.CENTER));
    }

    public void onResume() {
        super.onResume();
        resumed = true;
        start();
    }

    public void onPause() {
        resumed = false;
        release();
        super.onPause();
    }

    public void onDestroy() {
        reader.shutdownNow();
        super.onDestroy();
    }

    public void surfaceCreated(SurfaceHolder h) {
        ready = true;
        start();
    }

    public void surfaceChanged(SurfaceHolder holder, int fmt, int width, int height) {}
    public void surfaceDestroyed(SurfaceHolder h) {
        ready = false;
        release();
    }

    void release() {
        Camera c = camera;
        camera = null;
        guide.setVisibility(View.INVISIBLE);
        if (c != null) {
            try {
                c.setPreviewCallback(null);
                c.stopPreview();
            } catch (RuntimeException ignored) {
            }
            c.release();
        }
    }

    void start() {
        if (!ready || !resumed || camera != null || finished)
            return;
        try {
            Camera.CameraInfo info = new Camera.CameraInfo();
            int id = 0;
            for (; id < Camera.getNumberOfCameras(); id++) {
                Camera.getCameraInfo(id, info);
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK)
                    break;
            }
            Camera c = Camera.open(id);
            camera = c;
            Camera.Parameters p = c.getParameters();
            Camera.Size size = p.getPreviewSize();
            for (Camera.Size option : p.getSupportedPreviewSizes())
                if (Math.abs(option.width - 1280) < Math.abs(size.width - 1280))
                    size = option;
            p.setPreviewSize(size.width, size.height);
            p.setPreviewFormat(ImageFormat.NV21);
            if (p.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            c.setParameters(p);
            w = size.width;
            h = size.height;
            c.setDisplayOrientation(info.orientation);
            fitPreview();
            c.setPreviewDisplay(view.getHolder());
            c.setPreviewCallback(this);
            c.startPreview();
            hint.setTextColor(Main.SUB);
            hint.setText(INSTRUCTION);
            guide.setVisibility(View.VISIBLE);
        } catch (Exception e) {
            release();
            hint.setTextColor(Main.ERROR);
            hint.setText(
                "Камера недоступна. Закройте другие приложения с камерой или введите ключ вручную.");
        }
    }

    public void onPreviewFrame(byte[] data, Camera c) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (c != camera || data == null || data.length < w * h || now < next || finished
            || !busy.compareAndSet(false, true))
            return;
        next = now + 220;
        final int width = w, height = h;
        final byte[] pixels = java.util.Arrays.copyOf(data, w * h);
        reader.execute(() -> {
            try {
                PlanarYUVLuminanceSource src =
                    new PlanarYUVLuminanceSource(pixels, width, height, 0, 0, width, height, false);
                String code =
                    new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(src))).getText();
                try {
                    Link.pair(code);
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        if (camera == c && !finished && hint.getCurrentTextColor() != Main.ERROR) {
                            hint.setTextColor(Main.ERROR);
                            hint.setText("Этот код не подходит. Покажите QR-код из Jarvis PC.");
                        }
                    });
                    return;
                }
                runOnUiThread(() -> {
                    if (camera == c && !finished) {
                        finished = true;
                        setResult(RESULT_OK, new Intent().putExtra("pair", code));
                        finish();
                    }
                });
            } catch (ReaderException ignored) {
            } finally {
                busy.set(false);
            }
        });
    }
}
