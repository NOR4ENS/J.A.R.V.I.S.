package local.jarvis.app;
import android.app.Activity;
import android.content.Intent;
import android.graphics.ImageFormat;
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
    private TextView hint;
    private volatile Camera camera;
    private boolean ready, resumed, finished;
    private int w, h;
    private long next;
    public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(0xff08111b);
        hint = new TextView(this);
        hint.setTextColor(0xffeef7ff);
        hint.setTextSize(17);
        hint.setPadding(32, 48, 32, 28);
        hint.setText("В Jarvis PC нажмите «Показать QR-код». Наведите камеру на весь квадрат.");
        root.addView(hint, -1, -2);
        FrameLayout frame = new FrameLayout(this);
        root.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));
        view = new SurfaceView(this);
        frame.addView(view, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        Button back = new Button(this);
        back.setText("Отмена");
        back.setOnClickListener(v -> finish());
        root.addView(back, -1, -2);
        setContentView(root);
        view.getHolder().addCallback(this);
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
            View frame = (View) view.getParent();
            int tw = frame.getWidth(), th = frame.getHeight();
            if (tw > 0 && th > 0) {
                float scale = Math.min(tw / (float) h, th / (float) w);
                view.setLayoutParams(
                    new FrameLayout.LayoutParams((int) (h * scale), (int) (w * scale), Gravity.CENTER));
            }
            c.setPreviewDisplay(view.getHolder());
            c.setPreviewCallback(this);
            c.startPreview();
        } catch (Exception e) {
            release();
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
                    runOnUiThread(() -> hint.setText("Нужен QR-код из Jarvis PC."));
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
