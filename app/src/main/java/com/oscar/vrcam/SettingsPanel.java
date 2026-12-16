package com.oscar.vrcam;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * In-app caption settings: the fields that end up burned under every photo.
 * Plain views on purpose — an EditText is the only sane way to type a name on
 * a phone, and it keeps everything off the SD card.
 */
final class SettingsPanel extends FrameLayout {

    interface Listener {
        void onSave();

        void onClose();
    }

    private final EditText edPhoto;
    private final EditText edDate;
    private final EditText edLoc;
        private final CheckBox cbFrame;
    private Listener listener;
    private final float d;

    SettingsPanel(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        setVisibility(GONE);
        setBackgroundColor(0xC4000000);
        setClickable(true);   // swallow taps so the HUD behind stays inert
        setFocusable(true);

        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2141719);
        bg.setCornerRadius(dp(10));
        bg.setStroke(Math.max(1, Math.round(dp(1))), 0x33FFFFFF);
        card.setBackground(bg);
        card.setPadding(ip(dp(16)), ip(dp(12)), ip(dp(16)), ip(dp(12)));

        TextView title = new TextView(c);
        title.setText("照片信息");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        card.addView(title);

        TextView hint = new TextView(c);
        hint.setText("这些内容会印在照片下方，留空则不显示该项");
        hint.setTextColor(0x99FFFFFF);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        hint.setPadding(0, ip(dp(3)), 0, ip(dp(8)));
        card.addView(hint);

        edPhoto = addRow(c, card, "拍摄者", ip(dp(96)));
        edPhoto.setHint("留空 = 不印");
        edDate = addRow(c, card, "日期", 0);
        edDate.setHint("留空 = 拍摄当天");
        edLoc = addRow(c, card, "定位", 0);
        edLoc.setHint("留空 = 不印");

        cbFrame = new CheckBox(c);
        cbFrame.setText("在照片上加相框");
        cbFrame.setTextColor(Color.WHITE);
        cbFrame.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        cbFrame.setPadding(0, ip(dp(6)), 0, ip(dp(2)));
        card.addView(cbFrame);

        LinearLayout buttons = new LinearLayout(c);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        buttons.setPadding(0, ip(dp(8)), 0, 0);

        Button cancel = new Button(c);
        cancel.setText("取消");
        cancel.setAllCaps(false);
        cancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        cancel.setOnClickListener(v -> {
            if (listener != null) {
                listener.onClose();
            }
        });
        buttons.addView(cancel);

        Button save = new Button(c);
        save.setText("保存");
        save.setAllCaps(false);
        save.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        save.setOnClickListener(v -> {
            if (listener != null) {
                listener.onSave();
            }
        });
        buttons.addView(save);
        card.addView(buttons);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Math.round(dp(340)), FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;

        // landscape leaves ~half the screen for the keyboard, so the card has
        // to live in a scroller or the lower fields end up hidden behind it
        LinearLayout holder = new LinearLayout(c);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setGravity(Gravity.CENTER_HORIZONTAL);
        holder.setPadding(ip(dp(10)), ip(dp(12)), ip(dp(10)), ip(dp(12)));
        holder.addView(card, new LinearLayout.LayoutParams(lp.width,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        android.widget.ScrollView scroll = new android.widget.ScrollView(c);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.addView(holder);
        addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private EditText addRow(Context c, LinearLayout parent, String label, int fixedWidth) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, ip(dp(3)), 0, ip(dp(3)));

        TextView tv = new TextView(c);
        tv.setText(label);
        tv.setTextColor(0xCCFFFFFF);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setGravity(Gravity.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                Math.round(dp(68)), FrameLayout.LayoutParams.WRAP_CONTENT);
        row.addView(tv, tlp);

        EditText et = new EditText(c);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        // landscape + a short card: without this the IME takes over the whole
        // screen in extract mode and every tap lands in one big text box
        et.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        et.setTextColor(0xFF101010);
        et.setHintTextColor(0x99000000);
        GradientDrawable f = new GradientDrawable();
        f.setColor(0xFFF2F2F2);
        f.setCornerRadius(dp(4));
        et.setBackground(f);
        et.setPadding(ip(dp(7)), ip(dp(3)), ip(dp(7)), ip(dp(3)));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                fixedWidth > 0 ? fixedWidth : 0, FrameLayout.LayoutParams.WRAP_CONTENT, 1f);
        elp.leftMargin = ip(dp(8));
        row.addView(et, elp);

        parent.addView(row);
        return et;
    }

    void setListener(Listener l) {
        listener = l;
    }

    void open() {
        edPhoto.setText(ShotMeta.photographer);
        edDate.setText(ShotMeta.date);
        edLoc.setText(ShotMeta.location);
        cbFrame.setChecked(ShotMeta.frame);
        setVisibility(VISIBLE);
        edPhoto.clearFocus();
    }

    void close() {
        setVisibility(GONE);
    }

    void apply() {
        ShotMeta.photographer = edPhoto.getText().toString().trim();
        ShotMeta.date = edDate.getText().toString().trim();
        ShotMeta.location = edLoc.getText().toString().trim();
        ShotMeta.frame = cbFrame.isChecked();
    }

    private float dp(float v) {
        return v * d;
    }

    private int ip(float px) {
        return Math.round(px);
    }
}
