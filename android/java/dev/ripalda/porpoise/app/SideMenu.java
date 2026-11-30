/* Porpoise for Android: the side menu. Swipe in from the right edge (or the
 * menu button, or Start on a controller): the library, Console Mode, game
 * folders, Settings, and getting covers again.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.graphics.Color;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class SideMenu extends FrameLayout {
    private final LauncherActivity a;
    private final View mScrim;
    private final LinearLayout mPanel;
    private float mOpen; /* 0 closed .. 1 open */
    private int mTop, mRight, mBottom;

    public SideMenu(LauncherActivity activity) {
        super(activity);
        a = activity;
        mScrim = new View(a);
        mScrim.setBackgroundColor(0xAA000000);
        mScrim.setOnClickListener(v -> close());
        addView(mScrim, new LayoutParams(-1, -1));
        mPanel = new LinearLayout(a);
        mPanel.setOrientation(LinearLayout.VERTICAL);
        mPanel.setBackground(Ui.solid(a, 0xF20A1226, 0));
        mPanel.setClickable(true);
        addView(mPanel, new LayoutParams(panelWidth(), -1, Gravity.END));
        fill();
        apply(0);
    }

    private int panelWidth() {
        int screen = a.getResources().getDisplayMetrics().widthPixels;
        return Math.min(Ui.dpi(a, 320), Math.round(screen * 0.86f));
    }

    void relayout() {
        LayoutParams lp = (LayoutParams) mPanel.getLayoutParams();
        lp.width = panelWidth();
        mPanel.setLayoutParams(lp);
        apply(mOpen);
    }

    void setInsets(int top, int right, int bottom) {
        mTop = top;
        mRight = right;
        mBottom = bottom;
        fill();
    }

    private void fill() {
        mPanel.removeAllViews();
        int pad = Ui.dpi(a, 20);
        mPanel.setPadding(pad, pad + mTop, pad + mRight, pad + mBottom);
        ImageView logo = new ImageView(a);
        logo.setImageResource(a.getResources().getIdentifier("porpoise_logo", "drawable", a.getPackageName()));
        logo.setAdjustViewBounds(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dpi(a, 170), -2);
        lp.bottomMargin = Ui.dpi(a, 22);
        mPanel.addView(logo, lp);
        item(Icon.Kind.GRID, "Library", () -> {
            a.popToRoot();
            if (a.top() instanceof ConsoleScreen)
                a.toggleConsole();
        });
        item(Icon.Kind.CONSOLE, "Console Mode", () -> {
            a.popToRoot();
            if (!(a.top() instanceof ConsoleScreen))
                a.toggleConsole();
        });
        item(Icon.Kind.FOLDER, "Game Folders", () -> a.push(new FoldersScreen(a)));
        item(Icon.Kind.GEAR, "Settings", () -> a.push(new SettingsScreen(a)));
        item(Icon.Kind.REFRESH, "Search For Games Again", () -> {
            a.library().scan(a.settings());
            a.toast("Searching For Games");
        });
        item(Icon.Kind.IMAGE, "Get Covers And Game Info", () -> {
            a.library().fetchArt(a.settings(), true);
            a.toast("Getting Covers From GameTDB");
        });
        View spacer = new View(a);
        mPanel.addView(spacer, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView ver = Ui.text(a, "Porpoise For Android " + version(), 12, Ui.FAINT, Ui.semi());
        mPanel.addView(ver);
    }

    private String version() {
        try {
            return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private void item(Icon.Kind icon, String label, final Runnable run) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int h = Ui.dpi(a, 14);
        row.setPadding(h, 0, h, 0);
        row.setMinimumHeight(Ui.dpi(a, 52));
        row.setBackground(Ui.pressable(a, Ui.solid(a, Color.TRANSPARENT, 14), 14));
        row.setFocusable(true);
        row.setClickable(true);
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(new Icon(icon, Ui.BLUE));
        row.addView(iv, new LinearLayout.LayoutParams(Ui.dpi(a, 24), Ui.dpi(a, 24)));
        TextView t = Ui.text(a, label, 16, Ui.TEXT, Ui.bold());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Ui.dpi(a, 16);
        row.addView(t, lp);
        row.setOnClickListener(v -> {
            a.tick();
            close();
            run.run();
        });
        Ui.focusRing(row, 14);
        mPanel.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private void apply(float open) {
        mOpen = Math.max(0, Math.min(1, open));
        mPanel.setTranslationX((1 - mOpen) * (mPanel.getLayoutParams().width + Ui.dp(a, 24)));
        mScrim.setAlpha(mOpen);
        setVisibility(mOpen > 0.001f ? VISIBLE : GONE);
    }

    public boolean isOpen() {
        return mOpen > 0.5f;
    }

    public void open() {
        setVisibility(VISIBLE);
        animateTo(1);
        mPanel.postDelayed(() -> {
            if (mPanel.getChildCount() > 1)
                mPanel.getChildAt(1).requestFocus();
        }, 60);
    }

    public void close() {
        animateTo(0);
    }

    private void animateTo(float target) {
        android.animation.ValueAnimator an = android.animation.ValueAnimator.ofFloat(mOpen, target);
        an.setDuration(200);
        an.setInterpolator(new android.view.animation.DecelerateInterpolator());
        an.addUpdateListener(v -> apply((float) v.getAnimatedValue()));
        an.start();
    }

    /* The finger's pull from the edge (pixels). */
    void drag(float dx) {
        setVisibility(VISIBLE);
        apply(dx / mPanel.getLayoutParams().width);
    }

    void release(float dx) {
        if (dx > mPanel.getLayoutParams().width * 0.3f)
            open();
        else
            close();
    }

    boolean key(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_BACK) {
            close();
            return true;
        }
        return false;
    }

    /* Swipe the open menu back out to the right. */
    private float mDownX = -1;

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN)
            mDownX = e.getX();
        else if (e.getActionMasked() == MotionEvent.ACTION_MOVE && mDownX >= 0 && e.getX() - mDownX > Ui.dp(a, 18))
            return true;
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (mDownX < 0)
            return super.onTouchEvent(e);
        float dx = e.getX() - mDownX;
        switch (e.getActionMasked()) {
        case MotionEvent.ACTION_MOVE:
            apply(1 - dx / mPanel.getLayoutParams().width);
            return true;
        case MotionEvent.ACTION_UP:
        case MotionEvent.ACTION_CANCEL:
            if (dx > mPanel.getLayoutParams().width * 0.25f)
                close();
            else
                open();
            mDownX = -1;
            return true;
        default:
            return super.onTouchEvent(e);
        }
    }
}
