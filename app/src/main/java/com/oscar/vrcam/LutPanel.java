package com.oscar.vrcam;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/**
 * Overlay for filter / LUT management: import .cube files, pick one from the
 * list, and blend its strength. Only what is saved to the photo is affected.
 */
final class LutPanel extends View {

    interface Listener {
        void onImport();

        void onPickPreset(int idx);

        void onPickLut(int idx);

        void onStrength(float v);

        void onClose();
    }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF panel = new RectF();
    private final RectF listRect = new RectF();
    private final RectF sliderRect = new RectF();
    private final RectF importRect = new RectF();
    private final RectF closeRect = new RectF();

    private Listener listener;
    private float scroll;
    private float downY;
    private boolean moved;
    private boolean draggingSlider;
    private int pressedRow = -1;
    private float downX;

    private float rowH;
    private float pad;

    LutPanel(Context c) {
        super(c);
        setVisibility(GONE);
        setClickable(true);
        text.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
    }

    void setListener(Listener l) {
        listener = l;
    }

    void open() {
        scroll = 0f;
        setVisibility(VISIBLE);
        invalidate();
    }

    void close() {
        setVisibility(GONE);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private int rowCount() {
        return CamState.FILTER_COUNT + LutStore.count();
    }

    private void layoutPanel() {
        float w = getWidth();
        float h = getHeight();
        pad = dp(14);
        float pw = Math.min(dp(400), w * 0.62f);
        float ph = Math.min(dp(340), h * 0.86f);
        panel.set((w - pw) / 2f, (h - ph) / 2f, (w + pw) / 2f, (h + ph) / 2f);
        rowH = dp(26);

        float headerBottom = panel.top + dp(38);
        importRect.set(panel.left + pad, panel.top + dp(9),
                panel.left + pad + dp(86), panel.top + dp(31));
        closeRect.set(panel.right - pad - dp(24), panel.top + dp(8),
                panel.right - pad, panel.top + dp(32));

        float sliderTop = panel.bottom - dp(40);
        sliderRect.set(panel.left + pad + dp(44), sliderTop, panel.right - pad - dp(46), sliderTop + dp(22));
        listRect.set(panel.left + pad, headerBottom, panel.right - pad, sliderTop - dp(10));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (getWidth() == 0) {
            return;
        }
        layoutPanel();

        // dim the camera behind the panel
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x99000000);
        canvas.drawRect(0, 0, getWidth(), getHeight(), p);

        p.setColor(0xF01B1F22);
        canvas.drawRoundRect(panel, dp(10), dp(10), p);
        p.setStyle(Paint.Style.STROKE);
        p.setColor(0xFF3A4046);
        p.setStrokeWidth(dp(1));
        canvas.drawRoundRect(panel, dp(10), dp(10), p);
        p.setStyle(Paint.Style.FILL);

        // header
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(dp(12));
        text.setColor(0xFFFFFFFF);
        canvas.drawText("滤镜 / LUT", panel.left + pad, panel.top + dp(24), text);

        p.setColor(0xFF22505A);
        canvas.drawRoundRect(importRect, dp(5), dp(5), p);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(dp(9));
        text.setColor(0xFFD9F2F0);
        canvas.drawText("+ 导入 LUT", importRect.centerX(), importRect.centerY() + dp(3), text);

        p.setColor(0xFF30363B);
        canvas.drawRoundRect(closeRect, dp(4), dp(4), p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1.4f));
        p.setColor(0xFFDDDDDD);
        canvas.drawLine(closeRect.left + dp(7), closeRect.top + dp(7),
                closeRect.right - dp(7), closeRect.bottom - dp(7), p);
        canvas.drawLine(closeRect.right - dp(7), closeRect.top + dp(7),
                closeRect.left + dp(7), closeRect.bottom - dp(7), p);
        p.setStyle(Paint.Style.FILL);

        // list
        int n = rowCount();
        float contentH = n * rowH;
        float maxScroll = Math.max(0f, contentH - listRect.height());
        scroll = Math.max(0f, Math.min(maxScroll, scroll));

        canvas.save();
        clip.reset();
        clip.addRect(listRect, Path.Direction.CW);
        canvas.clipPath(clip);
        for (int i = 0; i < n; i++) {
            float top = listRect.top + i * rowH - scroll;
            if (top + rowH < listRect.top || top > listRect.bottom) {
                continue;
            }
            RectF r = new RectF(listRect.left, top, listRect.right, top + rowH - dp(2));
            boolean lut = i >= CamState.FILTER_COUNT;
            boolean selected = lut ? CamState.lutIdx == (i - CamState.FILTER_COUNT)
                    : (CamState.lutIdx < 0 && CamState.filterIdx == i);
            p.setStyle(Paint.Style.FILL);
            if (selected) {
                p.setColor(0xFF2E5F5A);
                canvas.drawRoundRect(r, dp(4), dp(4), p);
            } else if (pressedRow == i) {
                p.setColor(0xFF2A2F33);
                canvas.drawRoundRect(r, dp(4), dp(4), p);
            }

            // swatch
            RectF sw = new RectF(r.left + dp(5), r.top + dp(4), r.left + dp(23), r.bottom - dp(4));
            int[] colors = {0xFF9AA5AE, 0xFF9C9C9C, 0xFFC08A55, 0xFF5C8CBE, 0xFF9C8A6A};
            p.setColor(lut ? 0xFF6F8F8B : colors[i]);
            canvas.drawRoundRect(sw, dp(3), dp(3), p);

            text.setTextAlign(Paint.Align.LEFT);
            text.setTextSize(dp(9.5f));
            text.setColor(selected ? 0xFFEFFFFC : 0xFFE6E6E6);
            String name = lut ? LutStore.name(i - CamState.FILTER_COUNT) : CamState.FILTER_NAMES[i];
            canvas.drawText(ellipsize(name, r.width() - dp(34)), r.left + dp(29), r.centerY() + dp(3.2f), text);

            if (selected) {
                text.setTextAlign(Paint.Align.RIGHT);
                text.setTextSize(dp(8));
                text.setColor(0xFF8FE3D5);
                canvas.drawText("使用中", r.right - dp(5), r.centerY() + dp(3), text);
            }
        }
        canvas.restoreToCount(1);

        // scrollbar hint when the list overflows
        if (maxScroll > 0f) {
            float trackH = listRect.height();
            float barH = Math.max(dp(18), trackH * trackH / contentH);
            float barTop = listRect.top + (trackH - barH) * (scroll / maxScroll);
            p.setColor(0x44FFFFFF);
            canvas.drawRoundRect(new RectF(listRect.right - dp(3), barTop,
                    listRect.right, barTop + barH), dp(2), dp(2), p);
        }

        // strength slider
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(dp(9));
        text.setColor(0xFFBFC7CC);
        canvas.drawText("强度", panel.left + pad, sliderRect.centerY() + dp(3.2f), text);

        p.setColor(0xFF3A4046);
        canvas.drawRoundRect(new RectF(sliderRect.left, sliderRect.centerY() - dp(2),
                sliderRect.right, sliderRect.centerY() + dp(2)), dp(2), dp(2), p);
        float cx = sliderRect.left + sliderRect.width() * CamState.lutStrength;
        p.setColor(0xFF6FD3C4);
        canvas.drawRoundRect(new RectF(sliderRect.left, sliderRect.centerY() - dp(2),
                cx, sliderRect.centerY() + dp(2)), dp(2), dp(2), p);
        p.setColor(0xFFFFFFFF);
        canvas.drawCircle(cx, sliderRect.centerY(), dp(4.5f), p);

        text.setTextAlign(Paint.Align.RIGHT);
        text.setTextSize(dp(9));
        text.setColor(0xFFE6E6E6);
        canvas.drawText(Math.round(CamState.lutStrength * 100) + "%",
                panel.right - pad, sliderRect.centerY() + dp(3.2f), text);

        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(dp(8));
        text.setColor(0xFF8A939A);
        canvas.drawText("仅影响保存的照片（视频不套用 LUT）",
                panel.left + pad, panel.bottom - dp(6), text);
    }

    private String ellipsize(String s, float maxW) {
        if (text.measureText(s) <= maxW) {
            return s;
        }
        String out = s;
        while (out.length() > 1 && text.measureText(out + "…") > maxW) {
            out = out.substring(0, out.length() - 1);
        }
        return out + "…";
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX();
        float y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                moved = false;
                draggingSlider = sliderRect.contains(x, y)
                        || (y > sliderRect.top - dp(10) && y < sliderRect.bottom + dp(10)
                        && x > sliderRect.left - dp(10) && x < sliderRect.right + dp(10));
                pressedRow = rowAt(x, y);
                if (draggingSlider) {
                    applyStrength(x);
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (draggingSlider) {
                    applyStrength(x);
                } else if (Math.abs(y - downY) > dp(6) || Math.abs(x - downX) > dp(6)) {
                    moved = true;
                    scroll -= e.getY() - downY;
                    downY = y;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (draggingSlider) {
                    draggingSlider = false;
                } else if (!moved) {
                    if (importRect.contains(x, y)) {
                        if (listener != null) listener.onImport();
                    } else if (closeRect.contains(x, y)) {
                        if (listener != null) listener.onClose();
                    } else if (rowAt(x, y) >= 0) {
                        int i = rowAt(x, y);
                        if (listener != null) {
                            if (i < CamState.FILTER_COUNT) listener.onPickPreset(i);
                            else listener.onPickLut(i - CamState.FILTER_COUNT);
                        }
                    }
                }
                pressedRow = -1;
                invalidate();
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    private int rowAt(float x, float y) {
        if (!listRect.contains(x, y)) {
            return -1;
        }
        int i = (int) ((y - listRect.top + scroll) / rowH);
        return (i >= 0 && i < rowCount()) ? i : -1;
    }

    private void applyStrength(float x) {
        float v = (x - sliderRect.left) / sliderRect.width();
        v = Math.max(0f, Math.min(1f, v));
        CamState.lutStrength = v;
        invalidate();
        if (listener != null) listener.onStrength(v);
    }
}
