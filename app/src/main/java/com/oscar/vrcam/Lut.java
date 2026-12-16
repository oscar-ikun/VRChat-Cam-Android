package com.oscar.vrcam;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** A parsed .cube 3D LUT plus the on-device store of imported LUT files. */
final class Lut {

    final int size;
    final float[] data;   // size^3 * 3, red changes fastest

    private Lut(int size, float[] data) {
        this.size = size;
        this.data = data;
    }

    /** Trilinear lookup of the whole bitmap, blended with the source by strength. */
    Bitmap apply(Bitmap src, float strength) {
        int w = src.getWidth();
        int h = src.getHeight();
        int n = size;
        int nn = n * n;

        int[] low = new int[256];
        int[] high = new int[256];
        float[] frac = new float[256];
        for (int v = 0; v < 256; v++) {
            float f = v * (n - 1) / 255f;
            int i0 = (int) f;
            if (i0 > n - 1) i0 = n - 1;
            int i1 = Math.min(i0 + 1, n - 1);
            low[v] = i0;
            high[v] = i1;
            frac[v] = f - i0;
        }

        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        float s = Math.max(0f, Math.min(1f, strength));

        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int r = (c >> 16) & 0xFF;
            int g = (c >> 8) & 0xFF;
            int b = c & 0xFF;

            int r0 = low[r], r1 = high[r];
            int g0 = low[g], g1 = high[g];
            int b0 = low[b], b1 = high[b];
            float dr = frac[r], dg = frac[g], db = frac[b];

            int o000 = (b0 * nn + g0 * n + r0) * 3;
            int o100 = (b0 * nn + g0 * n + r1) * 3;
            int o010 = (b0 * nn + g1 * n + r0) * 3;
            int o110 = (b0 * nn + g1 * n + r1) * 3;
            int o001 = (b1 * nn + g0 * n + r0) * 3;
            int o101 = (b1 * nn + g0 * n + r1) * 3;
            int o011 = (b1 * nn + g1 * n + r0) * 3;
            int o111 = (b1 * nn + g1 * n + r1) * 3;

            float outR = tri(o000, o100, o010, o110, o001, o101, o011, o111, dr, dg, db, 0);
            float outG = tri(o000, o100, o010, o110, o001, o101, o011, o111, dr, dg, db, 1);
            float outB = tri(o000, o100, o010, o110, o001, o101, o011, o111, dr, dg, db, 2);

            int nr = clamp255(outR);
            int ng = clamp255(outG);
            int nb = clamp255(outB);
            if (s < 0.999f) {
                nr = (int) (r + (nr - r) * s);
                ng = (int) (g + (ng - g) * s);
                nb = (int) (b + (nb - b) * s);
            }
            px[i] = 0xFF000000 | (nr << 16) | (ng << 8) | nb;
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    private float tri(int o000, int o100, int o010, int o110, int o001, int o101, int o011, int o111,
                      float dr, float dg, float db, int k) {
        float c00 = data[o000 + k] + (data[o100 + k] - data[o000 + k]) * dr;
        float c10 = data[o010 + k] + (data[o110 + k] - data[o010 + k]) * dr;
        float c01 = data[o001 + k] + (data[o101 + k] - data[o001 + k]) * dr;
        float c11 = data[o011 + k] + (data[o111 + k] - data[o011 + k]) * dr;
        float c0 = c00 + (c10 - c00) * dg;
        float c1 = c01 + (c11 - c01) * dg;
        return c0 + (c1 - c0) * db;
    }

    private static int clamp255(float v) {
        int i = (int) (v * 255f + 0.5f);
        return i < 0 ? 0 : (i > 255 ? 255 : i);
    }

    static Lut parse(InputStream in) throws IOException {
        BufferedReader br = new BufferedReader(new InputStreamReader(in));
        int size = 0;
        float[] data = null;
        int filled = 0;
        String line;
        while ((line = br.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String up = line.toUpperCase(Locale.US);
            if (up.startsWith("LUT_3D_SIZE")) {
                size = Integer.parseInt(line.substring(11).trim());
                if (size < 2 || size > 128) {
                    throw new IOException("LUT 尺寸不支持: " + size);
                }
                data = new float[size * size * size * 3];
                continue;
            }
            if (up.startsWith("LUT_1D") || up.startsWith("TITLE") || up.startsWith("DOMAIN_")
                    || up.startsWith("LUT_")) {
                continue;
            }
            if (data == null || filled >= data.length) {
                continue;
            }
            String[] p = line.split("\\s+");
            if (p.length < 3) {
                continue;
            }
            try {
                data[filled++] = clamp01(Float.parseFloat(p[0]));
                data[filled++] = clamp01(Float.parseFloat(p[1]));
                data[filled++] = clamp01(Float.parseFloat(p[2]));
            } catch (NumberFormatException ignored) {
                // skip malformed row
            }
        }
        if (data == null) {
            throw new IOException("不是 3D LUT（缺少 LUT_3D_SIZE）");
        }
        if (filled < data.length) {
            throw new IOException("LUT 数据不完整");
        }
        return new Lut(size, data);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }
}

/** Directory-backed list of imported .cube files. */
final class LutStore {

    private static final List<String> NAMES = new ArrayList<>();
    private static final List<File> FILES = new ArrayList<>();
    private static final List<Lut> CACHE = new ArrayList<>();

    private LutStore() {
    }

    static File dir(Context c) {
        File d = new File(c.getFilesDir(), "luts");
        if (!d.exists() && !d.mkdirs()) {
            // fall back to the cache dir when app storage is unavailable
            d = new File(c.getCacheDir(), "luts");
            d.mkdirs();
        }
        return d;
    }

    static void refresh(Context c) {
        NAMES.clear();
        FILES.clear();
        CACHE.clear();
        File[] all = dir(c).listFiles();
        if (all == null) {
            return;
        }
        Arrays.sort(all, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File f : all) {
            if (!f.isFile() || !f.getName().toLowerCase(Locale.US).endsWith(".cube")) {
                continue;
            }
            String n = f.getName();
            n = n.substring(0, n.lastIndexOf('.'));
            NAMES.add(n);
            FILES.add(f);
            CACHE.add(null);
        }
    }

    static int count() {
        return NAMES.size();
    }

    static String name(int i) {
        return (i >= 0 && i < NAMES.size()) ? NAMES.get(i) : "LUT";
    }

    static Lut get(int i) {
        if (i < 0 || i >= FILES.size()) {
            return null;
        }
        Lut l = CACHE.get(i);
        if (l != null) {
            return l;
        }
        try {
            l = Lut.parse(new java.io.FileInputStream(FILES.get(i)));
            CACHE.set(i, l);
        } catch (Exception ignored) {
            return null;
        }
        return l;
    }

    /** Folder the user can drop .cube files into without the system picker. */
    static File dropFolder(Context c) {
        File d = new File(c.getExternalFilesDir(null), "LUTs");
        if (!d.exists()) {
            d.mkdirs();
        }
        return d;
    }

    /** Imports every .cube found in the drop folder; returns how many were added. */
    static int importFolder(Context c) {
        File[] all = dropFolder(c).listFiles();
        android.util.Log.i("VRCamLut", "drop folder " + dropFolder(c) + " files=" + (all == null ? -1 : all.length));
        if (all == null) {
            return 0;
        }
        int ok = 0;
        for (File f : all) {
            if (!f.isFile() || !f.getName().toLowerCase(Locale.US).endsWith(".cube")) {
                continue;
            }
            File out = new File(dir(c), f.getName());
            if (out.exists() && out.length() == f.length()) {
                continue; // already imported, keep the library stable between opens
            }
            int dup = 1;
            while (out.exists()) {
                String base = f.getName().substring(0, f.getName().length() - 5);
                out = new File(dir(c), base + "_" + (dup++) + ".cube");
            }
            try (InputStream in = new FileInputStream(f)) {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] tmp = new byte[8192];
                int r;
                while ((r = in.read(tmp)) > 0) {
                    bos.write(tmp, 0, r);
                }
                byte[] data = bos.toByteArray();
                Lut.parse(new java.io.ByteArrayInputStream(data));
                try (OutputStream os = new FileOutputStream(out)) {
                    os.write(data);
                }
                ok++;
            } catch (Exception e) {
                android.util.Log.e("VRCamLut", "folder import failed for " + f.getName(), e);
                out.delete();
            }
        }
        return ok;
    }

    /** Copies one picked document into the LUT folder; returns the stored name or null. */
    static String importUri(Context c, Uri uri, String fallbackName) {
        String name = fallbackName == null ? "lut" : fallbackName;
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (!name.toLowerCase(Locale.US).endsWith(".cube")) {
            name = name + ".cube";
        }
        File out = new File(dir(c), name);
        int dup = 1;
        while (out.exists()) {
            String base = name.substring(0, name.length() - 5);
            out = new File(dir(c), base + "_" + (dup++) + ".cube");
        }
        try (InputStream in = c.getContentResolver().openInputStream(uri);
             OutputStream os = new FileOutputStream(out)) {
            if (in == null) {
                android.util.Log.e("VRCamLut", "openInputStream null for " + uri);
                return null;
            }
            // validate before keeping it, so broken files never reach the list
            java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
            byte[] tmp = new byte[8192];
            int r;
            while ((r = in.read(tmp)) > 0) {
                buf.write(tmp, 0, r);
            }
            android.util.Log.d("VRCamLut", "read " + buf.size() + " bytes from " + uri + " name=" + name);
            Lut.parse(new java.io.ByteArrayInputStream(buf.toByteArray()));
            buf.writeTo(os);
            android.util.Log.d("VRCamLut", "stored " + out.getName());
            return out.getName();
        } catch (Exception e) {
            android.util.Log.e("VRCamLut", "import failed for " + uri + " name=" + name, e);
            out.delete();
            return null;
        }
    }
}
