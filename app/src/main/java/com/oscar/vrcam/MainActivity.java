package com.oscar.vrcam;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.RectF;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.graphics.Bitmap;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.camera.view.PreviewView;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;

public class MainActivity extends Activity implements HudView.Listener, LifecycleOwner {

    private final LifecycleRegistry lifecycleRegistry = new LifecycleRegistry(this);

    @Override
    public Lifecycle getLifecycle() {
        return lifecycleRegistry;
    }

    private static final int REQ_CAM = 11;
    private static final int REQ_MIC = 12;
    private static final int REQ_LUT = 13;

    private PreviewView previewView;
    private PreviewView finderView;
    private ImageView frozen;
    private boolean focusRebindQueued;
    private long lastLiveFocusAt;
    private LutPanel lutPanel;
    private SettingsPanel settingsPanel;
    private float finderRadius;
    private HudView hud;
    private CameraEngine engine;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean started;
    private boolean capturing;

    /** Shutter / countdown tick sounds (bundled from 音效素材.mp3). */
    private SoundPool sfx;
    private int shutterId = -1;
    private int tickId = -1;

    private void initSounds() {
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        sfx = new SoundPool.Builder().setMaxStreams(2).setAudioAttributes(attrs).build();
        sfx.setOnLoadCompleteListener((pool, sampleId, status) ->
                android.util.Log.i("VRCamSfx", "loaded id=" + sampleId + " status=" + status));
        shutterId = sfx.load(this, R.raw.shutter, 1);
        tickId = sfx.load(this, R.raw.tick, 1);
    }

    private void play(int id) {
        if (sfx == null || id < 0 || CamState.videoMode) {
            return; // silent while recording video
        }
        sfx.play(id, 1f, 1f, 1, 0, 1f);
        android.util.Log.i("VRCamSfx", "play id=" + id);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        goImmersive();
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE);

        // Always open on the rear camera; never inherit a test/flip state.
        CamState.lensFacing = 0;
        CamState.focusMode = 1; // rear camera supports continuous autofocus
        CamState.zoomNorm = CamState.ZOOM_BASE;
        CamState.videoMode = false;
        CamState.recording = false;
        CamState.audioGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;

        initSounds();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);

        previewView = new PreviewView(this);
        previewView.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        previewView.setScaleType(CamState.fillPreview
                ? PreviewView.ScaleType.FILL_CENTER : PreviewView.ScaleType.FIT_CENTER);
        root.addView(previewView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // A second, independent camera surface lives inside the viewfinder.
        // The background preview remains visible outside the bezel.
        finderView = new PreviewView(this);
        finderView.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        finderView.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        finderView.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), finderRadius);
            }
        });
        finderView.setClipToOutline(true);
        root.addView(finderView, new FrameLayout.LayoutParams(1, 1));

        // A frozen last frame sits above both surfaces: the manual-focus slider
        // has to re-configure the session for every step (this HAL only reads
        // LENS_FOCUS_DISTANCE there), which tears the surface down for a beat.
        // Holding the previous frame hides that hole instead of flashing black.
        frozen = new ImageView(this);
        frozen.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frozen.setVisibility(View.INVISIBLE);
        root.addView(frozen, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        hud = new HudView(this);
        hud.setListener(this);
        hud.setFrameListener(this::updateFinderFrame);
        root.addView(hud, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        lutPanel = new LutPanel(this);
        lutPanel.setListener(new LutPanel.Listener() {
            @Override
            public void onImport() {
                pickLuts();
            }

            @Override
            public void onPickPreset(int idx) {
                CamState.lutIdx = -1;
                CamState.filterIdx = idx;
                toast("滤镜: " + CamState.filterLabel());
                hud.invalidate();
                lutPanel.invalidate();
            }

            @Override
            public void onPickLut(int idx) {
                Lut parsed = LutStore.get(idx);
                if (parsed == null) {
                    toast("这个 LUT 解析失败");
                    return;
                }
                CamState.lutIdx = idx;
                toast("滤镜: " + CamState.filterLabel() + " (" + parsed.size + "³)");
                hud.invalidate();
                lutPanel.invalidate();
            }

            @Override
            public void onStrength(float v) {
                // nothing to push into the camera: applied when the photo is saved
            }

            @Override
            public void onClose() {
                lutPanel.close();
            }
        });
        root.addView(lutPanel, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // caption fields for the printed photo frame, edited from the 设置 tile
        ShotMeta.load(this);
        settingsPanel = new SettingsPanel(this);
        settingsPanel.setListener(new SettingsPanel.Listener() {
            @Override
            public void onSave() {
                settingsPanel.apply();
                ShotMeta.save(MainActivity.this);
                settingsPanel.close();
                toast(ShotMeta.frame ? "已保存，照片会带相框" : "已保存，照片不带相框");
                hud.invalidate();
            }

            @Override
            public void onClose() {
                settingsPanel.close();
            }
        });
        root.addView(settingsPanel, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(root);

        LutStore.refresh(this);

        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startEngine();
        } else {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM);
        }
    }

    private void updateFinderFrame(RectF rect, float radius) {
        if (finderView == null) {
            return;
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) finderView.getLayoutParams();
        int left = Math.round(rect.left);
        int top = Math.round(rect.top);
        int width = Math.max(1, Math.round(rect.width()));
        int height = Math.max(1, Math.round(rect.height()));
        if (lp.leftMargin != left || lp.topMargin != top || lp.width != width || lp.height != height) {
            lp.leftMargin = left;
            lp.topMargin = top;
            lp.width = width;
            lp.height = height;
            finderView.setLayoutParams(lp);
        }
        if (finderRadius != radius) {
            finderRadius = radius;
            finderView.invalidateOutline();
        }
    }

    private void goImmersive() {
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
    }

    /** Video recording cannot share the session with a second preview surface
     *  on this phone, so the inner window shows the background preview
     *  through it while video mode is active. */
    private void syncFinderSurface() {
        if (finderView != null) {
            finderView.setAlpha(CamState.videoMode ? 0f : 1f);
        }
    }

    private void startEngine() {
        if (started) {
            return;
        }
        started = true;
        engine = new CameraEngine(this, this, previewView, finderView, new CameraEngine.Callback() {
            @Override
            public void onReady() {
                syncFinderSurface();
                hud.invalidate();
                if (focusRebindQueued) {
                    focusRebindQueued = false;
                    stepFocus();
                } else if (draggingFocus) {
                    // let the fresh frame land, then refresh the held image and
                    // keep stepping so the slider tracks the finger
                    hud.postDelayed(() -> {
                        if (!draggingFocus) {
                            return;
                        }
                        showFrozenFrame();
                        if (focusStepPending) {
                            focusStepPending = false;
                            lastStepAt = SystemClock.uptimeMillis();
                            engine.rebind();
                        }
                    }, 90);
                    focusStepPending = false;
                } else {
                    hud.postDelayed(MainActivity.this::releaseFrozenFrame, 140);
                }
            }

            @Override
            public void onSaved(String path) {
                capturing = false;
                CamState.recording = false;
                toast("已保存到相册 / " + path);
            }

            @Override
            public void onError(String msg) {
                capturing = false;
                CamState.recording = false;
                toast(msg);
            }
        });
        engine.start();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAM) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startEngine();
            } else {
                toast("需要相机权限才能拍照");
            }
        } else if (requestCode == REQ_MIC) {
            CamState.audioGranted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (!CamState.audioGranted) {
                toast("未给麦克风权限，视频将静音录制");
            }
        }
    }

    private void toast(String s) {
        if (!CamState.toastOn) {
            return;
        }
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------- HUD events

    @Override
    public void onClose() {
        finish();
    }

    private boolean orientLocked = false;

    @Override
    public void onOrientation() {
        // portrait mode is gone: this button now toggles auto-flip vs locked landscape
        if (orientLocked) {
            orientLocked = false;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            toast("横屏方向：自动");
        } else {
            orientLocked = true;
            int rot = getWindowManager().getDefaultDisplay().getRotation();
            setRequestedOrientation(rot == android.view.Surface.ROTATION_270
                    ? ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                    : ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            toast("横屏已锁定");
        }
    }

    @Override
    public void onOrientationAuto() {
        orientLocked = false;
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        toast("横屏方向：自动");
    }

    @Override
    public void onFlip() {
        int previous = CamState.lensFacing;
        int previousFocus = CamState.focusMode;
        CamState.lensFacing = previous == 0 ? 1 : 0;
        CamState.zoomNorm = CamState.ZOOM_BASE;
        if (CamState.lensFacing == 1) {
            CamState.focusMode = 0;
        } else if (previousFocus == 0) {
            CamState.focusMode = 1;
        }
        if (engine != null) {
            engine.applyFlash();
            if (!engine.rebindChecked()) {
                CamState.lensFacing = previous;
                CamState.focusMode = previousFocus;
                engine.rebindChecked();
                toast("切换失败，已恢复原摄像头");
            } else {
                toast(CamState.lensFacing == 1 ? "已切换到前摄" : "已切换到后摄");
            }
            syncFinderSurface();
        }
        hud.invalidate();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // launchMode=singleTask: returning from Recents does not recreate the
        // activity, so re-apply the "start on the rear camera" rule here.
        if (CamState.lensFacing != 0) {
            if (CamState.recording && engine != null) {
                engine.stopRecording();
            }
            CamState.lensFacing = 0;
            CamState.focusMode = 1;
            CamState.zoomNorm = CamState.ZOOM_BASE;
            if (engine != null) {
                engine.rebindChecked();
            }
            hud.invalidate();
        }
    }

    @Override
    public void onShutter() {
        if (CamState.videoMode) {
            toggleRecording();
            return;
        }
        shoot();
    }

    private void toggleRecording() {
        if (engine == null) {
            return;
        }
        if (CamState.recording) {
            engine.stopRecording();
            hud.invalidate();
            return;
        }
        if (!CamState.audioGranted) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                CamState.audioGranted = true;
            } else {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            }
        }
        if (engine.startRecording()) {
            toast("开始录制");
        }
        hud.invalidate();
    }

    private void shoot() {
        if (engine == null || capturing) {
            return;
        }
        if (CamState.timer > 0) {
            countdown(CamState.timer);
            return;
        }
        doCapture();
    }

    private void countdown(final int seconds) {
        if (seconds <= 0) {
            hud.setCountdown(-1);
            doCapture();
            return;
        }
        hud.setCountdown(seconds);
        play(tickId);
        handler.postDelayed(() -> countdown(seconds - 1), 1000);
    }

    private void doCapture() {
        capturing = true;
        play(shutterId);
        hud.flashViewfinder();
        final boolean mirror = CamState.lensFacing == 1;
        handler.postDelayed(() -> {
            if (engine != null) {
                engine.capturePhoto(mirror);
            }
        }, 0L);
        handler.postDelayed(() -> capturing = false, 2500L);
    }

    @Override
    public void onReset() {
        CamState.expNorm = 0.5f;
        CamState.zoomNorm = CamState.ZOOM_BASE;
        if (engine != null) {
            engine.applyExposure();
            engine.applyZoom();
        }
        hud.invalidate();
    }

    @Override
    public void onSlider(int which, float norm) {
        if (engine == null) {
            return;
        }
        if (which == 0) {
            engine.applyExposure();
        } else {
            engine.applyZoom();
        }
    }

    @Override
    public void onInfoRow(int row, int hitId) {
        switch (row) {
            case 0:
                CamState.videoMode = !CamState.videoMode;
                if (!CamState.videoMode && CamState.recording && engine != null) {
                    engine.stopRecording();
                }
                if (engine != null) {
                    engine.rebind();
                }
                syncFinderSurface();
                toast(CamState.videoMode ? "拍照模式: 视频" : "拍照模式: 单张");
                break;
            case 1:
                CamState.ratioIdx = (CamState.ratioIdx + 1) % 2;
                if (engine != null) {
                    engine.rebind();
                }
                break;
            case 2:
                hud.openFocusSubmenu();
                break;
            case 3:
                hud.openFilterSubmenu();
                break;
            default:
                break;
        }
        hud.invalidate();
    }

    @Override
    public void onQuickTile(int idx) {
        switch (idx) {
            case 1:
                CamState.cycleTimer();
                toast(CamState.timer == 0 ? "倒计时关闭" : "倒计时 " + CamState.timer + " 秒");
                break;
            case 2:
                CamState.videoMode = !CamState.videoMode;
                if (!CamState.videoMode && CamState.recording && engine != null) {
                    engine.stopRecording();
                }
                if (engine != null) {
                    engine.rebind();
                }
                syncFinderSurface();
                toast(CamState.videoMode ? "拍照模式: 视频" : "拍照模式: 单张");
                break;
            case 3:
                CamState.fillPreview = !CamState.fillPreview;
                PreviewView.ScaleType scale = CamState.fillPreview
                        ? PreviewView.ScaleType.FILL_CENTER : PreviewView.ScaleType.FIT_CENTER;
                previewView.setScaleType(scale);
                finderView.setScaleType(scale);
                toast(CamState.fillPreview ? "画面铺满" : "画面完整");
                break;
            case 4:
                CamState.cycleAux();
                break;
            default:
                break;
        }
        hud.invalidate();
    }

    @Override
    public void onFocusMode(int mode) {
        if ((mode == 1 || mode == 2) && !CamState.afCapable) {
            CamState.focusMode = 0;
            toast(CamState.lensFacing == 1 ? "前摄为固定焦距，请切换后摄对焦" : "当前摄像头不支持自动对焦");
            hud.invalidate();
            return;
        }
        if (mode == 3 && !CamState.manualFocusCapable) {
            CamState.focusMode = 0;
            toast(CamState.lensFacing == 1 ? "前摄不支持手动调焦，请切换后摄" : "当前摄像头不支持手动调焦");
            hud.invalidate();
            return;
        }
        CamState.focusMode = mode;
        if (engine != null) {
            engine.rebind();
        }
        if (mode == 2 || mode == 3) {
            hud.flashFocusRing();
        }
        toast("对焦: " + CamState.FOCUS_NAMES[mode]);
        hud.invalidate();
    }

    @Override
    public void onToggleShowFocus() {
        CamState.showFocusUI = !CamState.showFocusUI;
        if (CamState.showFocusUI && (CamState.focusMode == 2 || CamState.focusMode == 3)) {
            hud.flashFocusRing();
        }
        toast(CamState.showFocusUI ? "对焦圈: 显示" : "对焦圈: 隐藏");
        hud.invalidate();
    }

    @Override
    public void onSelectRes(int i) {
        if (CamState.captureRes == i) {
            return;
        }
        int prev = CamState.captureRes;
        CamState.captureRes = i;
        boolean ok = engine == null || engine.rebindChecked();
        if (!ok) {
            CamState.captureRes = prev;
            if (engine != null) {
                engine.rebind();
            }
            toast("该分辨率不支持，已保持 " + CamState.RES_NAMES[prev]);
            hud.invalidate();
            return;
        }
        toast("分辨率: " + CamState.RES_NAMES[i] + " " + CamState.RES_SUB[i]);
        hud.invalidate();
    }

    @Override
    public void onSelectFilter(int i) {
        CamState.lutIdx = -1;
        CamState.filterIdx = i;
        toast("滤镜: " + CamState.filterLabel());
        hud.invalidate();
    }

    @Override
    public void onLut() {
        // Anything dropped into Android/data/com.oscar.vrcam/files/LUTs is
        // picked up automatically, so a whole pack can be added in one go.
        new Thread(() -> {
            final int added = LutStore.importFolder(this);
            runOnUiThread(() -> {
                LutStore.refresh(this);
                lutPanel.open();
                if (added > 0) {
                    toast("已从 LUTs 文件夹导入 " + added + " 个");
                }
            });
        }).start();
    }

    private void pickLuts() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(i, REQ_LUT);
        } catch (Exception e) {
            toast("没有可用的文件选择器");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_LUT || resultCode != RESULT_OK || data == null) {
            return;
        }
        final java.util.List<Uri> uris = new java.util.ArrayList<>();
        if (data.getClipData() != null) {
            android.content.ClipData cd = data.getClipData();
            for (int i = 0; i < cd.getItemCount(); i++) {
                uris.add(cd.getItemAt(i).getUri());
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (uris.isEmpty()) {
            return;
        }
        toast("正在导入 " + uris.size() + " 个 LUT…");
        final android.content.ContentResolver cr = getContentResolver();
        new Thread(() -> {
            int ok = 0;
            for (Uri u : uris) {
                String name = null;
                try (android.database.Cursor c = cr.query(u, null, null, null, null)) {
                    if (c != null && c.moveToFirst()) {
                        int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                        if (idx >= 0) {
                            name = c.getString(idx);
                        }
                    }
                } catch (Exception ignored) {
                }
                if (LutStore.importUri(this, u, name) != null) {
                    ok++;
                }
            }
            final int done = ok;
            runOnUiThread(() -> {
                LutStore.refresh(this);
                lutPanel.invalidate();
                hud.invalidate();
                toast(done == 0 ? "导入失败：不是有效的 .cube 文件"
                        : ("已导入 " + done + " 个 LUT" + (done < uris.size() ? "，其余无效" : "")));
            });
        }).start();
    }

    @Override
    public void onSelectGuide(int i) {
        CamState.aux = Math.max(0, Math.min(1, i));
        hud.invalidate();
    }

    @Override
    public void onToggleNight() {
        CamState.nightMode = !CamState.nightMode;
        toast(CamState.nightMode
                ? "夜景算法: 开（曝光 " + (CamState.shutterIdx == 0 ? "0.2s" : CamState.shutterLabel())
                        + " + ISO " + CamState.exposureIso() + "）"
                : "夜景算法: 关");
        hud.invalidate();
        rebindExposure();
    }

    @Override
    public void onSelectShutter(int i) {
        int idx = Math.max(0, Math.min(CamState.SHUTTER_NAMES.length - 1, i));
        if (idx == CamState.shutterIdx) {
            return;
        }
        CamState.shutterIdx = idx;
        toast(idx == 0 ? "曝光时长: 自动（AE）"
                : "曝光时长: " + CamState.shutterLabel() + "（ISO " + CamState.exposureIso() + "）");
        hud.invalidate();
        rebindExposure();
    }

    @Override
    public void onSettings() {
        if (settingsPanel != null) {
            settingsPanel.open();
        }
    }

    /**
     * Exposure keys are read by the HAL only while the session is configured,
     * so a new shutter/ISO needs a session rebuild; the last frame stays on
     * screen to cover the black gap, the same trick the focus drag uses.
     */
    private void rebindExposure() {
        if (engine == null) {
            return;
        }
        showFrozenFrame();
        engine.rebind();
        hud.postDelayed(this::releaseFrozenFrame, 420);
    }

    @Override
    public void onFocal(float norm) {
        if (engine == null || CamState.focusMode != 3) {
            return;
        }
        // The HAL only reads LENS_FOCUS_DISTANCE while the session is being
        // configured (Camera2CameraControl pushes are dropped or canceled), so
        // the lens is stepped by re-configuring the session while dragging.
        engine.applyManualFocus();
        draggingFocus = true;
        long now = SystemClock.uptimeMillis();
        if (now - lastStepAt < 110) {
            focusStepPending = true;
            return;
        }
        lastStepAt = now;
        stepFocus();
    }

    private Bitmap freezeBuf;
    private boolean draggingFocus;
    private long lastStepAt;
    private boolean focusStepPending;

    private void stepFocus() {
        if (engine == null || CamState.focusMode != 3) {
            return;
        }
        if (engine.isBinding()) {
            focusRebindQueued = true;
            return;
        }
        showFrozenFrame();
        engine.rebind();
    }

    /** Holds the last live frame over the preview while the surface is rebuilt. */
    private void showFrozenFrame() {
        if (CamState.videoMode || frozen == null) {
            return;
        }
        int w = previewView.getWidth();
        int h = previewView.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        if (freezeBuf == null || freezeBuf.getWidth() != w || freezeBuf.getHeight() != h) {
            freezeBuf = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        }
        Bitmap shot = previewView.getBitmap();
        if (shot == null) {
            return;
        }
        frozen.setImageBitmap(shot);
        frozen.setVisibility(View.VISIBLE);
    }

    private void releaseFrozenFrame() {
        frozen.setVisibility(View.INVISIBLE);
        frozen.setImageDrawable(null);
    }

    @Override
    public void onFocalSettled() {
        if (engine == null || CamState.focusMode != 3) {
            return;
        }
        draggingFocus = false;
        focusStepPending = false;
        lastLiveFocusAt = SystemClock.uptimeMillis();
        stepFocus();
    }

    @Override
    public void onFocusReset() {
        CamState.focalNorm = 0.75f;
        if (CamState.focusMode == 3) {
            stepFocus();
        } else if (engine != null) {
            engine.applyManualFocus();
        }
        hud.flashFocusRing();
        hud.invalidate();
    }

    @Override
    public void onChevron() {
        boolean open = !isPanelOpen;
        isPanelOpen = open;
        hud.setPanelOpen(open);
    }

    private boolean isPanelOpen = true;

    @Override
    public void onTapToFocus(float x, float y) {
        if (engine == null || (CamState.focusMode != 1 && CamState.focusMode != 2)) {
            return;
        }
        if (!CamState.afCapable) {
            toast(CamState.lensFacing == 1 ? "前摄为固定焦距，请切换后摄对焦" : "当前摄像头不支持自动对焦");
            return;
        }
        engine.focusAt(x, y);
    }

    // ------------------------------------------------------------------ keys

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (CamState.videoMode) {
                toggleRecording();
            } else {
                shoot();
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    // --------------------------------------------------------------- sensors

    @Override
    protected void onStart() {
        super.onStart();
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START);
    }

    @Override
    protected void onStop() {
        // keep the clip: stop and finalize instead of leaving a pending file
        if (CamState.recording && engine != null) {
            engine.stopRecording();
        }
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME);
        goImmersive();
    }

    @Override
    protected void onPause() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY);
        super.onDestroy();
        if (engine != null) {
            engine.release();
        }
        handler.removeCallbacksAndMessages(null);
        if (sfx != null) {
            sfx.release();
            sfx = null;
        }
    }
}
