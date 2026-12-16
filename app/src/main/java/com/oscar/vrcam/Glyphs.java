package com.oscar.vrcam;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Region;

/**
 * All HUD icons drawn as vectors, so they stay crisp at any density and can be
 * tinted per state. Shapes are modelled on the reference camera skin.
 */
final class Glyphs {

    static final int X = 0;
    static final int ORIENT = 1;
    static final int FLIP = 2;
    static final int PLUS = 3;
    static final int MINUS = 4;
    static final int CAMERA = 5;
    static final int TIMER = 6;
    static final int MODE = 7;
    static final int GLOBE = 8;
    static final int MOVE = 9;
    static final int FOCUS = 10;
    static final int RESET = 11;
    static final int PIN = 12;
    static final int FILTER = 13;
    static final int CHEV_DOWN = 14;
    static final int CHEV_UP = 15;
    static final int GRID = 16;
    static final int APERTURE = 17;
    static final int FLASH = 18;
    static final int BACK = 19;
    static final int CHECK = 20;
    static final int RES = 21;
    static final int MOON = 22;
    static final int SHUTTER_SPEED = 23;
    static final int CAL = 24;
    static final int GEAR = 25;
    static final int PERSON = 26;

    private static final Path PATH = new Path();
    private static final RectF RECT = new RectF();

    private Glyphs() {
    }

    /** Draw icon centred at (cx, cy) with bounding size s (s = icon width). */
    static void draw(Canvas c, int id, float cx, float cy, float s, Paint p) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        float sw = Math.max(1.4f, s * 0.085f);
        p.setStrokeWidth(sw);
        float h = s * 0.5f;

        switch (id) {
            case X:
                c.drawLine(cx - h * 0.62f, cy - h * 0.62f, cx + h * 0.62f, cy + h * 0.62f, p);
                c.drawLine(cx - h * 0.62f, cy + h * 0.62f, cx + h * 0.62f, cy - h * 0.62f, p);
                break;

            case ORIENT: {
                c.save();
                c.rotate(45f, cx, cy);
                RECT.set(cx - h * 0.68f, cy - h * 0.48f, cx + h * 0.68f, cy + h * 0.48f);
                p.setStyle(Paint.Style.FILL);
                c.drawRoundRect(RECT, h * 0.16f, h * 0.16f, p);
                p.setStyle(Paint.Style.STROKE);
                c.restore();
                // corner arrows
                float a = h * 0.72f;
                float b = h * 0.92f;
                c.drawLine(cx + a, cy - b, cx + b, cy - b, p);
                c.drawLine(cx + b, cy - b, cx + b, cy - a, p);
                c.drawLine(cx - a, cy + b, cx - b, cy + b, p);
                c.drawLine(cx - b, cy + b, cx - b, cy + a, p);
                break;
            }

            case FLIP: {
                RECT.set(cx - h * 0.8f, cy - h * 0.8f, cx + h * 0.8f, cy + h * 0.8f);
                c.drawArc(RECT, 200f, 140f, false, p);
                c.drawArc(RECT, 20f, 140f, false, p);
                // arrow heads on the leading end of each arc
                float r = h * 0.8f;
                arrowHead(c, cx + (float) Math.cos(Math.toRadians(340)) * r,
                        cy + (float) Math.sin(Math.toRadians(340)) * r, 70f, h * 0.34f, p);
                arrowHead(c, cx + (float) Math.cos(Math.toRadians(160)) * r,
                        cy + (float) Math.sin(Math.toRadians(160)) * r, 250f, h * 0.34f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy, h * 0.14f, p);
                break;
            }

            case PLUS:
                c.drawLine(cx - h * 0.56f, cy, cx + h * 0.56f, cy, p);
                c.drawLine(cx, cy - h * 0.56f, cx, cy + h * 0.56f, p);
                break;

            case MINUS:
                c.drawLine(cx - h * 0.56f, cy, cx + h * 0.56f, cy, p);
                break;

            case CAMERA: {
                RECT.set(cx - h * 0.86f, cy - h * 0.44f, cx + h * 0.86f, cy + h * 0.56f);
                c.drawRoundRect(RECT, h * 0.18f, h * 0.18f, p);
                RECT.set(cx - h * 0.30f, cy - h * 0.72f, cx + h * 0.30f, cy - h * 0.40f);
                c.drawRoundRect(RECT, h * 0.08f, h * 0.08f, p);
                c.drawCircle(cx, cy + h * 0.06f, h * 0.30f, p);
                break;
            }

            case TIMER: {
                RECT.set(cx - h * 0.78f, cy - h * 0.70f, cx + h * 0.78f, cy + h * 0.86f);
                c.drawArc(RECT, 300f, 300f, false, p);
                p.setStyle(Paint.Style.FILL);
                RECT.set(cx - h * 0.20f, cy - h * 0.98f, cx + h * 0.20f, cy - h * 0.74f);
                c.drawRoundRect(RECT, h * 0.08f, h * 0.08f, p);
                Paint.FontMetrics fm = p.getFontMetrics();
                p.setTextAlign(Paint.Align.CENTER);
                p.setTextSize(s * 0.46f);
                c.drawText("5", cx, cy + h * 0.42f - (fm.ascent + fm.descent) / 2f, p);
                break;
            }

            case MODE: {
                c.drawCircle(cx, cy, h * 0.78f, p);
                c.drawCircle(cx, cy, h * 0.34f, p);
                for (int i = 0; i < 6; i++) {
                    double a = Math.toRadians(i * 60);
                    c.drawLine(cx + (float) Math.cos(a) * h * 0.38f, cy + (float) Math.sin(a) * h * 0.38f,
                            cx + (float) Math.cos(a) * h * 0.74f, cy + (float) Math.sin(a) * h * 0.74f, p);
                }
                break;
            }

            case APERTURE: {
                c.drawCircle(cx, cy, h * 0.84f, p);
                for (int i = 0; i < 6; i++) {
                    double a = Math.toRadians(i * 60 + 18);
                    double b = Math.toRadians(i * 60 + 78);
                    c.drawLine(cx + (float) Math.cos(a) * h * 0.36f, cy + (float) Math.sin(a) * h * 0.36f,
                            cx + (float) Math.cos(b) * h * 0.82f, cy + (float) Math.sin(b) * h * 0.82f, p);
                }
                break;
            }

            case GLOBE: {
                c.drawCircle(cx, cy, h * 0.82f, p);
                RECT.set(cx - h * 0.36f, cy - h * 0.82f, cx + h * 0.36f, cy + h * 0.82f);
                c.drawOval(RECT, p);
                c.drawLine(cx - h * 0.82f, cy, cx + h * 0.82f, cy, p);
                c.drawLine(cx - h * 0.66f, cy - h * 0.44f, cx + h * 0.66f, cy - h * 0.44f, p);
                c.drawLine(cx - h * 0.66f, cy + h * 0.44f, cx + h * 0.66f, cy + h * 0.44f, p);
                break;
            }

            case MOVE: {
                c.drawLine(cx, cy - h * 0.50f, cx, cy + h * 0.50f, p);
                c.drawLine(cx - h * 0.50f, cy, cx + h * 0.50f, cy, p);
                arrowTri(c, cx, cy - h * 0.88f, -90f, h * 0.62f, p);
                arrowTri(c, cx, cy + h * 0.88f, 90f, h * 0.62f, p);
                arrowTri(c, cx - h * 0.88f, cy, 180f, h * 0.62f, p);
                arrowTri(c, cx + h * 0.88f, cy, 0f, h * 0.62f, p);
                break;
            }

            case FOCUS: {
                float o = h * 0.86f;
                float l = h * 0.34f;
                c.drawLine(cx - o, cy - o + l, cx - o, cy - o, p);
                c.drawLine(cx - o, cy - o, cx - o + l, cy - o, p);
                c.drawLine(cx + o - l, cy - o, cx + o, cy - o, p);
                c.drawLine(cx + o, cy - o, cx + o, cy - o + l, p);
                c.drawLine(cx - o, cy + o - l, cx - o, cy + o, p);
                c.drawLine(cx - o, cy + o, cx - o + l, cy + o, p);
                c.drawLine(cx + o - l, cy + o, cx + o, cy + o, p);
                c.drawLine(cx + o, cy + o, cx + o, cy + o - l, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy, h * 0.13f, p);
                break;
            }

            case RESET: {
                RECT.set(cx - h * 0.62f, cy - h * 0.62f, cx + h * 0.62f, cy + h * 0.62f);
                c.drawArc(RECT, 120f, 290f, false, p);
                arrowTri(c, cx + h * 0.62f * 0.94f, cy - h * 0.10f, 15f, h * 0.30f, p);
                break;
            }

            case PIN: {
                RECT.set(cx - h * 0.52f, cy - h * 0.86f, cx + h * 0.52f, cy + h * 0.18f);
                c.drawOval(RECT, p);
                PATH.reset();
                PATH.moveTo(cx - h * 0.26f, cy - h * 0.06f);
                PATH.lineTo(cx, cy + h * 0.88f);
                PATH.lineTo(cx + h * 0.26f, cy - h * 0.06f);
                c.drawPath(PATH, p);
                c.drawCircle(cx, cy - h * 0.34f, h * 0.14f, p);
                break;
            }

            case FILTER: {
                c.drawCircle(cx - h * 0.34f, cy, h * 0.50f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx + h * 0.34f, cy, h * 0.50f, p);
                break;
            }

            case CHEV_DOWN:
            case CHEV_UP: {
                PATH.reset();
                if (id == CHEV_DOWN) {
                    PATH.moveTo(cx - h * 0.55f, cy - h * 0.22f);
                    PATH.lineTo(cx, cy + h * 0.30f);
                    PATH.lineTo(cx + h * 0.55f, cy - h * 0.22f);
                } else {
                    PATH.moveTo(cx - h * 0.55f, cy + h * 0.22f);
                    PATH.lineTo(cx, cy - h * 0.30f);
                    PATH.lineTo(cx + h * 0.55f, cy + h * 0.22f);
                }
                c.drawPath(PATH, p);
                break;
            }

            case GRID: {
                float o = h * 0.82f;
                RECT.set(cx - o, cy - o, cx + o, cy + o);
                c.drawRoundRect(RECT, h * 0.12f, h * 0.12f, p);
                c.drawLine(cx - o, cy - o / 3f, cx + o, cy - o / 3f, p);
                c.drawLine(cx - o, cy + o / 3f, cx + o, cy + o / 3f, p);
                c.drawLine(cx - o / 3f, cy - o, cx - o / 3f, cy + o, p);
                c.drawLine(cx + o / 3f, cy - o, cx + o / 3f, cy + o, p);
                break;
            }

            case FLASH: {
                PATH.reset();
                PATH.moveTo(cx + h * 0.18f, cy - h * 0.92f);
                PATH.lineTo(cx - h * 0.46f, cy + h * 0.10f);
                PATH.lineTo(cx - h * 0.02f, cy + h * 0.10f);
                PATH.lineTo(cx - h * 0.20f, cy + h * 0.92f);
                PATH.lineTo(cx + h * 0.48f, cy - h * 0.12f);
                PATH.lineTo(cx + h * 0.04f, cy - h * 0.12f);
                PATH.close();
                p.setStyle(Paint.Style.FILL);
                c.drawPath(PATH, p);
                break;
            }

            case BACK: {
                // thick curved "return" arrow, used on the expanded menu tile
                float sw2 = s * 0.19f;
                p.setStrokeWidth(sw2);
                PATH.reset();
                PATH.moveTo(cx - h * 0.28f, cy - h * 0.06f);
                PATH.lineTo(cx + h * 0.22f, cy - h * 0.06f);
                PATH.quadTo(cx + h * 0.62f, cy - h * 0.06f, cx + h * 0.62f, cy + h * 0.34f);
                PATH.lineTo(cx + h * 0.62f, cy + h * 0.62f);
                c.drawPath(PATH, p);
                PATH.reset();
                PATH.moveTo(cx - h * 0.96f, cy - h * 0.06f);
                PATH.lineTo(cx - h * 0.26f, cy - h * 0.62f);
                PATH.lineTo(cx - h * 0.26f, cy + h * 0.50f);
                PATH.close();
                p.setStyle(Paint.Style.FILL);
                c.drawPath(PATH, p);
                p.setStrokeWidth(sw);
                break;
            }

            case CHECK: {
                p.setStrokeWidth(s * 0.16f);
                PATH.reset();
                PATH.moveTo(cx - h * 0.52f, cy + h * 0.02f);
                PATH.lineTo(cx - h * 0.12f, cy + h * 0.42f);
                PATH.lineTo(cx + h * 0.56f, cy - h * 0.42f);
                c.drawPath(PATH, p);
                p.setStrokeWidth(sw);
                break;
            }

            case RES: {
                // square with a horizontal double arrow (resolution)
                float o = h * 0.50f;
                RECT.set(cx - o, cy - o, cx + o, cy + o);
                c.drawRoundRect(RECT, h * 0.14f, h * 0.14f, p);
                c.drawLine(cx - h * 0.30f, cy, cx + h * 0.30f, cy, p);
                arrowTri(c, cx - h * 0.34f, cy, 180f, h * 0.26f, p);
                arrowTri(c, cx + h * 0.34f, cy, 0f, h * 0.26f, p);
                break;
            }

            case MOON: {
                // crescent: a full disc with an offset disc punched out of it
                float r = h * 0.60f;
                c.save();
                PATH.reset();
                PATH.addCircle(cx - h * 0.10f, cy, r, Path.Direction.CW);
                PATH.addCircle(cx + h * 0.42f, cy - h * 0.16f, r * 0.86f, Path.Direction.CW);
                p.setStyle(Paint.Style.FILL);
                c.clipPath(PATH, Region.Op.DIFFERENCE);
                c.drawCircle(cx - h * 0.10f, cy, r, p);
                c.restore();
                break;
            }

            case SHUTTER_SPEED: {
                // dial with a hand (shutter speed)
                float r = h * 0.70f;
                c.drawCircle(cx, cy, r, p);
                c.drawLine(cx, cy, cx, cy - r * 0.72f, p);
                c.drawLine(cx, cy, cx + r * 0.52f, cy + r * 0.30f, p);
                break;
            }

            case CAL: {
                // small calendar: body, header line and two hangers
                float w = h * 0.86f;
                float hh = h * 0.78f;
                RECT.set(cx - w / 2f, cy - hh / 2f, cx + w / 2f, cy + hh / 2f);
                c.drawRoundRect(RECT, h * 0.16f, h * 0.16f, p);
                c.drawLine(cx - w / 2f, cy - hh / 2f + hh * 0.30f,
                        cx + w / 2f, cy - hh / 2f + hh * 0.30f, p);
                c.drawLine(cx - w * 0.26f, cy - hh / 2f - h * 0.18f,
                        cx - w * 0.26f, cy - hh / 2f + h * 0.04f, p);
                c.drawLine(cx + w * 0.26f, cy - hh / 2f - h * 0.18f,
                        cx + w * 0.26f, cy - hh / 2f + h * 0.04f, p);
                break;
            }

            case GEAR: {
                float r = h * 0.34f;
                c.drawCircle(cx, cy, r, p);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4.0;
                    float cs = (float) Math.cos(a);
                    float sn = (float) Math.sin(a);
                    c.drawLine(cx + cs * r * 0.92f, cy + sn * r * 0.92f,
                            cx + cs * r * 1.55f, cy + sn * r * 1.55f, p);
                }
                break;
            }

            case PERSON: {
                // head + shoulders, the little "who shot this" mark on the print
                float hr = h * 0.24f;
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy - h * 0.28f, hr, p);
                RECT.set(cx - h * 0.46f, cy + h * 0.02f, cx + h * 0.46f, cy + h * 0.86f);
                c.drawArc(RECT, 180f, 180f, true, p);
                break;
            }

            default:
                break;
        }
        p.setStyle(Paint.Style.FILL);
    }

    /** Focus-mode button icon: four focus brackets with a letter (X / A / SA / M) inside. */
    static void drawBracketLetter(Canvas c, float cx, float cy, float size, String letter, Paint p) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(Math.max(1.6f, size * 0.10f));
        float h = size * 0.5f;
        float o = h * 0.86f;
        float l = h * 0.40f;
        c.drawLine(cx - o, cy - o + l, cx - o, cy - o, p);
        c.drawLine(cx - o, cy - o, cx - o + l, cy - o, p);
        c.drawLine(cx + o - l, cy - o, cx + o, cy - o, p);
        c.drawLine(cx + o, cy - o, cx + o, cy - o + l, p);
        c.drawLine(cx - o, cy + o - l, cx - o, cy + o, p);
        c.drawLine(cx - o, cy + o, cx - o + l, cy + o, p);
        c.drawLine(cx + o - l, cy + o, cx + o, cy + o, p);
        c.drawLine(cx + o, cy + o, cx + o, cy + o - l, p);
        if (letter != null) {
            p.setStyle(Paint.Style.FILL);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            p.setTextSize(size * (letter.length() > 1 ? 0.34f : 0.50f));
            Paint.FontMetrics fm = p.getFontMetrics();
            c.drawText(letter, cx, cy - (fm.ascent + fm.descent) / 2f, p);
        }
    }

    private static void arrowTri(Canvas c, float x, float y, float deg, float size, Paint p) {
        c.save();
        c.translate(x, y);
        c.rotate(deg);
        PATH.reset();
        PATH.moveTo(-size * 0.5f, -size * 0.42f);
        PATH.lineTo(size * 0.55f, 0);
        PATH.lineTo(-size * 0.5f, size * 0.42f);
        PATH.close();
        Paint.Style old = p.getStyle();
        p.setStyle(Paint.Style.FILL);
        c.drawPath(PATH, p);
        p.setStyle(old);
        c.restore();
    }

    private static void arrowHead(Canvas c, float x, float y, float deg, float size, Paint p) {
        arrowTri(c, x, y, deg, size, p);
    }
}