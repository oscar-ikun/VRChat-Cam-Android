package com.oscar.vrcam;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;

import java.util.ArrayList;
import java.util.List;

/**
 * Burns the white photo frame + caption strip into a saved still, matching the
 * VRChat camera print: a thin white border all round, a taller blank strip
 * under the picture, 拍摄者 on the left and 日期 / 定位 on the right, the date
 * and place each stamped with a small vector icon.
 */
final class PhotoFrame {

    private PhotoFrame() {
    }

    static Bitmap compose(Bitmap src) {
        return compose(src, src.getWidth(), src.getHeight());
    }

    /**
     * Same frame, but the picture area is force-sized to {@code targetW×targetH}
     * (8K / 16K presets). The source is cropped to that aspect and scaled inside
     * the canvas in one pass, so no giant intermediate bitmap is ever allocated.
     */
    static Bitmap compose(Bitmap src, int targetW, int targetH) {
        String photo = trim(ShotMeta.photographer);
        String when = trim(ShotMeta.dateText());
        String where = trim(ShotMeta.location);

        int w = targetW;
        int h = targetH;
        // proportions measured off a real VRChat print: side border 3.1% of the
        // width, bottom strip 13.8%, caption sitting low inside that strip
        int pad = Math.max(8, Math.round(w * 0.031f));
        int bottom = Math.max(40, Math.round(w * 0.138f));

        Bitmap.Config cfg = Bitmap.Config.ARGB_8888;
        long need = (long) (w + pad * 2) * (h + pad + bottom) * 4L;
        if (need > Runtime.getRuntime().maxMemory() * 3L / 5L) {
            // 16K in ARGB is half a gigabyte; 565 halves that and still prints
            cfg = Bitmap.Config.RGB_565;
        }

        Bitmap out = Bitmap.createBitmap(w + pad * 2, h + pad + bottom, cfg);
        Canvas c = new Canvas(out);
        c.drawColor(0xFFFFFFFF);

        Paint img = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        android.graphics.Rect srcRect = cropRect(src.getWidth(), src.getHeight(), w, h);
        c.drawBitmap(src, srcRect,
                new android.graphics.Rect(pad, pad, pad + w, pad + h), img);


        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        text.setColor(0xFF3A3A3A);
        text.setTextAlign(Paint.Align.LEFT);

        float margin = pad;
        float baseline = out.getHeight() - pad * 1.1f;
        float avail = out.getWidth() - margin * 2f;
        float size = Math.max(11f, w * 0.0185f);

        List<Seg> left = new ArrayList<>();
        if (!photo.isEmpty()) {
            left.add(new Seg(-1, "拍摄者"));
            left.add(new Seg(Glyphs.PERSON, null));
            left.add(new Seg(-1, photo));
        }
        List<Seg> right = new ArrayList<>();
        if (!when.isEmpty()) {
            right.add(new Seg(Glyphs.CAL, null));
            right.add(new Seg(-1, when));
        }
        if (!where.isEmpty()) {
            right.add(new Seg(Glyphs.PIN, null));
            right.add(new Seg(-1, where));
        }

        Metrics m = measure(text, size, left, right);
        if (m.totalW > avail && m.totalW > 0f) {
            size = Math.max(8.5f, size * (avail / m.totalW));
            m = measure(text, size, left, right);
        }
        text.setTextSize(size);

        Paint icon = new Paint(text);
        icon.setStyle(Paint.Style.STROKE);
        icon.setStrokeCap(Paint.Cap.ROUND);
        icon.setStrokeJoin(Paint.Join.ROUND);
        icon.setStrokeWidth(Math.max(1.2f, size * 0.095f));
        icon.setColor(0xFF3A3A3A);
        float iconCy = baseline - size * 0.34f;

        // left block, flowing from the photo's left edge
        float x = margin;
        for (Seg s : m.left) {
            if (s.icon >= 0) {
                Glyphs.draw(c, s.icon, x + m.iconSize / 2f, iconCy, m.iconSize, icon);
                x += m.iconSize + m.tightGap;
            } else {
                c.drawText(s.text, x, baseline, text);
                x += text.measureText(s.text) + m.wordGap;
            }
        }

        // right block, right-aligned to the photo's right edge
        if (!m.right.isEmpty()) {
            x = out.getWidth() - margin - m.rightWidth;
            int last = m.right.size() - 1;
            for (int i = 0; i <= last; i++) {
                Seg s = m.right.get(i);
                if (s.icon >= 0) {
                    Glyphs.draw(c, s.icon, x + m.iconSize / 2f, iconCy, m.iconSize, icon);
                    x += m.iconSize + m.tightGap;
                } else {
                    c.drawText(s.text, x, baseline, text);
                    x += text.measureText(s.text);
                }
                if (i < last) {
                    Seg next = m.right.get(i + 1);
                    x += (s.icon >= 0 || next.icon >= 0) ? m.tightGap : m.wordGap;
                }
            }
        }
        return out;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    /** Centre crop of a sw×sh source that has the aspect of the wanted w×h. */
    private static android.graphics.Rect cropRect(int sw, int sh, int w, int h) {
        float wantAr = (float) w / h;
        float haveAr = (float) sw / sh;
        int cw = sw;
        int ch = sh;
        if (haveAr > wantAr) {
            cw = Math.round(sh * wantAr);
        } else if (haveAr < wantAr) {
            ch = Math.round(sw / wantAr);
        }
        int left = (sw - cw) / 2;
        int top = (sh - ch) / 2;
        return new android.graphics.Rect(left, top, left + cw, top + ch);
    }

    private static final class Seg {
        final String text;   // null for a pure icon
        final int icon;      // -1 for plain text

        Seg(int icon, String text) {
            this.icon = icon;
            this.text = text;
        }
    }

    private static final class Metrics {
        float iconSize;
        float tightGap;
        float wordGap;
        float rightWidth;
        float totalW;
        final List<Seg> left = new ArrayList<>();
        final List<Seg> right = new ArrayList<>();
    }

    private static Metrics measure(Paint text, float size, List<Seg> leftSegs, List<Seg> rightSegs) {
        Metrics m = new Metrics();
        text.setTextSize(size);
        m.iconSize = size * 1.05f;
        m.tightGap = size * 0.26f;
        m.wordGap = size * 0.52f;

        float leftW = 0f;
        for (Seg s : leftSegs) {
            if (s.icon >= 0) {
                leftW += m.iconSize + m.tightGap;
            } else {
                leftW += text.measureText(s.text) + m.wordGap;
            }
            m.left.add(s);
        }

        float rightW = 0f;
        for (int i = 0; i < rightSegs.size(); i++) {
            Seg s = rightSegs.get(i);
            if (s.icon >= 0) {
                rightW += m.iconSize + m.tightGap;
            } else {
                rightW += text.measureText(s.text);
            }
            if (i < rightSegs.size() - 1) {
                Seg next = rightSegs.get(i + 1);
                rightW += (s.icon >= 0 || next.icon >= 0) ? m.tightGap : m.wordGap;
            }
            m.right.add(s);
        }
        m.rightWidth = rightW;
        m.totalW = leftW + (leftW > 0f && rightW > 0f ? m.wordGap * 3f : 0f) + rightW;
        return m;
    }
}
