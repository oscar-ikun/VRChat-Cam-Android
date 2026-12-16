package com.oscar.vrcam;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Caption burned under every saved photo: who took it, when, where. Edited in
 * the in-app settings panel and kept in SharedPreferences, so no file juggling
 * on the SD card is needed.
 */
final class ShotMeta {

    private static final String PREF = "vrcam_shot";
    private static final String K_PHOTO = "photographer";
    private static final String K_DATE = "date";
    private static final String K_LOC = "location";
    private static final String K_FRAME = "frame";

    static String photographer = "";
    static String date = "";          // empty = stamp the capture date
    static String location = "";      // empty = drop the location block
    static boolean frame = true;

    private ShotMeta() {
    }

    static void load(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        photographer = p.getString(K_PHOTO, photographer);
        date = p.getString(K_DATE, date);
        location = p.getString(K_LOC, location);
        frame = p.getBoolean(K_FRAME, frame);
    }

    static void save(Context c) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString(K_PHOTO, photographer)
                .putString(K_DATE, date)
                .putString(K_LOC, location)
                .putBoolean(K_FRAME, frame)
                .apply();
    }

    /** Caption date: the configured text, or today's date in the frame style. */
    static String dateText() {
        String d = date == null ? "" : date.trim();
        if (!d.isEmpty()) {
            return d;
        }
        return new SimpleDateFormat("MM/dd/yyyy", Locale.US).format(new Date());
    }
}
