/* Porpoise for Android: the first start. The app's files are unpacked (with a
 * progress bar, once per version), then the one question Android needs:
 * access to your files, for a Porpoise folder you can reach.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class SetupScreen extends Screen {
    private TextView mStatus;
    private Bar mBar;
    private LinearLayout mAsk;
    private boolean mUnpacked, mAsked;

    SetupScreen(LauncherActivity a) {
        super(a);
    }

    /* A thin blue progress bar. */
    static final class Bar extends View {
        float value;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Bar(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas c) {
            float r = getHeight() / 2f;
            p.setColor(0x26FFFFFF);
            c.drawRoundRect(new RectF(0, 0, getWidth(), getHeight()), r, r, p);
            p.setColor(Ui.BLUE);
            c.drawRoundRect(new RectF(0, 0, Math.max(getHeight(), getWidth() * value), getHeight()), r, r, p);
        }
    }

    @Override
    protected View build() {
        FrameLayout root = new FrameLayout(a);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.dpi(a, 28);
        col.setPadding(pad, pad, pad, pad);

        ImageView logo = new ImageView(a);
        logo.setImageResource(a.getResources().getIdentifier("porpoise_logo", "drawable", a.getPackageName()));
        logo.setAdjustViewBounds(true);
        col.addView(logo, new LinearLayout.LayoutParams(Ui.dpi(a, 260), -2));

        TextView welcome = Ui.text(a, "Welcome To Porpoise", 26, Ui.TEXT, Ui.extra());
        welcome.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.dpi(a, 26);
        col.addView(welcome, lp);
        TextView sub = Ui.text(a, "Your GameCube And Wii Games, Powered By Dolphin", 15, Ui.SOFT, Ui.semi());
        sub.setGravity(Gravity.CENTER);
        lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.dpi(a, 8);
        col.addView(sub, lp);

        mBar = new Bar(a);
        lp = new LinearLayout.LayoutParams(Ui.dpi(a, 260), Ui.dpi(a, 6));
        lp.topMargin = Ui.dpi(a, 34);
        col.addView(mBar, lp);
        mStatus = Ui.text(a, "Getting Porpoise Ready", 14, Ui.SOFT, Ui.semi());
        lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.dpi(a, 12);
        col.addView(mStatus, lp);

        /* The files question, shown once the files are in. */
        mAsk = new LinearLayout(a);
        mAsk.setOrientation(LinearLayout.VERTICAL);
        mAsk.setBackground(Ui.glass(a, 22));
        int ip = Ui.dpi(a, 22);
        mAsk.setPadding(ip, ip, ip, ip);
        mAsk.setVisibility(View.GONE);
        TextView t = Ui.text(a, "Allow Access To Your Files", 19, Ui.TEXT, Ui.extra());
        mAsk.addView(t);
        TextView b = Ui.text(a, "Porpoise keeps your games, saves and screenshots in a Porpoise folder on your "
            + "phone, and plays games from any folder or SD card. Android asks you to allow this once.\n\n"
            + "Without it, Porpoise still works and keeps everything in its own app folder.", 14, Ui.SOFT, Ui.regular());
        b.setLineSpacing(0, 1.2f);
        lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dpi(a, 10);
        mAsk.addView(b, lp);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.END);
        TextView later = Ui.button(a, "Not Now", false);
        TextView allow = Ui.button(a, "Allow", true);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
        bl.leftMargin = Ui.dpi(a, 10);
        row.addView(later, bl);
        row.addView(allow, bl);
        lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dpi(a, 18);
        mAsk.addView(row, lp);
        later.setOnClickListener(v -> finish());
        allow.setOnClickListener(v -> {
            mAsked = true;
            a.askForFiles();
        });
        Ui.focusRing(later, 999);
        Ui.focusRing(allow, 999);
        lp = new LinearLayout.LayoutParams(Math.min(Ui.dpi(a, 520), a.getResources().getDisplayMetrics().widthPixels - pad * 2), -2);
        lp.topMargin = Ui.dpi(a, 30);
        col.addView(mAsk, lp);

        android.widget.ScrollView scroll = new android.widget.ScrollView(a);
        scroll.setFillViewport(true);
        FrameLayout center = new FrameLayout(a);
        center.addView(col, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        scroll.addView(center, new FrameLayout.LayoutParams(-1, -1));
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        return root;
    }

    @Override
    public void shown() {
        if (!mUnpacked && mStatus.getTag() == null) {
            mStatus.setTag("running");
            new Thread(() -> {
                final boolean ok = AppFiles.unpacked(a) || AppFiles.unpack(a, (d, n) -> a.runOnUiThread(() -> {
                    mBar.value = n > 0 ? d / (float) n : 0;
                    mBar.invalidate();
                }));
                a.runOnUiThread(() -> {
                    mUnpacked = true;
                    mBar.value = 1;
                    mBar.invalidate();
                    mStatus.setText(ok ? "Ready" : "Some Files Didn't Unpack: Try Starting Porpoise Again");
                    if (AppFiles.hasAllFilesAccess())
                        finish();
                    else
                        mAsk.setVisibility(View.VISIBLE);
                });
            }).start();
        } else if (mUnpacked && mAsked) {
            finish(); /* back from Android's page, allowed or not */
        }
    }

    private void finish() {
        AppFiles.chooseData(a);
        a.ready();
    }
}
