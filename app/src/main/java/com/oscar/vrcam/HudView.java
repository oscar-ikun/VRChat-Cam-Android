package com.oscar.vrcam;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.Locale;

/**
 * The whole camera HUD, drawn on one canvas: rounded viewfinder frame, three
 * corner buttons, E/Z sliders, status column, chevron, and the two-level
 * paged menu from the reference camera skin (category row + expanding
 * sub-option row), plus the manual-focus side panels.
 */
class HudView extends View {

    interface Listener {
        void onClose();

        void onOrientation();

        void onOrientationAuto();

        void onFlip();

        void onShutter();

        void onReset();

        void onSlider(int which, float norm);

        void onInfoRow(int row, int hitId);

        void onQuickTile(int idx);

        void onFocusMode(int mode);

        void onToggleShowFocus();

        void onSelectRes(int i);

        void onSelectFilter(int i);

        void onLut();

        void onSelectGuide(int i);

        void onToggleNight();

        void onSelectShutter(int i);

        void onSettings();

        void onFocal(float norm);

        void onFocalSettled();

        void onFocusReset();

        void onChevron();

        void onTapToFocus(float x, float y);
    }

    interface FrameListener {
        void onFinderFrameChanged(RectF rect, float radius);
    }

    private static final int H_NONE = 0;
    private static final int H_CLOSE = 1;
    private static final int H_ORIENT = 2;
    private static final int H_FLIP = 3;
    private static final int H_RESET = 4;
    private static final int H_CHEVRON = 5;
    private static final int H_PLUS_E = 6;
    private static final int H_MINUS_E = 7;
    private static final int H_PLUS_Z = 8;
    private static final int H_MINUS_Z = 9;
    private static final int H_SLIDER_E = 10;
    private static final int H_SLIDER_Z = 11;
    private static final int H_ARROW_L = 12;
    private static final int H_ARROW_R = 13;
    private static final int H_FOCAL = 14;
    private static final int H_FRESET = 15;
    private static final int H_ROW_BASE = 20;       // 20..23 info rows
    private static final int H_CAT_BASE = 30;       // 30..35 category tiles
    private static final int H_SUB_BASE = 40;       // 40..45 sub-row items

    private static final int COL_BTN = 0x99000000;
    private static final int COL_BTN_DOWN = 0xB8000000;
    private static final int COL_BTN_STROKE = 0x30FFFFFF;
    private static final int COL_CORNER = 0x80000000;
    private static final int COL_CORNER_DOWN = 0xA6000000;
    private static final int COL_CORNER_STROKE = 0x1FFFFFFF;
    private static final int COL_TEAL = 0xCC0F3A33;
    private static final int COL_TEAL_STROKE = 0xCC3FC2AA;
    private static final int COL_TRACK = 0x73000000;
    private static final int COL_HANDLE_ON = 0xFFFFFFFF;
    private static final int COL_HANDLE_OFF = 0xB3FFFFFF;
    private static final int COL_SELECTED_FILL = 0xE6000000;
    private static final int COL_WHITE_BORDER = 0xFFFFFFFF;
    private static final int COL_TEAL_SOLID = 0xFF2FC6A3;
    private static final int COL_RED_SOLID = 0xFFD9484F;

    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSmall = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();

    private final ArrayList<int[]> hitIds = new ArrayList<>();
    private final ArrayList<RectF> hitRects = new ArrayList<>();

    private Listener listener;
    private float density;

    private int pressedId = H_NONE;
    private int draggingSlider = -1;
    private boolean draggingFocal = false;
    private boolean panelOpen = true;
    private int activeSlider = 0;
    private FrameListener frameListener;
    private final RectF lastSentFrame = new RectF();
    private float lastSentRadius = -1f;

    private float focusX = -1, focusY = -1;
    private long focusAt = 0;
    private long ringFlashAt = 0;

    private int countdown = -1;

    // menu state
    private int menuPage = 0;       // 0 main, 1 tools
    private int activeSub = 0;      // 0 none, 1 focus, 2 res, 3 filter, 4 guide
    private float subAmt = 0f;
    private android.animation.ValueAnimator subAnim;

    // layout
    private final RectF frame = new RectF();
    private final RectF frameClosed = new RectF();
    private final RectF frameOpen = new RectF();
    private float openAmt = 1f;
    private android.animation.ValueAnimator panelAnim;
    private final RectF[] corner = {new RectF(), new RectF(), new RectF()};
    private final RectF[] catRects = new RectF[6];
    private final RectF[] subRects = new RectF[6];
    private final RectF resetBtn = new RectF();
    private final RectF chevron = new RectF();
    private final RectF eTrack = new RectF();
    private final RectF zTrack = new RectF();
    private final RectF[] plusE = {new RectF()};
    private final RectF[] minusE = {new RectF()};
    private final RectF[] plusZ = {new RectF()};
    private final RectF[] minusZ = {new RectF()};
    private final RectF[] rows = {new RectF(), new RectF(), new RectF(), new RectF()};
    private final RectF focalPanel = new RectF();
    private final RectF aperturePanel = new RectF();
    private final RectF focalReset = new RectF();

    private float bezelRadius;
    private float flashAmt;          // 0..1, white blink inside the finder
    private long flashAt;
    private static final long FLASH_MS = 240L;
    private boolean landscape = true;
    private float tileH;

    private static final String[] CAT0 = {"拍摄照片", "倒计时", "拍照模式", "跟随方式", "辅助功能", "对焦"};
    private static final int[] ICON0 = {Glyphs.CAMERA, Glyphs.TIMER, Glyphs.APERTURE, Glyphs.GLOBE, Glyphs.MOVE, Glyphs.FOCUS};
    private static final String[] CAT1 = {"分辨率", "滤镜", "参考线", "夜景", "曝光", "设置"};
    private static final int[] ICON1 = {Glyphs.RES, Glyphs.FILTER, Glyphs.GRID,
            Glyphs.MOON, Glyphs.SHUTTER_SPEED, Glyphs.GEAR};
    private static final String[] FOCUS_LETTERS = {"X", "A", "SA", "M"};

    HudView(Context c) {
        super(c);
        density = getResources().getDisplayMetrics().density;
        for (int i = 0; i < 6; i++) {
            catRects[i] = new RectF();
            subRects[i] = new RectF();
        }
        pStroke.setStyle(Paint.Style.STROKE);
        pText.setTextAlign(Paint.Align.LEFT);
        pText.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        pSmall.setTextAlign(Paint.Align.CENTER);
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setFrameListener(FrameListener l) {
        frameListener = l;
        lastSentRadius = -1f;
        if (!frame.isEmpty()) {
            dispatchFrame();
        }
    }

    void setCountdown(int v) {
        countdown = v;
        invalidate();
    }

    void setPanelOpen(boolean open) {
        panelOpen = open;
        if (panelAnim != null) {
            panelAnim.cancel();
        }
        panelAnim = android.animation.ValueAnimator.ofFloat(openAmt, open ? 1f : 0f);
        panelAnim.setDuration(200);
        panelAnim.setInterpolator(new DecelerateInterpolator());
        panelAnim.addUpdateListener(a -> {
            openAmt = (float) a.getAnimatedValue();
            invalidate();
        });
        panelAnim.start();
    }

    void flashFocusRing() {
        ringFlashAt = System.currentTimeMillis();
        invalidate();
    }

    /** Open the focus submenu from outside (status row tap). */
    void openFocusSubmenu() {
        menuPage = 0;
        setSub(1);
    }

    void openFilterSubmenu() {
        menuPage = 0;
        setSub(3);
    }

    private void setSub(int sub) {
        if (activeSub == sub) {
            return;
        }
        activeSub = sub;
        if (subAnim != null) {
            subAnim.cancel();
        }
        subAnim = android.animation.ValueAnimator.ofFloat(subAmt, sub != 0 ? 1f : 0f);
        subAnim.setDuration(180);
        subAnim.setInterpolator(new DecelerateInterpolator());
        subAnim.addUpdateListener(a -> {
            subAmt = (float) a.getAnimatedValue();
            invalidate();
        });
        subAnim.start();
        invalidate();
    }

    void showFocusRing(float x, float y) {
        focusX = x;
        focusY = y;
        focusAt = System.currentTimeMillis();
        postInvalidateOnAnimation();
    }

    private float dp(float v) {
        return v * density;
    }

    // ---------------------------------------------------------------- layout

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        computeLayout();
    }

    private int subCount() {
        switch (activeSub) {
            case 1:
                return 5;
            case 2:
                return 6;
            case 3:
                return 6;
            case 4:
                return 2;
            case 5:
                return 6;
            default:
                return 0;
        }
    }

    private void computeLayout() {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        landscape = w > h;

        float gap = dp(5);
        bottomPad = dp(50);
        tileH = dp(44);
        float tileW = tileH;    // square cards

        float subLift = (tileH + gap) * subAmt;
        float catBottom = h - bottomPad - subLift;
        float catTop = catBottom - tileH;
        float subTop = h - bottomPad - tileH;
        float subBottom = h - bottomPad;

        // category tiles: square, centred
        int cn = 6;
        float crowW = cn * tileW + gap * (cn - 1);
        float cx0 = (w - crowW) / 2f;
        for (int i = 0; i < 6; i++) {
            if (i < cn) {
                float x = cx0 + i * (tileW + gap);
                catRects[i].set(x, catTop, x + tileW, catBottom);
            } else {
                catRects[i].setEmpty();
            }
        }

        // sub-row tiles: also square, centred
        int sn = subCount();
        for (int i = 0; i < 6; i++) {
            if (i >= sn) {
                subRects[i].setEmpty();
            }
        }
        if (sn > 0) {
            float srowW = sn * tileW + gap * (sn - 1);
            float sx0 = (w - srowW) / 2f;
            for (int i = 0; i < sn; i++) {
                float x = sx0 + i * (tileW + gap);
                subRects[i].set(x, subTop, x + tileW, subBottom);
            }
        }

        // viewfinder frame: the open state matches the Android VRChat camera
        // (compact, vertically centred); closing the control bar expands it.
        float reserve = CamState.focusMode == 3 ? dp(74) : 0f;
        computeFrame(frameClosed, dp(6), h - dp(6), reserve);
        computeFrame(frameOpen, dp(101), catTop - dp(6), reserve);
        float t = openAmt;
        frame.set(frameClosed.left + (frameOpen.left - frameClosed.left) * t,
                frameClosed.top + (frameOpen.top - frameClosed.top) * t,
                frameClosed.right + (frameOpen.right - frameClosed.right) * t,
                frameClosed.bottom + (frameOpen.bottom - frameClosed.bottom) * t);

        float fx0 = frame.left, fy0 = frame.top, fx1 = frame.right, fy1 = frame.bottom;

        bezelRadius = dp(18);
        dispatchFrame();

        // corner buttons (top-left, inside the frame)
        float cs = dp(26);
        float cm = dp(2.5f);
        float sx = fx0 + dp(7), sy = fy0 + dp(8);
        for (int i = 0; i < 3; i++) {
            corner[i].set(sx + i * (cs + cm), sy, sx + i * (cs + cm) + cs, sy + cs);
        }

        // slider columns (right edge, inside the frame) — thin tracks
        float trackW = dp(6);
        float colGap = dp(11);
        float zCx = fx1 - dp(17);
        float eCx = zCx - trackW - colGap;
        float trackTop = fy0 + dp(43.5f);
        float trackBottom = fy1 - dp(14);
        eTrack.set(eCx - trackW / 2f, trackTop, eCx + trackW / 2f, trackBottom);
        zTrack.set(zCx - trackW / 2f, trackTop, zCx + trackW / 2f, trackBottom);

        float pc = dp(6);
        float pOff = dp(7);
        plusE[0].set(eCx - pc, trackTop - pOff - pc, eCx + pc, trackTop - pOff + pc);
        minusE[0].set(eCx - pc, trackBottom + dp(8) - pc, eCx + pc, trackBottom + dp(8) + pc);
        plusZ[0].set(zCx - pc, trackTop - pOff - pc, zCx + pc, trackTop - pOff + pc);
        minusZ[0].set(zCx - pc, trackBottom + dp(8) - pc, zCx + pc, trackBottom + dp(8) + pc);

        float rs = dp(16);
        resetBtn.set(eCx - trackW / 2f - dp(4) - rs, frame.centerY() - rs / 2f,
                eCx - trackW / 2f - dp(4), frame.centerY() + rs / 2f);

        // chevron tab sits on the inner bottom edge of the frame
        float chW = dp(58), chH = dp(14);
        float chBottom = fy1 - dp(2.2f);
        chevron.set(w / 2f - chW / 2f, chBottom - chH, w / 2f + chW / 2f, chBottom);

        // status rows (bottom-left, inside the frame)
        float rowH = dp(16);
        float rowBottom = fy1 - dp(5);
        float rowLeft = fx0 + dp(9);
        for (int i = 3; i >= 0; i--) {
            float top = rowBottom - (4 - i) * rowH;
            rows[i].set(rowLeft, top, rowLeft + dp(130), top + rowH);
        }

        // manual-focus side panels, hugging the right edge of the frame
        if (CamState.focusMode == 3) {
            float pw = dp(28), pg = dp(6);
            float left = fx1 + dp(10);
            focalPanel.set(left, fy0, left + pw, fy1 - dp(42));
            aperturePanel.set(focalPanel.right + pg, fy0, focalPanel.right + pg + pw, fy1 - dp(42));
            focalReset.set(focalPanel.left, fy1 - dp(32), aperturePanel.right, fy1);
        } else {
            focalPanel.setEmpty();
            aperturePanel.setEmpty();
            focalReset.setEmpty();
        }
    }

    private float bottomPad;

    /** Fit a frame of the capture aspect ratio inside [top, bottom], centred in the area left of the reserve. */
    private void computeFrame(RectF out, float top, float bottom, float reserve) {
        float aspect = CamState.ratioIdx == 0 ? 4f / 3f : 16f / 9f;
        float availW = getWidth() - dp(12) - reserve;
        float maxH = bottom - top;
        float fw = Math.min(availW, maxH * aspect);
        float fh = fw / aspect;
        float cx = dp(6) + availW / 2f;
        float fy0 = top + (maxH - fh) / 2f;
        out.set(cx - fw / 2f, fy0, cx + fw / 2f, fy0 + fh);
    }

    private void dispatchFrame() {
        if (frameListener == null) {
            return;
        }
        if (lastSentRadius == bezelRadius && lastSentFrame.equals(frame)) {
            return;
        }
        lastSentFrame.set(frame);
        lastSentRadius = bezelRadius;
        frameListener.onFinderFrameChanged(new RectF(frame), bezelRadius);
    }

    // ------------------------------------------------------------------ draw

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        hitIds.clear();
        hitRects.clear();

        float w = getWidth(), h = getHeight();
        if (w == 0) {
            return;
        }

        computeLayout();

        drawOverlays(canvas);
        drawBezel(canvas);

        // corner buttons
        int[] cornerIcons = {Glyphs.X, Glyphs.ORIENT, Glyphs.FLIP};
        int[] cornerIds = {H_CLOSE, H_ORIENT, H_FLIP};
        for (int i = 0; i < 3; i++) {
            drawSquareButton(canvas, corner[i], cornerIds[i], cornerIcons[i]);
        }

        drawSliders(canvas);
        drawReset(canvas);
        drawInfoRows(canvas);
        drawManualPanels(canvas);

        if (openAmt > 0.001f) {
            if (openAmt < 0.999f) {
                int save = canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(),
                        (int) (255 * openAmt));
                drawMenu(canvas);
                canvas.restoreToCount(save);
            } else {
                drawMenu(canvas);
            }
        }

        drawChevron(canvas);
        drawFocusRing(canvas);
        drawCountdown(canvas);
        drawFlash(canvas);
    }

    /** White blink inside the finder, fired the moment the shutter goes off. */
    void flashViewfinder() {
        flashAt = android.os.SystemClock.uptimeMillis();
        flashAmt = 1f;
        postInvalidateOnAnimation();
    }

    private void drawFlash(Canvas canvas) {
        if (flashAmt <= 0f) {
            return;
        }
        float t = (android.os.SystemClock.uptimeMillis() - flashAt) / (float) FLASH_MS;
        if (t >= 1f) {
            flashAmt = 0f;
            return;
        }
        // full white on the first frames, then a fast falloff like a real flash
        float a = 1f - t;
        float alpha = Math.min(1f, a * a * 1.6f);
        float inset = dp(2.2f);
        RectF in = new RectF(frame.left + inset, frame.top + inset,
                frame.right - inset, frame.bottom - inset);
        pFill.setStyle(Paint.Style.FILL);
        pFill.setColor(Color.WHITE);
        pFill.setAlpha(Math.round(255 * alpha));
        canvas.drawRoundRect(in, bezelRadius - inset, bezelRadius - inset, pFill);
        pFill.setAlpha(255);
        postInvalidateOnAnimation();
    }

    private void drawBezel(Canvas canvas) {
        // thick black rounded frame; the area outside stays transparent so the
        // full-screen wide preview shows through there
        pStroke.setColor(Color.BLACK);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(dp(4.5f));
        canvas.drawRoundRect(frame, bezelRadius, bezelRadius, pStroke);
    }

    private void drawOverlays(Canvas canvas) {
        RectF in = new RectF(frame);
        if (CamState.aux == 0) {
            return;
        }
        canvas.save();
        canvas.clipRect(in);

        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(dp(0.8f));
        pStroke.setColor(0x40FFFFFF);
        for (int i = 1; i <= 2; i++) {
            float x = in.left + in.width() * i / 3f;
            float y = in.top + in.height() * i / 3f;
            canvas.drawLine(x, in.top, x, in.bottom, pStroke);
            canvas.drawLine(in.left, y, in.right, y, pStroke);
        }

        canvas.restore();
    }

    private void drawSquareButton(Canvas canvas, RectF r, int id, int icon) {
        boolean down = pressedId == id;
        float rad = dp(5.5f);
        pFill.setColor(down ? COL_CORNER_DOWN : COL_CORNER);
        pFill.setStyle(Paint.Style.FILL);
        canvas.drawRoundRect(r, rad, rad, pFill);
        pStroke.setColor(COL_CORNER_STROKE);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(dp(1));
        canvas.drawRoundRect(r, rad, rad, pStroke);

        pFill.setColor(0xFFFFFFFF);
        Glyphs.draw(canvas, icon, r.centerX(), r.centerY(), r.width() * 0.5f, pFill);
        addHit(id, r);
    }

    private void drawSliders(Canvas canvas) {
        drawColumn(canvas, eTrack, plusE[0], minusE[0], H_SLIDER_E, H_PLUS_E, H_MINUS_E,
                0, CamState.expNorm, "E", activeSlider == 0);
        drawColumn(canvas, zTrack, plusZ[0], minusZ[0], H_SLIDER_Z, H_PLUS_Z, H_MINUS_Z,
                1, CamState.zoomNorm, "Z", activeSlider == 1);
    }

    private void drawColumn(Canvas canvas, RectF track, RectF plus, RectF minus,
                            int idTrack, int idPlus, int idMinus,
                            int which, float norm, String letter, boolean active) {
        pText.setColor(active ? 0xFFFFFFFF : 0xB3FFFFFF);
        pText.setTextSize(dp(9.5f));
        pText.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        pText.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(letter, track.centerX(), plus.top - dp(3.5f), pText);

        drawRoundButton(canvas, plus, idPlus, Glyphs.PLUS);
        drawRoundButton(canvas, minus, idMinus, Glyphs.MINUS);

        float radius = track.width() / 2f;
        pFill.setStyle(Paint.Style.FILL);
        pFill.setColor(COL_TRACK);
        canvas.drawRoundRect(track, radius, radius, pFill);

        float travel = track.height();
        float mark = track.bottom - travel * norm;
        // VRChat fills the bright bar from the bottom up to the value
        RectF fill = new RectF(track.left, Math.min(track.bottom, mark), track.right, track.bottom);
        if (fill.height() > dp(2)) {
            pFill.setColor(active ? COL_HANDLE_ON : COL_HANDLE_OFF);
            // flat top, rounded bottom; no handle or cap follows the value
            Path fp = new Path();
            fp.addRoundRect(fill, new float[]{0, 0, 0, 0, radius, radius, radius, radius},
                    Path.Direction.CW);
            canvas.drawPath(fp, pFill);
        }

        addHit(idTrack, new RectF(track.left - dp(5), track.top, track.right + dp(5), track.bottom));
    }

    private void drawRoundButton(Canvas canvas, RectF r, int id, int icon) {
        boolean down = pressedId == id;
        pFill.setStyle(Paint.Style.FILL);
        pFill.setColor(down ? 0xB3000000 : 0x80000000);
        canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2f, pFill);
        pFill.setColor(0xFFFFFFFF);
        Glyphs.draw(canvas, icon, r.centerX(), r.centerY(), r.width() * 0.56f, pFill);
        RectF hit = new RectF(r);
        hit.inset(-dp(5), -dp(5));
        addHit(id, hit);
    }

    private void drawReset(Canvas canvas) {
        boolean down = pressedId == H_RESET;
        pFill.setStyle(Paint.Style.FILL);
        pFill.setColor(down ? 0xB3000000 : 0x80000000);
        canvas.drawCircle(resetBtn.centerX(), resetBtn.centerY(), resetBtn.width() / 2f, pFill);
        pFill.setColor(0xFFFFFFFF);
        Glyphs.draw(canvas, Glyphs.RESET, resetBtn.centerX(), resetBtn.centerY(), resetBtn.width() * 0.64f, pFill);
        addHit(H_RESET, resetBtn);
    }

    private void drawInfoRows(Canvas canvas) {
        if (openAmt < 0.5f) {
            return;
        }
        String[] text = infoText();
        int[] icons = {Glyphs.CAMERA, Glyphs.GRID, Glyphs.FOCUS, Glyphs.FILTER};
        for (int i = 0; i < 4; i++) {
            RectF r = rows[i];
            pFill.setColor(0xFFFFFFFF);
            Glyphs.draw(canvas, icons[i], r.left + dp(7), r.centerY(), dp(11), pFill);
            pText.setColor(0xFFFFFFFF);
            pText.setTextSize(dp(10.5f));
            pText.setTextAlign(Paint.Align.LEFT);
            pText.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            Paint.FontMetrics fm = pText.getFontMetrics();
            canvas.drawText(text[i], r.left + dp(18), r.centerY() - (fm.ascent + fm.descent) / 2f, pText);
            addHit(H_ROW_BASE + i, r);
        }
    }

    // ------------------------------------------------------- manual focus UI

    private void drawManualPanels(Canvas canvas) {
        if (CamState.focusMode != 3) {
            return;
        }
        boolean adjustable = CamState.maxDiopter > 0f;
        float dpt = CamState.diopters();
        String fv = adjustable ? (dpt < 0.05f ? "∞" : String.format(Locale.US, "%.1f", dpt)) : "∞";
        drawParamPanel(canvas, focalPanel, "焦距", fv, adjustable ? CamState.focalNorm : 0f, adjustable);
        float av = CamState.apertureVal > 0f ? CamState.apertureVal : 0f;
        String avs = av > 0f ? String.format(Locale.US, "%.1f", av) : "15.0";
        float aNorm = av > 0f ? Math.min(0.92f, Math.max(0.18f, (av - 1.0f) / 2.0f)) : 0.65f;
        drawParamPanel(canvas, aperturePanel, "光圈", avs, aNorm, false);

        // reset pill under both panels
        boolean down = pressedId == H_FRESET;
        pFill.setStyle(Paint.Style.FILL);
        pFill.setColor(down ? COL_BTN_DOWN : 0xB8000000);
        canvas.drawRoundRect(focalReset, dp(12), dp(12), pFill);
        pFill.setColor(0xFFFFFFFF);
        Glyphs.draw(canvas, Glyphs.RESET, focalReset.centerX(), focalReset.centerY(), dp(20), pFill);
        addHit(H_FRESET, focalReset);
    }

    private void drawParamPanel(Canvas canvas, RectF r, String label, String value, float norm, boolean interactive) {
        float rad = dp(13);
        pFill.setStyle(Paint.Style.FILL);
        pFill.setColor(0xB8000000);
        canvas.drawRoundRect(r, rad, rad, pFill);

        // teal fill from the bottom up to the mark (clipped to the rounded panel)
        float mark = r.bottom - r.height() * Math.max(0f, Math.min(1f, norm));
        canvas.save();
        clipPath.reset();
        clipPath.addRoundRect(r, rad, rad, Path.Direction.CW);
        canvas.clipPath(clipPath);
        pFill.setColor(COL_TEAL_SOLID);
        canvas.drawRect(r.left, mark, r.right, r.bottom, pFill);
        canvas.restore();

        // vertical two-character label near the top
        pText.setColor(0xFFFFFFFF);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pText.setTextSize(dp(13f));
        float step = dp(17f);
        float ly = r.top + dp(22f);
        for (int i = 0; i < label.length(); i++) {
            canvas.drawText(label, i, i + 1, r.centerX(), ly, pText);
            ly += step;
        }

        // numeric value at the bottom
        pText.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        pText.setTextSize(dp(12f));
        Paint.FontMetrics fm = pText.getFontMetrics();
        canvas.drawText(value, r.centerX(), r.bottom - dp(12) - (fm.ascent + fm.descent) / 2f, pText);

        if (interactive) {
            addHit(H_FOCAL, r);
        }
    }

    // ------------------------------------------------------------------ menu

    private void drawMenu(Canvas canvas) {
        drawCategoryRow(canvas);
        drawPageArrows(canvas);
        if (activeSub != 0) {
            if (subAmt < 0.999f) {
                int save = canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(),
                        (int) (255 * subAmt));
                drawSubRow(canvas);
                canvas.restoreToCount(save);
            } else {
                drawSubRow(canvas);
            }
        }
    }

    private void drawCategoryRow(Canvas canvas) {
        if (menuPage == 0) {
            String[] names = CAT0;
            int[] icons = ICON0;
            boolean[] hot = {
                    CamState.videoMode || CamState.recording,
                    CamState.timer > 0,
                    CamState.videoMode,
                    !CamState.fillPreview,
                    CamState.aux > 0,
                    false
            };
            for (int i = 0; i < 6; i++) {
                RectF r = catRects[i];
                int id = H_CAT_BASE + i;
                boolean down = pressedId == id;
                boolean activeSubTile = (i == 5 && activeSub == 1);
                if (activeSubTile) {
                    drawActiveSubTile(canvas, r, names[i], icons[i], down);
                } else {
                    String nm = i == 0 ? shutterLabel() : names[i];
                    drawNormalTile(canvas, r, nm, icons[i], hot[i], down);
                    String st = i == 0 ? (CamState.recording ? "REC" : (CamState.videoMode ? "视频" : ""))
                            : i == 1 ? (CamState.timer > 0 ? CamState.timer + "秒" : "关")
                            : i == 2 ? (CamState.videoMode ? "视频" : "单张")
                            : i == 3 ? (CamState.fillPreview ? "铺满" : "完整")
                            : i == 4 ? (CamState.aux == 0 ? "关" : "网格")
                            : "";
                    if (!st.isEmpty()) {
                        drawTileState(canvas, r, st, hot[i]);
                    }
                }
                addHit(id, r);
            }
        } else {
            String[] names = CAT1;
            int[] icons = ICON1;
            boolean[] hot = {CamState.captureRes != 1, CamState.hasFilter(), CamState.aux > 0,
                    CamState.nightMode, CamState.shutterIdx > 0, ShotMeta.frame};
            int[] subs = {2, 3, 4, -1, 5, -1};
            for (int i = 0; i < 6; i++) {
                RectF r = catRects[i];
                int id = H_CAT_BASE + i;
                boolean down = pressedId == id;
                boolean activeSubTile = subs[i] > 0 && activeSub == subs[i];
                if (activeSubTile) {
                    drawActiveSubTile(canvas, r, names[i], icons[i], down);
                } else {
                    drawNormalTile(canvas, r, names[i], icons[i], hot[i], down);
                    String st = i == 0 ? CamState.RES_NAMES[CamState.captureRes]
                            : i == 1 ? CamState.filterLabel()
                            : i == 2 ? CamState.GUIDE_NAMES[CamState.aux]
                            : i == 3 ? (CamState.nightMode ? "开" : "关")
                            : i == 4 ? CamState.shutterLabel()
                            : (ShotMeta.frame ? "相框" : "无框");
                    drawTileState(canvas, r, st, hot[i]);
                }
                addHit(id, r);
            }
        }
    }

    private void drawNormalTile(Canvas canvas, RectF r, String name, int icon, boolean hot, boolean down) {
        float rad = dp(5.5f);
        if (hot) {
            pFill.setColor(down ? 0xE014544A : COL_TEAL);
            pFill.setStyle(Paint.Style.FILL);
            canvas.drawRoundRect(r, rad, rad, pFill);
            pStroke.setColor(COL_TEAL_STROKE);
            pStroke.setStyle(Paint.Style.STROKE);
            pStroke.setStrokeWidth(dp(1.1f));
            canvas.drawRoundRect(r, rad, rad, pStroke);
        } else {
            pFill.setColor(down ? COL_BTN_DOWN : COL_BTN);
            pFill.setStyle(Paint.Style.FILL);
            canvas.drawRoundRect(r, rad, rad, pFill);
            pStroke.setColor(COL_BTN_STROKE);
            pStroke.setStyle(Paint.Style.STROKE);
            pStroke.setStrokeWidth(dp(0.9f));
            canvas.drawRoundRect(r, rad, rad, pStroke);
        }
        float iconCy = r.top + r.height() * 0.35f;
        pFill.setColor(0xFFFFFFFF);
        Glyphs.draw(canvas, icon, r.centerX(), iconCy, dp(17), pFill);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setColor(0xFFFFFFFF);
        pText.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        drawFitText(canvas, name, r.centerX(), r.bottom - dp(10.5f), r.width() - dp(4), 8.4f);
    }

    /** Draws text centred at cx, shrinking it if it would overflow maxW (dp). */
    private void drawFitText(Canvas canvas, String s, float cx, float baseY, float maxW, float sizeSp) {
        pText.setTextSize(dp(sizeSp));
        float w = pText.measureText(s);
        if (w > maxW && w > 0) {
            pText.setTextSize(dp(sizeSp * maxW / w));
        }
        canvas.drawText(s, cx, baseY, pText);
    }

    private void drawTileState(Canvas canvas, RectF r, String st, boolean hot) {
        pSmall.setColor(hot ? 0xFF7FE3C4 : 0xD9FFFFFF);
        pSmall.setTextAlign(Paint.Align.CENTER);
        pSmall.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        pSmall.setTextSize(dp(6.8f));
        float w = pSmall.measureText(st);
        float maxW = r.width() - dp(4);
        if (w > maxW && w > 0) {
            pSmall.setTextSize(dp(6.8f * maxW / w));
        }
        canvas.drawText(st, r.centerX(), r.bottom - dp(2.8f), pSmall);
    }

    /** Expanded category tile: teal, white border, big return arrow and the small sub icon. */
    private void drawActiveSubTile(Canvas canvas, RectF r, String name, int icon, boolean down) {
        float rad = dp(5.5f);
        pFill.setColor(down ? 0xF014544A : COL_TEAL);
        pFill.setStyle(Paint.Style.FILL);
        canvas.drawRoundRect(r, rad, rad, pFill);
        pStroke.setColor(COL_WHITE_BORDER);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(dp(1.5f));
        canvas.drawRoundRect(r, rad, rad, pStroke);

        pFill.setColor(0xFFFFFFFF);
        Glyphs.draw(canvas, Glyphs.BACK, r.centerX(), r.top + r.height() * 0.36f, dp(17), pFill);

        // keep the tile name so the expanded card still says what it is
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setColor(0xFFFFFFFF);
        pText.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        drawFitText(canvas, name, r.centerX(), r.bottom - dp(10.5f), r.width() - dp(4), 8.4f);
    }

    private void drawPageArrows(Canvas canvas) {
        if (catRects[0].isEmpty()) {
            return;
        }
        float cy = catRects[0].centerY();
        float s = dp(9);
        // one arrow per page, just outside the card row like the real camera UI
        int cn = 6;
        float lx = Math.max(dp(14), catRects[0].left - dp(26));
        float rx = Math.min(getWidth() - dp(14), catRects[cn - 1].right + dp(26));
        boolean dl = pressedId == H_ARROW_L, dr = pressedId == H_ARROW_R;

        pStroke.setColor(0xFFFFFFFF);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeCap(Paint.Cap.ROUND);
        pStroke.setStrokeJoin(Paint.Join.ROUND);
        pStroke.setStrokeWidth(dp(dl || dr ? 3.2f : 2.7f));
        if (menuPage != 0) {
            canvas.drawLine(lx + s * 0.5f, cy - s, lx - s * 0.5f, cy, pStroke);
            canvas.drawLine(lx - s * 0.5f, cy, lx + s * 0.5f, cy + s, pStroke);
            addHit(H_ARROW_L, new RectF(lx - dp(18), cy - dp(26), lx + dp(18), cy + dp(26)));
        }
        if (menuPage == 0) {
            canvas.drawLine(rx - s * 0.5f, cy - s, rx + s * 0.5f, cy, pStroke);
            canvas.drawLine(rx + s * 0.5f, cy, rx - s * 0.5f, cy + s, pStroke);
            addHit(H_ARROW_R, new RectF(rx - dp(18), cy - dp(26), rx + dp(18), cy + dp(26)));
        }
        pStroke.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawSubRow(Canvas canvas) {
        switch (activeSub) {
            case 1:
                drawFocusSub(canvas);
                break;
            case 2:
                drawResSub(canvas);
                break;
            case 3:
                drawFilterSub(canvas);
                break;
            case 4:
                drawGuideSub(canvas);
                break;
            case 5:
                drawShutterSub(canvas);
                break;
            default:
                break;
        }
    }

    private void drawSubTileBase(Canvas canvas, RectF r, boolean selected, boolean down) {
        float rad = dp(5.5f);
        if (selected) {
            pFill.setColor(COL_SELECTED_FILL);
            pFill.setStyle(Paint.Style.FILL);
            canvas.drawRoundRect(r, rad, rad, pFill);
            pStroke.setColor(COL_WHITE_BORDER);
            pStroke.setStyle(Paint.Style.STROKE);
            pStroke.setStrokeWidth(dp(1.6f));
            canvas.drawRoundRect(r, rad, rad, pStroke);
        } else {
            pFill.setColor(down ? COL_BTN_DOWN : COL_BTN);
            pFill.setStyle(Paint.Style.FILL);
            canvas.drawRoundRect(r, rad, rad, pFill);
            pStroke.setColor(COL_BTN_STROKE);
            pStroke.setStyle(Paint.Style.STROKE);
            pStroke.setStrokeWidth(dp(0.9f));
            canvas.drawRoundRect(r, rad, rad, pStroke);
        }
    }

    private void drawFocusSub(Canvas canvas) {
        String[] names = {"关闭", "全自动", "半自动", "手动", "显示"};
        for (int i = 0; i < 4; i++) {
            RectF r = subRects[i];
            boolean selected = CamState.focusMode == i;
            drawSubTileBase(canvas, r, selected, pressedId == H_SUB_BASE + i);
            pFill.setColor(0xFFFFFFFF);
            Glyphs.drawBracketLetter(canvas, r.centerX(), r.top + r.height() * 0.37f, dp(18), FOCUS_LETTERS[i], pFill);
            pText.setTextAlign(Paint.Align.CENTER);
            pText.setColor(0xFFFFFFFF);
            pText.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            drawFitText(canvas, names[i], r.centerX(), r.bottom - dp(6.5f), r.width() - dp(4), 8.4f);
            addHit(H_SUB_BASE + i, r);
        }
        // 显示 toggle: red X on the left when off, teal check on the right when on
        RectF r = subRects[4];
        drawSubTileBase(canvas, r, false, pressedId == H_SUB_BASE + 4);
        float sqW = r.width() * 0.42f;
        float sqH = r.height() * 0.48f;
        float sqTop = r.top + r.height() * 0.13f;
        float rad = dp(4.5f);
        if (CamState.showFocusUI) {
            RectF sq = new RectF(r.right - dp(4.5f) - sqW, sqTop, r.right - dp(4.5f), sqTop + sqH);
            pFill.setStyle(Paint.Style.FILL);
            pFill.setColor(COL_TEAL_SOLID);
            canvas.drawRoundRect(sq, rad, rad, pFill);
            pFill.setColor(0xFFFFFFFF);
            Glyphs.draw(canvas, Glyphs.CHECK, sq.centerX(), sq.centerY(), sq.width() * 0.72f, pFill);
        } else {
            RectF sq = new RectF(r.left + dp(4.5f), sqTop, r.left + dp(4.5f) + sqW, sqTop + sqH);
            pFill.setStyle(Paint.Style.FILL);
            pFill.setColor(COL_RED_SOLID);
            canvas.drawRoundRect(sq, rad, rad, pFill);
            pFill.setColor(0xFFFFFFFF);
            Glyphs.draw(canvas, Glyphs.X, sq.centerX(), sq.centerY(), sq.width() * 0.52f, pFill);
        }
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setColor(0xFFFFFFFF);
        pText.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        drawFitText(canvas, names[4], r.centerX(), r.bottom - dp(6.5f), r.width() - dp(4), 8.4f);
        addHit(H_SUB_BASE + 4, r);
    }

    private void drawResSub(Canvas canvas) {
        int n = Math.min(subRects.length, CamState.RES_NAMES.length);
        for (int i = n - 1; i >= 0; i--) {
            RectF r = subRects[i];
            boolean selected = CamState.captureRes == i;
            drawSubTileBase(canvas, r, selected, pressedId == H_SUB_BASE + i);
            pText.setTextAlign(Paint.Align.CENTER);
            pText.setColor(0xFFFFFFFF);
            pText.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            pText.setTextSize(dp(i >= 4 ? 10.5f : 12f));
            Paint.FontMetrics fm = pText.getFontMetrics();
            canvas.drawText(CamState.RES_NAMES[i], r.centerX(),
                    r.top + r.height() * 0.42f - (fm.ascent + fm.descent) / 2f, pText);
            pText.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            pText.setColor(0xCCFFFFFF);
            pText.setTextSize(dp(7.2f));
            Paint.FontMetrics fm2 = pText.getFontMetrics();
            canvas.drawText(CamState.RES_SUB[i], r.centerX(),
                    r.top + r.height() * 0.75f - (fm2.ascent + fm2.descent) / 2f, pText);
            addHit(H_SUB_BASE + i, r);
        }
    }

    private void drawFilterSub(Canvas canvas) {
        int[] base = {0xFF7E8B96, 0xFF808080, 0xFFB07B4F, 0xFF4F7FB0, 0xFF8A7A62, 0xFF6E6E6E};
        int[] band = {0xFFA9B6C0, 0xFFA6A6A6, 0xFFD9A46B, 0xFF7FB0D9, 0xFFC2AE8C, 0xFF9C9C9C};
        for (int i = 0; i < 6; i++) {
            RectF r = subRects[i];
            boolean lutChip = i == 5;
            boolean selected = lutChip ? (CamState.lutIdx >= 0) : (CamState.lutIdx < 0 && CamState.filterIdx == i);
            boolean down = pressedId == H_SUB_BASE + i;

            // tile background
            pFill.setStyle(Paint.Style.FILL);
            pFill.setColor(down ? COL_BTN_DOWN : COL_BTN);
            canvas.drawRoundRect(r, dp(5.5f), dp(5.5f), pFill);

            // fake preview swatch: two tone rounded block
            RectF sw = new RectF(r.left + dp(3), r.top + dp(3), r.right - dp(3), r.bottom - dp(13));
            canvas.save();
            clipPath.reset();
            clipPath.addRoundRect(sw, dp(4), dp(4), Path.Direction.CW);
            canvas.clipPath(clipPath);
            pFill.setColor(base[i]);
            canvas.drawRect(sw, pFill);
            pFill.setColor(band[i]);
            canvas.drawRect(sw.left, sw.top, sw.right, sw.top + sw.height() * 0.52f, pFill);
            pFill.setColor(base[i]);
            canvas.drawCircle(sw.centerX(), sw.centerY(), sw.height() * 0.22f, pFill);
            canvas.restore();

            pStroke.setStyle(Paint.Style.STROKE);
            if (selected) {
                pStroke.setColor(COL_WHITE_BORDER);
                pStroke.setStrokeWidth(dp(1.6f));
            } else {
                pStroke.setColor(COL_BTN_STROKE);
                pStroke.setStrokeWidth(dp(0.9f));
            }
            canvas.drawRoundRect(r, dp(5.5f), dp(5.5f), pStroke);

            pText.setTextAlign(Paint.Align.CENTER);
            pText.setColor(0xFFFFFFFF);
            pText.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            String label = lutChip
                    ? (CamState.lutIdx >= 0 ? CamState.filterLabel() : "LUT")
                    : CamState.FILTER_NAMES[i];
            drawFitText(canvas, label, r.centerX(), r.bottom - dp(4f), r.width() - dp(4), 8.0f);
            addHit(H_SUB_BASE + i, r);
        }
    }

    private void drawGuideSub(Canvas canvas) {
        for (int i = 0; i < 2; i++) {
            RectF r = subRects[i];
            boolean selected = CamState.aux == i;
            drawSubTileBase(canvas, r, selected, pressedId == H_SUB_BASE + i);
            pFill.setColor(0xFFFFFFFF);
            if (i == 0) {
                Glyphs.draw(canvas, Glyphs.X, r.centerX(), r.top + r.height() * 0.37f, dp(13), pFill);
            } else {
                Glyphs.draw(canvas, Glyphs.GRID, r.centerX(), r.top + r.height() * 0.37f, dp(14), pFill);
            }
            pText.setTextAlign(Paint.Align.CENTER);
            pText.setColor(0xFFFFFFFF);
            pText.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            drawFitText(canvas, CamState.GUIDE_NAMES[i], r.centerX(), r.bottom - dp(6.5f), r.width() - dp(4), 8.4f);
            addHit(H_SUB_BASE + i, r);
        }
    }

    private void drawShutterSub(Canvas canvas) {
        for (int i = 0; i < 6; i++) {
            RectF r = subRects[i];
            boolean selected = CamState.shutterIdx == i;
            drawSubTileBase(canvas, r, selected, pressedId == H_SUB_BASE + i);
            pText.setTextAlign(Paint.Align.CENTER);
            pText.setColor(0xFFFFFFFF);
            pText.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            pText.setTextSize(dp(12.5f));
            Paint.FontMetrics fm = pText.getFontMetrics();
            canvas.drawText(CamState.SHUTTER_NAMES[i], r.centerX(),
                    r.top + r.height() * 0.45f - (fm.ascent + fm.descent) / 2f, pText);
            pText.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            pText.setColor(0xCCFFFFFF);
            pText.setTextSize(dp(6.8f));
            boolean longShot = i >= 3;
            String sub = i == 0 ? "AE" : (longShot ? "长曝" : "快门");
            Paint.FontMetrics fm2 = pText.getFontMetrics();
            canvas.drawText(sub, r.centerX(),
                    r.top + r.height() * 0.78f - (fm2.ascent + fm2.descent) / 2f, pText);
            addHit(H_SUB_BASE + i, r);
        }
    }

    private void drawChevron(Canvas canvas) {        boolean down = pressedId == H_CHEVRON;
        // dark tab with rounded top corners, flush with the frame's bottom edge
        float rTop = dp(7);
        Path tab = new Path();
        tab.addRoundRect(chevron, new float[]{rTop, rTop, rTop, rTop, 0, 0, 0, 0}, Path.Direction.CW);
        pFill.setStyle(Paint.Style.FILL);
        pFill.setColor(down ? 0xF00E1110 : 0xD90E1110);
        canvas.drawPath(tab, pFill);

        // white chevron icon
        float cx = chevron.centerX();
        float cy = chevron.centerY() - dp(2.2f);
        float hw = dp(7.5f), hh = dp(3.6f);
        pStroke.setColor(0xFFFFFFFF);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeCap(Paint.Cap.ROUND);
        pStroke.setStrokeJoin(Paint.Join.ROUND);
        pStroke.setStrokeWidth(dp(2.0f));
        if (panelOpen) {
            canvas.drawLine(cx - hw, cy + hh, cx, cy - hh, pStroke);
            canvas.drawLine(cx, cy - hh, cx + hw, cy + hh, pStroke);
        } else {
            canvas.drawLine(cx - hw, cy - hh, cx, cy + hh, pStroke);
            canvas.drawLine(cx, cy + hh, cx + hw, cy - hh, pStroke);
        }
        pStroke.setStrokeCap(Paint.Cap.BUTT);
        addHit(H_CHEVRON, new RectF(chevron));
    }

    // -------------------------------------------------------------- focus ring

    private void drawFocusRing(Canvas canvas) {
        long now = System.currentTimeMillis();

        // transient tap ring
        if (focusX >= 0) {
            long dt = now - focusAt;
            if (dt > 900) {
                focusX = -1;
            } else {
                float t = Math.min(1f, dt / 700f);
                float eased = new DecelerateInterpolator().getInterpolation(t);
                float size = dp(78) - dp(26) * eased;
                int alpha = (int) (255 * (1f - Math.max(0f, (t - 0.55f) / 0.45f)));
                pStroke.setStyle(Paint.Style.STROKE);
                pStroke.setStrokeWidth(dp(1.6f));
                pStroke.setColor((Math.max(alpha, 0) << 24) | 0x00FFE082);
                canvas.drawCircle(focusX, focusY, size / 2f, pStroke);
                pStroke.setStrokeWidth(dp(2.4f));
                RectF box = new RectF(focusX - size / 2f, focusY - size / 2f, focusX + size / 2f, focusY + size / 2f);
                float corner = size * 0.22f;
                canvas.drawLine(box.left, box.top, box.left + corner, box.top, pStroke);
                canvas.drawLine(box.left, box.top, box.left, box.top + corner, pStroke);
                canvas.drawLine(box.right - corner, box.bottom, box.right, box.bottom, pStroke);
                canvas.drawLine(box.right, box.bottom - corner, box.right, box.bottom, pStroke);
                postInvalidateDelayed(16);
            }
        }

        // persistent reticle ring for 半自动 / 手动: flashes pure white, then settles semi-transparent
        if (CamState.showFocusUI && (CamState.focusMode == 2 || CamState.focusMode == 3)) {
            long dt = now - ringFlashAt;
            float t = Math.max(0f, Math.min(1f, dt / 900f));
            float eased = new DecelerateInterpolator().getInterpolation(t);
            int alpha = Math.round(255 - (255 - 110) * eased);
            pStroke.setStyle(Paint.Style.STROKE);
            pStroke.setStrokeWidth(dp(2.6f));
            pStroke.setColor((alpha << 24) | 0x00FFFFFF);
            canvas.drawCircle(frame.centerX(), frame.centerY(), dp(27), pStroke);
            if (t < 1f) {
                postInvalidateDelayed(16);
            }
        }
    }

    private void drawCountdown(Canvas canvas) {
        if (countdown < 0) {
            return;
        }
        float cx = frame.centerX();
        float cy = frame.centerY();
        pFill.setStyle(Paint.Style.FILL);
        pFill.setColor(0x55000000);
        canvas.drawCircle(cx, cy, dp(72), pFill);
        pText.setColor(0xFFFFFFFF);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(dp(64));
        pText.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        Paint.FontMetrics fm = pText.getFontMetrics();
        canvas.drawText(String.valueOf(countdown), cx, cy - (fm.ascent + fm.descent) / 2f, pText);
    }

    // ------------------------------------------------------------ hit testing

    private void addHit(int id, RectF r) {
        hitIds.add(new int[]{id});
        hitRects.add(new RectF(r));
    }

    private int findHit(float x, float y) {
        for (int i = hitRects.size() - 1; i >= 0; i--) {
            if (hitRects.get(i).contains(x, y)) {
                return hitIds.get(i)[0];
            }
        }
        return H_NONE;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                int id = findHit(x, y);
                pressedId = id;
                if (id == H_SLIDER_E) {
                    draggingSlider = 0;
                    activeSlider = 0;
                    applySlider(0, y);
                    invalidate();
                    return true;
                }
                if (id == H_SLIDER_Z) {
                    draggingSlider = 1;
                    activeSlider = 1;
                    applySlider(1, y);
                    invalidate();
                    return true;
                }
                if (id == H_FOCAL) {
                    draggingFocal = true;
                    applyFocal(y);
                    invalidate();
                    return true;
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (draggingSlider >= 0) {
                    applySlider(draggingSlider, y);
                    return true;
                }
                if (draggingFocal) {
                    applyFocal(y);
                    return true;
                }
                int id = findHit(x, y);
                if (id != pressedId) {
                    pressedId = id;
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (draggingFocal) {
                    draggingFocal = false;
                    pressedId = H_NONE;
                    invalidate();
                    if (listener != null) {
                        listener.onFocalSettled();
                    }
                    return true;
                }
                int id = findHit(x, y);
                if (draggingSlider >= 0) {
                    draggingSlider = -1;
                    pressedId = H_NONE;
                    invalidate();
                    return true;
                }
                pressedId = H_NONE;
                invalidate();
                if (id != H_NONE) {
                    if (id == H_ORIENT && e.getEventTime() - e.getDownTime() > 450) {
                        if (listener != null) {
                            listener.onOrientationAuto();
                        }
                    } else {
                        dispatchClick(id);
                    }
                } else if (listener != null && frame.contains(x, y)) {
                    if (CamState.afCapable && (CamState.focusMode == 1 || CamState.focusMode == 2)) {
                        listener.onTapToFocus(x, y);
                        showFocusRing(x, y);
                        if (CamState.focusMode == 2) {
                            flashFocusRing();
                        }
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                draggingSlider = -1;
                draggingFocal = false;
                pressedId = H_NONE;
                invalidate();
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    private void applySlider(int which, float y) {
        RectF t = which == 0 ? eTrack : zTrack;
        float norm = (t.bottom - y) / t.height();
        norm = Math.max(0f, Math.min(1f, norm));
        if (which == 0) {
            CamState.expNorm = norm;
        } else {
            CamState.zoomNorm = norm;
        }
        invalidate();
        if (listener != null) {
            listener.onSlider(which, norm);
        }
    }

    private void applyFocal(float y) {
        if (CamState.maxDiopter <= 0f || focalPanel.isEmpty()) {
            return;
        }
        float norm = (focalPanel.bottom - dp(18) - y) / (focalPanel.height() - dp(36));
        norm = Math.max(0f, Math.min(1f, norm));
        CamState.focalNorm = norm;
        invalidate();
        if (listener != null) {
            listener.onFocal(norm);
        }
    }

    private void dispatchClick(int id) {
        if (listener == null) {
            return;
        }
        if (id >= H_CAT_BASE && id < H_CAT_BASE + 6) {
            onCategoryClick(id - H_CAT_BASE);
            return;
        }
        if (id >= H_SUB_BASE && id < H_SUB_BASE + 6) {
            onSubClick(id - H_SUB_BASE);
            return;
        }
        if (id >= H_ROW_BASE && id < H_ROW_BASE + 4) {
            listener.onInfoRow(id - H_ROW_BASE, H_ROW_BASE + (id - H_ROW_BASE));
            return;
        }
        switch (id) {
            case H_CLOSE:
                listener.onClose();
                break;
            case H_ORIENT:
                listener.onOrientation();
                break;
            case H_FLIP:
                listener.onFlip();
                break;
            case H_RESET:
                listener.onReset();
                break;
            case H_CHEVRON:
                listener.onChevron();
                break;
            case H_PLUS_E:
                nudge(0, +1);
                break;
            case H_MINUS_E:
                nudge(0, -1);
                break;
            case H_PLUS_Z:
                nudge(1, +1);
                break;
            case H_MINUS_Z:
                nudge(1, -1);
                break;
            case H_ARROW_L:
                setSub(0);
                menuPage = (menuPage + 1) % 2;
                invalidate();
                break;
            case H_ARROW_R:
                setSub(0);
                menuPage = (menuPage + 1) % 2;
                invalidate();
                break;
            case H_FRESET:
                listener.onFocusReset();
                break;
            default:
                break;
        }
    }

    private void onCategoryClick(int idx) {
        if (menuPage == 0) {
            switch (idx) {
                case 0:
                    listener.onShutter();
                    break;
                case 1:
                case 2:
                case 3:
                case 4:
                    listener.onQuickTile(idx);
                    break;
                case 5:
                    setSub(activeSub == 1 ? 0 : 1);
                    break;
                default:
                    break;
            }
        } else {
            if (idx == 3) {
                listener.onToggleNight();
                return;
            }
            if (idx == 5) {
                listener.onSettings();
                return;
            }
            int sub = idx == 0 ? 2 : idx == 1 ? 3 : idx == 2 ? 4 : 5;
            setSub(activeSub == sub ? 0 : sub);
        }
    }

    private void onSubClick(int i) {
        switch (activeSub) {
            case 1:
                if (i < 4) {
                    if (CamState.focusMode != i) {
                        listener.onFocusMode(i);
                    }
                } else {
                    listener.onToggleShowFocus();
                }
                break;
            case 2:
                listener.onSelectRes(i);
                break;
            case 3:
                if (i < 5) {
                    listener.onSelectFilter(i);
                } else {
                    listener.onLut();
                }
                break;
            case 4:
                listener.onSelectGuide(i);
                break;
            case 5:
                listener.onSelectShutter(i);
                break;
            default:
                break;
        }
    }

    private void nudge(int which, int dir) {
        float step = which == 0 ? 0.04f : 0.05f;
        if (which == 0) {
            CamState.expNorm = Math.max(0f, Math.min(1f, CamState.expNorm + dir * step));
        } else {
            CamState.zoomNorm = Math.max(0f, Math.min(1f, CamState.zoomNorm + dir * step));
        }
        activeSlider = which;
        invalidate();
        if (listener != null) {
            listener.onSlider(which, which == 0 ? CamState.expNorm : CamState.zoomNorm);
        }
    }

    // ---------------------------------------------------------------- strings

    private String shutterLabel() {
        if (!CamState.videoMode) {
            return "拍摄照片";
        }
        return CamState.recording ? "停止录制" : "开始录制";
    }

    private String[] infoText() {
        String[] t = new String[4];
        t[0] = CamState.videoMode ? (CamState.recording ? "录制中" : "视频") : "单张";
        t[1] = CamState.RATIO_NAMES[CamState.ratioIdx];
        t[2] = CamState.FOCUS_NAMES[CamState.focusMode];
        t[3] = CamState.filterLabel();
        return t;
    }
}

