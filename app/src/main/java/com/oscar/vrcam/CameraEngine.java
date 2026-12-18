package com.oscar.vrcam;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Range;
import android.util.Rational;
import android.util.Size;

import androidx.annotation.NonNull;
import androidx.camera.camera2.interop.Camera2CameraControl;
import androidx.camera.camera2.interop.Camera2CameraInfo;
import androidx.camera.camera2.interop.Camera2Interop;
import androidx.camera.camera2.interop.CaptureRequestOptions;
import androidx.camera.core.AspectRatio;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExposureState;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.FocusMeteringResult;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.core.ZoomState;
import androidx.camera.video.FallbackStrategy;
import androidx.camera.video.MediaStoreOutputOptions;
import androidx.camera.video.PendingRecording;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;
import androidx.camera.core.resolutionselector.AspectRatioStrategy;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleOwner;

import com.google.common.util.concurrent.ListenableFuture;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Thin wrapper over CameraX: preview, zoom, exposure compensation, flash,
 * tap-to-focus and photo capture into Pictures/VRCam.
 */
class CameraEngine {

    interface Callback {
        void onReady();

        void onSaved(String path);

        void onError(String msg);
    }

    private final Context ctx;
    private final LifecycleOwner owner;
    private final PreviewView previewView;
    private final PreviewView finderView;
    private final Callback cb;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private ProcessCameraProvider provider;
    private Preview preview;
    private Preview finderPreview;
    private ImageCapture capture;
    private VideoCapture<Recorder> videoCapture;
    private Recording recording;
    private Camera camera;
    private boolean binding;
    private static final long FOCUS_PUSH_MS = 45;
    private long lastFocusPushAt;
    private float lastPushedDiopters = Float.NaN;
    private boolean focusPushScheduled;
    private float pendingDiopters = Float.NaN;
    // physical grip, not display rotation: the activity is locked to landscape,
    // so the window never turns with the phone and Display.getRotation() stays
    // put whatever way the user holds it
    private android.view.OrientationEventListener tilt;
    private volatile int gripRotation = android.view.Surface.ROTATION_0;

    CameraEngine(Context ctx, LifecycleOwner owner, PreviewView background, PreviewView finder,
                 Callback cb) {
        this.ctx = ctx;
        this.owner = owner;
        this.previewView = background;
        this.finderView = finder;
        this.cb = cb;
    }

    void start() {
        if (tilt == null) {
            tilt = new android.view.OrientationEventListener(ctx) {
                @Override
                public void onOrientationChanged(int deg) {
                    if (deg == ORIENTATION_UNKNOWN) {
                        return;
                    }
                    int r;
                    if (deg >= 315 || deg < 45) {
                        r = android.view.Surface.ROTATION_0;
                    } else if (deg < 135) {
                        r = android.view.Surface.ROTATION_90;
                    } else if (deg < 225) {
                        r = android.view.Surface.ROTATION_180;
                    } else {
                        r = android.view.Surface.ROTATION_270;
                    }
                    if (r == gripRotation) {
                        return;
                    }
                    gripRotation = r;
                    main.post(() -> {
                        try {
                            if (preview != null) {
                                preview.setTargetRotation(r);
                            }
                            if (finderPreview != null) {
                                finderPreview.setTargetRotation(r);
                            }
                        } catch (Throwable t) {
                            android.util.Log.w("VRCamRot", "preview rotation: " + t);
                        }
                    });
                }
            };
            tilt.enable();
        }
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(ctx);
        future.addListener(() -> {
            try {
                provider = future.get();
                bind();
            } catch (Exception e) {
                cb.onError("相机初始化失败: " + e.getMessage());
            }
        }, ContextCompat.getMainExecutor(ctx));
    }

    private ResolutionSelector selector() {
        int ratio = CamState.ratioIdx == 0 ? AspectRatio.RATIO_4_3 : AspectRatio.RATIO_16_9;
        return new ResolutionSelector.Builder()
                .setAspectRatioStrategy(new AspectRatioStrategy(ratio, AspectRatioStrategy.FALLBACK_RULE_AUTO))
                .build();
    }

    private ResolutionSelector captureSelector() {
        int ratio = CamState.ratioIdx == 0 ? AspectRatio.RATIO_4_3 : AspectRatio.RATIO_16_9;
        ResolutionSelector.Builder b = new ResolutionSelector.Builder()
                .setAspectRatioStrategy(new AspectRatioStrategy(ratio, AspectRatioStrategy.FALLBACK_RULE_AUTO));
        int[] wh = CamState.resSize(CamState.captureRes);
        b.setResolutionStrategy(new ResolutionStrategy(new Size(wh[0], wh[1]),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER));
        return b.build();
    }

    private int afMode() {
        switch (CamState.focusMode) {
            case 0:
                return CaptureRequest.CONTROL_AF_MODE_OFF;
            case 2:
                return CaptureRequest.CONTROL_AF_MODE_AUTO;
            case 3:
                return CaptureRequest.CONTROL_AF_MODE_OFF;
            default:
                return CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE;
        }
    }

    private Preview buildPreview() {
        Preview.Builder pb = new Preview.Builder().setResolutionSelector(selector())
                .setTargetRotation(gripRotation);
        try {
            Camera2Interop.Extender ex = new Camera2Interop.Extender<>(pb);
            // Automatic AF is left to CameraX so startFocusAndMetering() can
            // set AF regions and trigger AF_AUTO. Forcing an AF mode on two
            // Preview use cases makes every focus request fail on this device.
            if (CamState.focusMode == 0) {
                ex.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE,
                        CaptureRequest.CONTROL_AF_MODE_OFF);
            } else if (CamState.focusMode == 3) {
                // Focus distance is baked in here as well: the Camera2 interop
                // template option is honoured by every OEM HAL, while the live
                // Camera2CameraControl option is silently dropped on some of
                // them. The slider therefore also triggers a rebind on release.
                ex.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE,
                                CaptureRequest.CONTROL_AF_MODE_OFF)
                        .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE,
                                CamState.diopters());
            }
            bakeManualExposure(ex);
        } catch (Throwable ignored) {
        }
        return pb.build();
    }

    /**
     * Fixed shutter / ISO has to be baked into the template as well: this HAL
     * only reads the sensor keys when the session is configured, exactly like
     * the manual focus distance, so the live Camera2CameraControl update is
     * dropped. AE has to go OFF for the values to stick at all.
     */
    private void bakeManualExposure(Camera2Interop.Extender<?> ex) {
        if (!CamState.manualExposure()) {
            return;
        }
        long ns = CamState.exposureNs();
        long frame = Math.max(ns + 33_000_000L, 33_333_333L);
        ex.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE,
                        CaptureRequest.CONTROL_AE_MODE_OFF)
                .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, ns)
                .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY,
                        CamState.exposureIso())
                .setCaptureRequestOption(CaptureRequest.SENSOR_FRAME_DURATION, frame);
    }

    boolean bind() {
        if (provider == null || binding) {
            return true;
        }
        long bindStart = SystemClock.uptimeMillis();
        binding = true;
        provider.unbindAll();

        preview = buildPreview();
        finderPreview = buildPreview();
        preview.setSurfaceProvider(previewView.getSurfaceProvider());
        finderPreview.setSurfaceProvider(finderView.getSurfaceProvider());

        ImageCapture.Builder ib = new ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setResolutionSelector(captureSelector());
        try {
            // the still has to use the same manual exposure as the preview,
            // otherwise a long exposure would only brighten the live image
            bakeManualExposure(new Camera2Interop.Extender<>(ib));
        } catch (Throwable ignored) {
        }
        capture = ib.build();
        applyFlash();

        // Video mode swaps ImageCapture for VideoCapture: two Preview
        // surfaces plus both capture use cases at once is beyond this
        // device's stream combination, so only one is bound at a time.
        if (CamState.videoMode) {
            Recorder recorder = new Recorder.Builder()
                    .setQualitySelector(QualitySelector.fromOrderedList(
                            Arrays.asList(Quality.FHD, Quality.HD, Quality.SD),
                            FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
                    .build();
            videoCapture = VideoCapture.withOutput(recorder);
        } else {
            videoCapture = null;
        }

        CameraSelector sel;
        // CamState.lensFacing: 0 = back, 1 = front (default front)
        boolean front = CamState.lensFacing == 1;
        if (front) {
            sel = new CameraSelector.Builder().requireLensFacing(CameraSelector.LENS_FACING_FRONT).build();
        } else {
            sel = new CameraSelector.Builder().requireLensFacing(CameraSelector.LENS_FACING_BACK).build();
        }

        try {
            if (videoCapture != null) {
                // This device rejects a second Preview surface next to a
                // VideoCapture ("No supported surface combination"), so the
                // inner finder falls back to showing the background preview
                // through it while recording mode is active.
                camera = provider.bindToLifecycle(owner, sel, preview, videoCapture);
            } else {
                camera = provider.bindToLifecycle(owner, sel, preview, finderPreview, capture);
            }
        } catch (Exception e) {
            binding = false;
            cb.onError("相机设置无法应用: " + e.getClass().getSimpleName() + " | "
                    + (e.getMessage() == null ? "" : e.getMessage()));
            return false;
        }

        binding = false;
        android.util.Log.i("VRCamBind", "bind took " + (SystemClock.uptimeMillis() - bindStart) + "ms");
        applyZoom();
        applyExposure();
        readCharacteristics();
        if (CamState.focusMode == 3) {
            applyManualFocus();
        }
        if (CamState.focusMode == 2 && CamState.afCapable && finderView.getWidth() > 0) {
            // semi-auto: focus once at the centre of the inner viewfinder
            focusAt(finderView.getLeft() + finderView.getWidth() / 2f,
                    finderView.getTop() + finderView.getHeight() / 2f);
        }
        cb.onReady();
        return true;
    }

    private void readCharacteristics() {
        if (camera == null) {
            return;
        }
        try {
            Camera2CameraInfo info = Camera2CameraInfo.from(camera.getCameraInfo());
            Float md = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            float[] aps = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES);
            CamState.maxDiopter = md == null ? 0f : md;
            CamState.apertureVal = (aps != null && aps.length > 0) ? aps[0] : 0f;
            int[] afm = info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
            StringBuilder sb = new StringBuilder();
            boolean auto = false;
            if (afm != null) {
                for (int m : afm) {
                    sb.append(m).append(',');
                    if (m != CaptureRequest.CONTROL_AF_MODE_OFF) {
                        auto = true;
                    }
                }
            }
            CamState.afModes = sb.toString();
            CamState.afCapable = auto;
            // Some OEM logical cameras report 0 diopters even though the lens
            // does move; without a range the manual slider would be dead.
            if (CamState.maxDiopter <= 0.0001f && auto && CamState.lensFacing == 0) {
                CamState.maxDiopter = 10f;
            }
            CamState.manualFocusCapable = CamState.maxDiopter > 0.0001f;
            Range<Long> exRange =
                    info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
            if (exRange != null) {
                CamState.expMinNs = exRange.getLower();
                CamState.expMaxNs = exRange.getUpper();
            }
            Range<Integer> isoRange =
                    info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
            if (isoRange != null) {
                CamState.isoMin = isoRange.getLower();
                CamState.isoMax = isoRange.getUpper();
            }
            if ((!auto && (CamState.focusMode == 1 || CamState.focusMode == 2))
                    || (!CamState.manualFocusCapable && CamState.focusMode == 3)) {
                CamState.focusMode = 0;
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Best-effort live focus. On this HAL the Camera2CameraControl update is
     * dropped or canceled, so this is only a shortcut for devices that do
     * honour it; the slider also steps the lens through a session rebind.
     */
    void applyManualFocus() {
        scheduleFocusPush(false);
    }

    private void scheduleFocusPush(boolean force) {
        if (camera == null || CamState.maxDiopter <= 0.0001f) {
            return;
        }
        pendingDiopters = CamState.diopters();
        long now = SystemClock.uptimeMillis();
        if (force || now - lastFocusPushAt >= FOCUS_PUSH_MS) {
            pushFocus();
            return;
        }
        if (!focusPushScheduled) {
            focusPushScheduled = true;
            main.postDelayed(() -> {
                focusPushScheduled = false;
                if (camera != null && CamState.focusMode == 3) {
                    pushFocus();
                }
            }, FOCUS_PUSH_MS - (now - lastFocusPushAt));
        }
    }

    private void pushFocus() {
        if (Float.isNaN(pendingDiopters)) {
            return;
        }
        final float diopters = pendingDiopters;
        if (Math.abs(diopters - lastPushedDiopters) < 0.01f) {
            return;
        }
        lastPushedDiopters = diopters;
        lastFocusPushAt = SystemClock.uptimeMillis();
        try {
            // Only the distance is pushed here: the AF-off mode is already baked
            // into both Preview templates, and mixing AF/zoom keys into this
            // update makes CameraX stall the future forever on this HAL.
            CaptureRequestOptions opts = new CaptureRequestOptions.Builder()
                    .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, diopters)
                    .build();
            final ListenableFuture<Void> fut =
                    Camera2CameraControl.from(camera.getCameraControl()).setCaptureRequestOptions(opts);
            fut.addListener(() -> {
                try {
                    fut.get();
                    android.util.Log.i("VRCamFocus", "ok diopters=" + diopters);
                } catch (Exception e) {
                    android.util.Log.i("VRCamFocus", "canceled diopters=" + diopters
                            + " (" + e.getClass().getSimpleName() + ")");
                }
            }, ContextCompat.getMainExecutor(ctx));
        } catch (Throwable t) {
            android.util.Log.e("VRCamFocus", "threw", t);
        }
    }

    void rebind() {
        bind();
    }

    boolean isBinding() {
        return binding;
    }

    boolean rebindChecked() {
        return bind();
    }

    // ---------------------------------------------------------------- optics

    /**
     * Real zoom-ratio range of the bound camera. CameraX clamps its own
     * ZoomState min to 1.0 on this device even though the HAL exposes 0.6
     * (ultra-wide) for the back logical camera, so read the Camera2 range.
     */
    private Range<Float> zoomRange() {
        ZoomState zs = camera.getCameraInfo().getZoomState().getValue();
        float cxMin = zs != null ? zs.getMinZoomRatio() : 1f;
        float cxMax = zs != null ? zs.getMaxZoomRatio() : 1f;
        try {
            // read the real Camera2 range through CameraManager: CameraX's
            // Camera2CameraInfo whitelist drops CONTROL_ZOOM_RATIO_RANGE and
            // CameraX clamps its ZoomState min to 1.0 on this device
            String id = Camera2CameraInfo.from(camera.getCameraInfo()).getCameraId();
            android.hardware.camera2.CameraManager cm =
                    (android.hardware.camera2.CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            @SuppressWarnings("unchecked")
            Range<Float> r = (Range<Float>) cm.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            if (r != null && r.getLower() > 0f && r.getUpper() >= r.getLower()) {
                return new Range<>(Math.min(cxMin, r.getLower()), Math.max(cxMax, r.getUpper()));
            }
        } catch (Throwable ignored) {
        }
        return new Range<>(cxMin, cxMax);
    }

    /**
     * Maps the Z slider position to a zoom ratio. With an ultra-wide lens
     * (min < 1) the bottom third of the track is min..1.0x and the rest is
     * 1.0x..max; ZOOM_BASE always lands exactly on the main camera (1.0x).
     * Lenses without ultra-wide (front) rest at their minimum from 0..ZOOM_BASE.
     */
    private float zoomRatioFor(Range<Float> rng, float norm) {
        float min = rng.getLower();
        float max = Math.max(min, rng.getUpper());
        float base = CamState.ZOOM_BASE;
        if (min < 0.999f) {
            if (norm <= base) {
                float t = Math.max(0f, norm) / base;
                return (float) (min * Math.pow(1f / min, t));
            }
            float t = Math.min(1f, (norm - base) / (1f - base));
            return (float) Math.pow(max, t);
        }
        if (norm <= base) {
            return min;
        }
        float t = Math.min(1f, (norm - base) / (1f - base));
        return (float) (min * Math.pow(max / min, t));
    }

    void applyZoom() {
        if (camera == null) {
            return;
        }
        float r = zoomRatioFor(zoomRange(), CamState.zoomNorm);
        try {
            // set CONTROL_ZOOM_RATIO directly: CameraX's own ZoomControl
            // refuses ratios below its clamped min (1.0) on this device
            CaptureRequestOptions.Builder b = new CaptureRequestOptions.Builder()
                    .setCaptureRequestOption(CaptureRequest.CONTROL_ZOOM_RATIO, r);
            // options are replaced wholesale, so keep the manual focus distance
            // in the same push or zooming would snap the lens back to AF
            if (CamState.focusMode == 3 && CamState.maxDiopter > 0.0001f) {
                b.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE,
                                CaptureRequest.CONTROL_AF_MODE_OFF)
                        .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE,
                                CamState.diopters());
            }
            CaptureRequestOptions opts = b.build();
            Camera2CameraControl.from(camera.getCameraControl()).setCaptureRequestOptions(opts);
        } catch (Throwable ignored) {
        }
    }

    String zoomLabel() {
        if (camera == null) {
            return "1.0x";
        }
        float r = zoomRatioFor(zoomRange(), CamState.zoomNorm);
        return String.format(Locale.US, "%.1fx", r);
    }

    void applyExposure() {
        if (camera == null) {
            return;
        }
        ExposureState es = camera.getCameraInfo().getExposureState();
        Range<Integer> rng = es.getExposureCompensationRange();
        int idx = Math.round(rng.getLower() + CamState.expNorm * (rng.getUpper() - rng.getLower()));
        try {
            camera.getCameraControl().setExposureCompensationIndex(idx);
        } catch (Exception ignored) {
        }
    }

    String exposureLabel() {
        if (camera == null) {
            return "0.0";
        }
        ExposureState es = camera.getCameraInfo().getExposureState();
        Range<Integer> rng = es.getExposureCompensationRange();
        Rational step = es.getExposureCompensationStep();
        float stepF = (float) step.getNumerator() / step.getDenominator();
        float ev = Math.round(rng.getLower() + CamState.expNorm * (rng.getUpper() - rng.getLower())) * stepF;
        return String.format(Locale.US, "%+.1f", ev);
    }

    void applyFlash() {
        if (capture == null) {
            return;
        }
        int mode;
        switch (CamState.flash) {
            case 1:
                mode = ImageCapture.FLASH_MODE_ON;
                break;
            case 2:
                mode = ImageCapture.FLASH_MODE_AUTO;
                break;
            default:
                mode = ImageCapture.FLASH_MODE_OFF;
        }
        try {
            capture.setFlashMode(mode);
        } catch (Exception ignored) {
        }
    }

    void focusAt(float viewX, float viewY) {
        if (camera == null) {
            return;
        }
        try {
            float localX = viewX - finderView.getLeft();
            float localY = viewY - finderView.getTop();
            FocusMeteringAction action = new FocusMeteringAction.Builder(
                    finderView.getMeteringPointFactory().createPoint(localX, localY),
                    FocusMeteringAction.FLAG_AF | FocusMeteringAction.FLAG_AE).build();
            ListenableFuture<FocusMeteringResult> future =
                    camera.getCameraControl().startFocusAndMetering(action);
            future.addListener(() -> {
                try {
                    if (!future.get().isFocusSuccessful() && CamState.toastOn) {
                        android.widget.Toast.makeText(ctx, "对焦失败，请换个位置重试",
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                } catch (Throwable t) {
                    if (CamState.toastOn) {
                        android.widget.Toast.makeText(ctx, "对焦失败，请重试",
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                }
            }, ContextCompat.getMainExecutor(ctx));
        } catch (Throwable t) {
            if (CamState.toastOn) {
                android.widget.Toast.makeText(ctx, "对焦不可用: " + t.getClass().getSimpleName(),
                        android.widget.Toast.LENGTH_SHORT).show();
            }
        }
    }

    boolean hasFrontCamera() {
        if (provider == null) {
            return false;
        }
        try {
            return provider.hasCamera(new CameraSelector.Builder()
                    .requireLensFacing(CameraSelector.LENS_FACING_FRONT).build());
        } catch (Exception e) {
            return false;
        }
    }

    // --------------------------------------------------------------- capture

    void capturePhoto(boolean mirror) {
        if (capture == null) {
            cb.onError("相机尚未就绪");
            return;
        }
        String name = "VRCam_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date()) + ".jpg";
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/VRCam");
        cv.put(MediaStore.Images.Media.IS_PENDING, 1);

        ContentResolver resolver = ctx.getContentResolver();
        Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
        if (uri == null) {
            cb.onError("无法创建照片文件");
            return;
        }

        boolean plain = CamState.filterIdx == 0 && CamState.lutIdx < 0 && !mirror && !ShotMeta.frame;
        // the window is locked to landscape, so the display rotation never
        // changes no matter how the phone is held; use the physical grip from
        // the orientation sensor instead, or a 180° flip keeps coming out of
        // the camera with the bind-time orientation
        int dispRot = gripRotation;
        try {
            capture.setTargetRotation(dispRot);
        } catch (Throwable t) {
            android.util.Log.w("VRCamRot", "setTargetRotation failed: " + t);
        }
        android.util.Log.i("VRCamRot", "capture gripRotation=" + dispRot
                + " displayRotation=" + displayRotation());
        capture.takePicture(io, new ImageCapture.OnImageCapturedCallback() {
            @Override
            public void onCaptureSuccess(@NonNull ImageProxy proxy) {
                try {
                    byte[] bytes = new byte[proxy.getPlanes()[0].getBuffer().remaining()];
                    proxy.getPlanes()[0].getBuffer().get(bytes);
                    OutputStream os = resolver.openOutputStream(uri);
                    if (os == null) {
                        throw new java.io.IOException("无法写入照片文件");
                    }
                    if (plain) {
                        os.write(bytes);
                    } else {
                        int rotation = proxy.getImageInfo().getRotationDegrees();
                        Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                        if (bmp == null) {
                            throw new java.io.IOException("解码照片失败");
                        }
                        Bitmap out = render(bmp, rotation, mirror, CamState.filterIdx);
                        bmp.recycle();
                        int[] want = presetTarget();
                        if (CamState.lutIdx >= 0) {
                            Lut lut = LutStore.get(CamState.lutIdx);
                            android.util.Log.i("VRCamLut", "apply idx=" + CamState.lutIdx
                                    + " name=" + LutStore.name(CamState.lutIdx)
                                    + " lut=" + (lut == null ? "null" : lut.size + "^3")
                                    + " strength=" + CamState.lutStrength);
                            if (lut != null) {
                                Bitmap graded = lut.apply(out, CamState.lutStrength);
                                out.recycle();
                                out = graded;
                            }
                        }
                        if (ShotMeta.frame) {
                            Bitmap framed = null;
                            if (want != null) {
                                // 8K / 16K: the caption canvas is the target size and
                                // the photo is scaled straight into it
                                try {
                                    framed = PhotoFrame.compose(out, want[0], want[1]);
                                } catch (Throwable t) {
                                    android.util.Log.w("VRCamFrame", "target " + want[0] + "x"
                                            + want[1] + " failed, falling back", t);
                                }
                                if (framed == null && want[0] > 7680) {
                                    try {
                                        framed = PhotoFrame.compose(out, 7680, 4320);
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }
                            if (framed == null) {
                                try {
                                    framed = PhotoFrame.compose(out);
                                } catch (Throwable t) {
                                    android.util.Log.e("VRCamFrame", "frame failed", t);
                                }
                            }
                            if (framed != null) {
                                out.recycle();
                                out = framed;
                            }
                        } else if (want != null) {
                            out = scaleTo(out, want[0], want[1]);
                        }
                        out.compress(Bitmap.CompressFormat.JPEG, 95, os);
                        out.recycle();
                    }
                    os.close();
                    publish(uri);
                    main.post(() -> cb.onSaved("Pictures/VRCam"));
                } catch (Exception e) {
                    main.post(() -> cb.onError("保存失败: " + e.getMessage()));
                } finally {
                    proxy.close();
                }
            }

            @Override
            public void onError(@NonNull ImageCaptureException e) {
                main.post(() -> cb.onError("拍照失败: " + e.getMessage()));
            }
        });
    }

    /** Target picture size for the 8K / 16K presets, null for the normal ones. */    private int[] presetTarget() {
        if (CamState.captureRes < 4) {
            return null;
        }
        return CamState.resSize(CamState.captureRes);
    }

    /** Frame-less path for 8K / 16K: plain resample, 565 if ARGB will not fit. */
    private Bitmap scaleTo(Bitmap b, int w, int h) {
        try {
            Bitmap sc = Bitmap.createScaledBitmap(b, w, h, true);
            if (sc != b) {
                b.recycle();
            }
            return sc;
        } catch (Throwable t) {
            android.util.Log.w("VRCamUpscale", "scale " + w + "x" + h + " failed: " + t);
            return b;
        }
    }

    /** Current display rotation, falling back to 0 when the window is gone. */
    private int displayRotation() {
        try {
            android.view.WindowManager wm =
                    (android.view.WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            if (wm != null) {
                android.view.Display d = wm.getDefaultDisplay();
                if (d != null) {
                    return d.getRotation();
                }
            }
        } catch (Throwable ignored) {
        }
        return android.view.Surface.ROTATION_0;
    }

    private void publish(Uri uri) {
        ContentValues done = new ContentValues();
        done.put(MediaStore.Images.Media.IS_PENDING, 0);
        try {
            ctx.getContentResolver().update(uri, done, null, null);
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- record

    boolean startRecording() {
        if (videoCapture == null) {
            cb.onError("视频模式尚未就绪");
            return false;
        }
        if (recording != null) {
            return true;
        }
        String name = "VRCam_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".mp4";
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Video.Media.DISPLAY_NAME, name);
        cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        cv.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/VRCam");
        cv.put(MediaStore.Video.Media.IS_PENDING, 1);
        try {
            MediaStoreOutputOptions out = new MediaStoreOutputOptions.Builder(
                    ctx.getContentResolver(), MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
                    .setContentValues(cv)
                    .build();
            PendingRecording pr = videoCapture.getOutput().prepareRecording(ctx, out);
            if (CamState.audioGranted) {
                try {
                    pr = pr.withAudioEnabled();
                } catch (Throwable ignored) {
                    // no mic permission after all: fall back to silent video
                }
            }
            recording = pr.start(ContextCompat.getMainExecutor(ctx), event -> {
                if (event instanceof VideoRecordEvent.Finalize) {
                    VideoRecordEvent.Finalize f = (VideoRecordEvent.Finalize) event;
                    recording = null;
                    CamState.recording = false;
                    if (f.hasError()) {
                        cb.onError("录制失败，已停止 (" + f.getError() + ")");
                    } else {
                        ContentValues done = new ContentValues();
                        done.put(MediaStore.Video.Media.IS_PENDING, 0);
                        try {
                            ctx.getContentResolver().update(
                                    f.getOutputResults().getOutputUri(), done, null, null);
                        } catch (Exception ignored) {
                        }
                        cb.onSaved("Movies/VRCam");
                    }
                }
            });
            CamState.recording = true;
            return true;
        } catch (Throwable t) {
            recording = null;
            CamState.recording = false;
            cb.onError("无法开始录制: " + t.getClass().getSimpleName());
            return false;
        }
    }

    void stopRecording() {
        if (recording != null) {
            try {
                recording.stop();
            } catch (Throwable ignored) {
            }
            recording = null;
        }
        CamState.recording = false;
    }

    private Bitmap render(Bitmap src, int rotation, boolean mirror, int filter) {
        Matrix m = new Matrix();
        m.postRotate(rotation);
        if (mirror) {
            m.postScale(-1f, 1f);
        }
        RectF bounds = new RectF(0, 0, src.getWidth(), src.getHeight());
        m.mapRect(bounds);
        m.postTranslate(-bounds.left, -bounds.top);

        int w = Math.max(1, Math.round(bounds.width()));
        int h = Math.max(1, Math.round(bounds.height()));
        Bitmap dst = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(dst);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        if (filter > 0) {
            paint.setColorFilter(new ColorMatrixColorFilter(colorMatrix(filter)));
        }
        canvas.drawBitmap(src, m, paint);
        return dst;
    }

    private ColorMatrix colorMatrix(int filter) {
        ColorMatrix cm = new ColorMatrix();
        switch (filter) {
            case 1: // 黑白
                cm.setSaturation(0f);
                break;
            case 2: // 暖调
                cm.setScale(1.10f, 1.02f, 0.88f, 1f);
                break;
            case 3: // 冷调
                cm.setScale(0.92f, 1.00f, 1.12f, 1f);
                break;
            case 4: // 胶片：略降对比、提暖
                cm.setSaturation(0.85f);
                ColorMatrix contrast = new ColorMatrix(new float[]{
                        0.92f, 0, 0, 0, 12,
                        0, 0.92f, 0, 0, 8,
                        0, 0, 0.90f, 0, 4,
                        0, 0, 0, 1, 0});
                cm.postConcat(contrast);
                break;
            default:
                break;
        }
        return cm;
    }

    void release() {
        if (provider != null) {
            provider.unbindAll();
        }
        io.shutdown();
    }
}