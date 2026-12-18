package com.minerphone.original;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Vibrator;
import android.util.Log;
import android.util.Size;
import android.view.Surface;
import android.view.TextureView;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.common.GlobalHistogramBinarizer;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * QR scanner adapted from the Phonero scanner: Camera2 preview plus ZXing
 * decoding of the luma plane. On a successful read it returns the decoded
 * text to MainActivity and closes. Camera access is requested by the
 * caller before this activity is launched.
 *
 * Decoding tries a few image variants (rotation / inversion / second
 * binarizer) because camera frames arrive in sensor orientation, which is
 * typically rotated with respect to how the user holds the tablet.
 */
public class QrScanActivity extends Activity
        implements TextureView.SurfaceTextureListener, ImageReader.OnImageAvailableListener {

    public static final String EXTRA_TEXT = "qr_text";
    public static final String PREFS_NAME = "minerphone_qr_config";
    public static final String KEY_WALLET_QR_RAW = "wallet_qr_raw";
    private static final String TAG = "MinerPhoneQr";

    private TextureView preview;
    private TextView hint;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader reader;
    private HandlerThread thread;
    private Handler bg;
    private int imgW = 1280;
    private int imgH = 720;
    private String chosenId;
    private boolean done;
    private long frames;
    private String lastError = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout root = new FrameLayout(this);
        preview = new TextureView(this);
        preview.setSurfaceTextureListener(this);
        root.addView(preview, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        hint = new TextView(this);
        hint.setText("Point at a Bitcoin wallet QR code");
        hint.setTextColor(0xFFFFFFFF);
        hint.setBackgroundColor(0xB3000000);
        hint.setTextSize(17);
        hint.setPadding(36, 24, 36, 24);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hp.gravity = android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL;
        hp.bottomMargin = 48;
        root.addView(hint, hp);
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        thread = new HandlerThread("minerphone-qr");
        thread.start();
        bg = new Handler(thread.getLooper());
        if (preview.isAvailable()) {
            openCamera();
        }
    }

    @Override
    protected void onPause() {
        closeCamera();
        if (thread != null) {
            thread.quitSafely();
            thread = null;
        }
        super.onPause();
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
        openCamera();
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
        closeCamera();
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture surface) {
    }

    private void openCamera() {
        if (camera != null || bg == null) {
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "camera permission not granted");
            finish();
            return;
        }
        try {
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            String chosen = null;
            for (String id : cm.getCameraIdList()) {
                Log.d(TAG, "camera " + id + " facing="
                        + cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING));
                Integer facing = cm.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    chosen = id;
                    break;
                }
                if (chosen == null) {
                    chosen = id;
                }
            }
            if (chosen == null) {
                Log.e(TAG, "no camera found");
                finish();
                return;
            }
            StreamConfigurationMap map = cm.getCameraCharacteristics(chosen)
                    .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map != null) {
                Size best = null;
                for (Size s : map.getOutputSizes(ImageFormat.YUV_420_888)) {
                    if (s.getWidth() <= 1280 && s.getHeight() <= 960
                            && (best == null || s.getWidth() * s.getHeight()
                            > best.getWidth() * best.getHeight())) {
                        best = s;
                    }
                }
                if (best != null) {
                    imgW = best.getWidth();
                    imgH = best.getHeight();
                }
            }
            chosenId = chosen;
            Log.d(TAG, "opening camera " + chosen + " frames " + imgW + "x" + imgH);
            reader = ImageReader.newInstance(imgW, imgH, ImageFormat.YUV_420_888, 3);
            reader.setOnImageAvailableListener(this, bg);
            preview.getSurfaceTexture().setDefaultBufferSize(imgW, imgH);
            cm.openCamera(chosen, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice device) {
                    camera = device;
                    Log.d(TAG, "camera opened");
                    startPreview();
                }

                @Override
                public void onDisconnected(CameraDevice device) {
                    device.close();
                    camera = null;
                }

                @Override
                public void onError(CameraDevice device, int error) {
                    Log.e(TAG, "camera error " + error);
                    device.close();
                    camera = null;
                    finish();
                }
            }, bg);
        } catch (Exception e) {
            Log.e(TAG, "openCamera failed", e);
            finish();
        }
    }

    private void startPreview() {
        try {
            Surface previewSurface = new Surface(preview.getSurfaceTexture());
            List<Surface> targets = new ArrayList<>();
            targets.add(previewSurface);
            targets.add(reader.getSurface());
            camera.createCaptureSession(targets, new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession s) {
                    session = s;
                    try {
                        CaptureRequest.Builder b = camera.createCaptureRequest(
                                CameraDevice.TEMPLATE_PREVIEW);
                        b.addTarget(previewSurface);
                        b.addTarget(reader.getSurface());
                        applyScanSettings(b);
                        s.setRepeatingRequest(b.build(), null, bg);
                        Log.d(TAG, "preview session running");
                    } catch (Exception e) {
                        Log.e(TAG, "setRepeatingRequest failed", e);
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession s) {
                    Log.e(TAG, "session configured failed");
                    finish();
                }
            }, bg);
        } catch (Exception e) {
            Log.e(TAG, "createCaptureSession failed", e);
        }
    }

    @Override
    public void onImageAvailable(ImageReader r) {
        Image image = r.acquireLatestImage();
        if (image == null) {
            return;
        }
        if (done) {
            image.close();
            return;
        }
        frames++;
        try {
            byte[] luma = extractLuma(image);
            if (frames == 1) {
                Image.Plane p = image.getPlanes()[0];
                Log.d(TAG, "plane rowStride=" + p.getRowStride()
                        + " pixelStride=" + p.getPixelStride()
                        + " planes=" + image.getPlanes().length);
            }
            String text = decodeAny(luma, imgW, imgH);
            if (text != null && !text.trim().isEmpty()) {
                done = true;
                Log.d(TAG, "decoded after " + frames + " frames");
                final String decoded = text;
                // Persist first (belt and braces): MainActivity also
                // reloads this on resume, so the wallet survives even
                // if the activity result races with teardown.
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                        .putString(KEY_WALLET_QR_RAW, decoded).apply();
                runOnUiThread(() -> {
                    Intent data = new Intent();
                    data.putExtra(EXTRA_TEXT, decoded);
                    setResult(RESULT_OK, data);
                    finish();
                });
                // Haptic feedback is best-effort only: it must never block
                // result delivery (missing VIBRATE permission throws here).
                try {
                    Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                    if (v != null) {
                        v.vibrate(60);
                    }
                } catch (Exception ignored) {
                    // no vibration permission / no vibrator: ignore
                }
                return;
            }
        } catch (Exception e) {
            lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            if (frames % 30 == 1) {
                Log.d(TAG, "frame " + frames + " decode failed: " + lastError);
            }
        } finally {
            image.close();
        }
        if (frames % 15 == 0) {
            final long f = frames;
            runOnUiThread(() -> {
                if (hint != null) {
                    hint.setText("Point at a Bitcoin wallet QR code · frames " + f
                            + " · " + imgW + "x" + imgH
                            + (lastError.isEmpty() ? "" : " · " + lastError));
                }
            });
        }
    }

    /** Fast attempts first: on a tablet CPU the full variant sweep at
     *  1600x1200 with TRY_HARDER took seconds per frame and let the QR
     *  move out of the queued frames. Work on a 2x downscaled copy and
     *  escalate only when the cheap attempts fail. */
    private String decodeAny(byte[] luma, int w, int h) throws Exception {
        byte[] small = luma;
        int sw = w, sh = h;
        if (w >= 1200) {
            sw = w / 2;
            sh = h / 2;
            small = new byte[sw * sh];
            for (int y = 0; y < sh; y++) {
                int srcRow = (y * 2) * w;
                int dstRow = y * sw;
                for (int x = 0; x < sw; x++) {
                    small[dstRow + x] = luma[srcRow + x * 2];
                }
            }
        }
        Map<DecodeHintType, Object> hard = new EnumMap<>(DecodeHintType.class);
        hard.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hard.put(DecodeHintType.ALSO_INVERTED, Boolean.TRUE);

        String text;
        text = tryOnce(small, sw, sh, 0, null);
        if (text != null) return text;
        text = tryOnce(small, sw, sh, 0, hard);
        if (text != null) return text;
        text = tryOnce(rotate90(small, sw, sh), sh, sw, 0, hard);
        if (text != null) return text;
        text = tryOnce(rotate270(small, sw, sh), sh, sw, 0, hard);
        if (text != null) return text;
        text = tryOnce(small, sw, sh, 1, hard);
        if (text != null) return text;
        text = tryOnce(rotate90(small, sw, sh), sh, sw, 1, hard);
        if (text != null) return text;
        // Last resort reaches the original exception type for the log line.
        return tryOnce(small, sw, sh, 0, hard);
    }

    private String tryOnce(byte[] lum, int w, int h, int bin, Map<DecodeHintType, Object> hints) {
        try {
            LuminanceSource src = new PlanarYUVLuminanceSource(lum, w, h, 0, 0, w, h, false);
            BinaryBitmap bitmap = new BinaryBitmap(bin == 0
                    ? new HybridBinarizer(src) : new GlobalHistogramBinarizer(src));
            return new QRCodeReader().decode(bitmap, hints).getText();
        } catch (Exception e) {
            return null;
        }
    }

    private byte[] rotate90(byte[] src, int w, int h) {
        byte[] dst = new byte[src.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                dst[x * h + (h - 1 - y)] = src[y * w + x];
            }
        }
        return dst;
    }

    private byte[] rotate270(byte[] src, int w, int h) {
        byte[] dst = new byte[src.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                dst[(w - 1 - x) * h + y] = src[y * w + x];
            }
        }
        return dst;
    }

    private byte[] extractLuma(Image image) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer buffer = plane.getBuffer().duplicate();
        int rowStride = plane.getRowStride();
        int pixelStride = plane.getPixelStride();
        byte[] out = new byte[imgW * imgH];
        if (pixelStride == 1) {
            byte[] row = new byte[imgW];
            for (int y = 0; y < imgH; y++) {
                buffer.position(y * rowStride);
                buffer.get(row, 0, imgW);
                System.arraycopy(row, 0, out, y * imgW, imgW);
            }
        } else {
            for (int y = 0; y < imgH; y++) {
                int rowOff = y * rowStride;
                for (int x = 0; x < imgW; x++) {
                    out[y * imgW + x] = buffer.get(rowOff + x * pixelStride);
                }
            }
        }
        return out;
    }

    // Camera2 has no single "QR mode" switch, but the barcode scene mode
    // plus continuous-video AF are the settings meant for reading codes:
    // they keep focus hunting on moving/near targets. Both are applied
    // only when the camera reports them as available (fixed-focus front
    // cameras, for example, offer neither).
    private void applyScanSettings(CaptureRequest.Builder b) {
        try {
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            CameraCharacteristics cc = cm.getCameraCharacteristics(chosenId);
            int[] scenes = cc.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES);
            if (scenes != null) {
                for (int m : scenes) {
                    if (m == CaptureRequest.CONTROL_SCENE_MODE_BARCODE) {
                        b.set(CaptureRequest.CONTROL_SCENE_MODE,
                                CaptureRequest.CONTROL_SCENE_MODE_BARCODE);
                        Log.d(TAG, "scene mode: BARCODE");
                        break;
                    }
                }
            }
            int[] afs = cc.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
            if (afs != null) {
                boolean hasVideo = false;
                boolean hasPicture = false;
                for (int m : afs) {
                    if (m == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO) hasVideo = true;
                    if (m == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) hasPicture = true;
                }
                if (hasVideo) {
                    b.set(CaptureRequest.CONTROL_AF_MODE,
                            CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
                    Log.d(TAG, "af mode: CONTINUOUS_VIDEO");
                } else if (hasPicture) {
                    b.set(CaptureRequest.CONTROL_AF_MODE,
                            CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                    Log.d(TAG, "af mode: CONTINUOUS_PICTURE");
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "applyScanSettings failed", e);
        }
    }

    private void closeCamera() {
        if (session != null) {
            session.close();
            session = null;
        }
        if (camera != null) {
            camera.close();
            camera = null;
        }
        if (reader != null) {
            reader.close();
            reader = null;
        }
    }
}
