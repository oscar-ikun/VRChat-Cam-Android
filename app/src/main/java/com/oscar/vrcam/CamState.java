package com.oscar.vrcam;

/** Survives configuration changes (rotation lock toggle) without a bundle. */
final class CamState {
    /** Master switch for the system toast popups; off = silent UI. */
    static boolean toastOn = false;


    static final int[] RATIOS = {0, 1};          // 0 = 4:3, 1 = 16:9
    static final String[] RATIO_NAMES = {"4:3", "16:9"};

    static final String[] FILTER_NAMES = {"无", "黑白", "暖调", "冷调", "胶片"};
    static final int FILTER_COUNT = 5;
    static int lutIdx = -1;              // >= 0 selects an imported LUT instead
    static float lutStrength = 1f;       // 0..1 blend with the untouched photo

    static final String[] FOCUS_NAMES = {"关闭", "全自动", "半自动", "手动"};
    static final String[] RES_NAMES = {"HD", "FHD", "QHD", "4K", "8K", "16K"};
    static final String[] RES_SUB = {"720p", "1080p", "1440p", "2160p", "4320p", "8640p"};
    // long edge; the short edge follows the current aspect ratio
    static final int[] RES_LONG = {1280, 1920, 2560, 3840, 7680, 15360};

    /** Capture size for a preset, following the 4:3 / 16:9 switch. */
    static int[] resSize(int idx) {
        int i = Math.max(0, Math.min(RES_LONG.length - 1, idx));
        int l = RES_LONG[i];
        return ratioIdx == 0 ? new int[]{l, l * 3 / 4} : new int[]{l, l * 9 / 16};
    }
    static final String[] GUIDE_NAMES = {"关", "网格"};

    static int lensFacing = 0;      // 0 = back, 1 = front (default back)
    static float expNorm = 0.5f;    // 0..1 across exposure compensation range
    // zoom slider: value 1/3 = main camera (1.0x); the bottom third below it is
    // reserved for the ultra-wide lens (0.6x..1.0x) on the back camera
    static final float ZOOM_BASE = 1f / 3f;
    static float zoomNorm = ZOOM_BASE;  // 0..1, ZOOM_BASE = main lens
    static int timer = 0;           // 0 / 3 / 5 / 10 seconds
    static boolean videoMode = false;   // false = 单张, true = 视频录制
    static boolean recording = false;
    static boolean audioGranted = false;
    static boolean fillPreview = true;
    static int aux = 0;             // 0 off, 1 grid
    static int focusMode = 1;       // 0 关闭, 1 全自动, 2 半自动, 3 手动
    static boolean showFocusUI = true;
    // manual focus slider, 0 = nearest (max diopters) .. 1 = infinity (0 dpt)
    static float focalNorm = 0.75f;

    /** Diopters for the current slider position. 0 dpt means infinity. */
    static float diopters() {
        float n = Math.max(0f, Math.min(1f, focalNorm));
        return (1f - n) * Math.max(0f, maxDiopter);
    }
    static int filterIdx = 0;
    static int ratioIdx = 1;
    static int flash = 0;           // 0 off, 1 on, 2 auto
    static int captureRes = 1;      // 0 HD, 1 FHD, 2 QHD, 3 4K

    // cached from camera characteristics after bind
    static float maxDiopter = 0f;
    static float apertureVal = 0f;
    static String afModes = "";
    static boolean afCapable = false;
    static boolean manualFocusCapable = false;

    private CamState() {
    }

    static void cycleTimer() {
        if (timer == 0) timer = 3;
        else if (timer == 3) timer = 5;
        else if (timer == 5) timer = 10;
        else timer = 0;
    }

    static void cycleAux() {
        aux = (aux + 1) % 2;
    }

    static void cycleFilter() {
        lutIdx = -1;
        filterIdx = (filterIdx + 1) % FILTER_COUNT;
    }

    static boolean hasFilter() {
        return lutIdx >= 0 || filterIdx > 0;
    }

    static String filterLabel() {
        if (lutIdx >= 0) {
            String n = LutStore.name(lutIdx);
            return n.length() > 8 ? n.substring(0, 8) : n;
        }
        return FILTER_NAMES[filterIdx];
    }

    // ------------------------------------------------------------- exposure

    /** Shutter presets. Index 0 keeps AE on; the rest force a fixed exposure. */
    static final String[] SHUTTER_NAMES = {"自动", "1/60", "1/15", "1/4", "1/2", "1s"};
    static final float[] SHUTTER_SECS = {0f, 1f / 60f, 1f / 15f, 1f / 4f, 1f / 2f, 1f};
    static int shutterIdx = 0;
    static boolean nightMode = false;

    // cached from camera characteristics after bind
    static long expMinNs = 0L;
    static long expMaxNs = 0L;
    static int isoMin = 0;
    static int isoMax = 0;

    /** True when AE has to be turned off and exposure/ISO are set by hand. */
    static boolean manualExposure() {
        return shutterIdx > 0 || nightMode;
    }

    /** Exposure time in ns for the current preset (night uses 1/5 s at auto). */
    static long exposureNs() {
        float secs = shutterIdx > 0 ? SHUTTER_SECS[shutterIdx] : 0.2f;
        long ns = (long) (secs * 1_000_000_000L);
        long lo = expMinNs > 0 ? expMinNs : 1_000_000L;
        long hi = expMaxNs > 0 ? expMaxNs : 1_000_000_000L;
        return Math.max(lo, Math.min(hi, ns));
    }

    /** Sensitivity paired with the exposure above; night pushes it to the top. */
    static int exposureIso() {
        int v;
        if (nightMode) {
            v = isoMax > 0 ? Math.min(isoMax, 3200) : 3200;
        } else {
            v = exposureNs() <= 33_000_000L ? 400 : 200;
        }
        int lo = isoMin > 0 ? isoMin : 50;
        int hi = isoMax > 0 ? isoMax : 3200;
        return Math.max(lo, Math.min(hi, v));
    }

    static String shutterLabel() {
        return SHUTTER_NAMES[Math.max(0, Math.min(SHUTTER_NAMES.length - 1, shutterIdx))];
    }
}