/* Porpoise for Android: a game's page. Its cover, Play, Favourite, what
 * GameTDB says about it, and the details: side by side on a wide window,
 * one above the other on a phone held upright.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.content.Context;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class GameScreen extends Screen {
    private final Game mGame;
    private CoverView mCover;
    private TextView mFav;

    GameScreen(LauncherActivity a, Game g) {
        super(a);
        mGame = g;
    }

    @Override
    public boolean console() {
        return true;
    }

    @Override
    protected View build() {
        final Context c = a;
        FrameLayout root = new FrameLayout(c);
        ScrollView scroll = new ScrollView(c);
        scroll.setFillViewport(true);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        final boolean wide = a.getResources().getConfiguration().screenWidthDp >= 600
            && a.getResources().getConfiguration().screenWidthDp > a.getResources().getConfiguration().screenHeightDp * 0.9f;
        int side = Ui.dpi(c, wide ? 32 : 18);

        LinearLayout page = new LinearLayout(c);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(side, Ui.dpi(c, 8), side, Ui.dpi(c, 32));
        scroll.addView(page, new FrameLayout.LayoutParams(-1, -2));

        /* Back. */
        ImageView back = new ImageView(c);
        back.setImageDrawable(new Icon(Icon.Kind.BACK, Ui.TEXT));
        int bp = Ui.dpi(c, 10);
        back.setPadding(bp, bp, bp, bp);
        back.setBackground(Ui.pressable(c, Ui.glass(c, 999), 999));
        back.setContentDescription("Back");
        back.setOnClickListener(v -> a.pop());
        back.setFocusable(true);
        Ui.focusRing(back, 999);
        page.addView(back, new LinearLayout.LayoutParams(Ui.dpi(c, 44), Ui.dpi(c, 44)));

        LinearLayout main = new LinearLayout(c);
        main.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
        mlp.topMargin = Ui.dpi(c, 14);
        page.addView(main, mlp);

        mCover = new CoverView(c);
        mCover.set(mGame, a.library().cover(mGame, Ui.dpi(c, 300)));
        if (mCover != null && a.library().cover(mGame, Ui.dpi(c, 300)) != null)
            a.backdrop().setArt(Backdrop.blurSource(a.library().cover(mGame, Ui.dpi(c, 300))));
        int coverW = wide ? Ui.dpi(c, 240) : Math.min(Ui.dpi(c, 220), (int) (a.getResources().getDisplayMetrics().widthPixels * 0.55f));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(coverW, -2);
        clp.gravity = wide ? Gravity.TOP : Gravity.CENTER_HORIZONTAL;
        main.addView(mCover, clp);

        LinearLayout info = new LinearLayout(c);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ilp = wide ? new LinearLayout.LayoutParams(0, -2, 1) : new LinearLayout.LayoutParams(-1, -2);
        if (wide)
            ilp.leftMargin = Ui.dpi(c, 32);
        else
            ilp.topMargin = Ui.dpi(c, 20);
        main.addView(info, ilp);

        TextView plat = Ui.text(c, mGame.platformLabel().toUpperCase(), 12, mGame.isWii() ? Ui.WII : Ui.GAMECUBE, Ui.extra());
        plat.setLetterSpacing(0.12f);
        info.addView(plat);
        TextView title = Ui.text(c, mGame.title, wide ? 30 : 24, Ui.TEXT, Ui.extra());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dpi(c, 6);
        info.addView(title, lp);
        String sub = join(" • ", mGame.developer, mGame.released.length() >= 4 ? mGame.released.substring(0, 4) : mGame.released,
                          mGame.playSeconds > 0 ? mGame.playTime() + " Played" : "");
        if (!sub.isEmpty()) {
            TextView s = Ui.text(c, sub, 14, Ui.SOFT, Ui.semi());
            lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Ui.dpi(c, 6);
            info.addView(s, lp);
        }

        /* Play and Favourite. */
        LinearLayout buttons = new LinearLayout(c);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        TextView play = Ui.button(c, "Play", true);
        play.setCompoundDrawablesRelativeWithIntrinsicBounds(sized(new Icon(Icon.Kind.PLAY, Ui.NIGHT), 18), null, null, null);
        play.setCompoundDrawablePadding(Ui.dpi(c, 8));
        play.setPadding(Ui.dpi(c, 28), Ui.dpi(c, 12), Ui.dpi(c, 32), Ui.dpi(c, 12));
        play.setOnClickListener(v -> a.play(mGame));
        Ui.focusRing(play, 999);
        buttons.addView(play, new LinearLayout.LayoutParams(-2, Ui.dpi(c, 52)));
        mFav = Ui.button(c, "", false);
        favLabel();
        mFav.setOnClickListener(v -> {
            a.library().toggleFavourite(mGame);
            a.tick();
            favLabel();
        });
        Ui.focusRing(mFav, 999);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-2, Ui.dpi(c, 52));
        fl.leftMargin = Ui.dpi(c, 10);
        buttons.addView(mFav, fl);
        lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dpi(c, 20);
        info.addView(buttons, lp);

        if (!mGame.synopsis.isEmpty()) {
            TextView syn = Ui.text(c, mGame.synopsis, 15, Ui.SOFT, Ui.regular());
            syn.setLineSpacing(0, 1.25f);
            lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Ui.dpi(c, 22);
            info.addView(syn, lp);
        }

        /* The details, in a glass card. */
        GridLayout grid = new GridLayout(c);
        grid.setColumnCount(wide ? 3 : 2);
        grid.setBackground(Ui.glass(c, 18));
        int gp = Ui.dpi(c, 16);
        grid.setPadding(gp, gp, gp, Ui.dpi(c, 4));
        detail(grid, "Game ID", mGame.id);
        detail(grid, "Region", mGame.region);
        detail(grid, "Format", mGame.format);
        detail(grid, "Size", mGame.size());
        detail(grid, "Play Time", mGame.playTime());
        detail(grid, "Publisher", mGame.publisher);
        detail(grid, "Genre", Ui.titleCase(mGame.genre));
        detail(grid, "Players", mGame.players > 0 ? String.valueOf(mGame.players) : "");
        lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dpi(c, 22);
        info.addView(grid, lp);

        TextView path = Ui.text(c, mGame.path, 12, Ui.FAINT, Ui.regular());
        lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dpi(c, 14);
        info.addView(path, lp);
        play.post(play::requestFocus);
        return root;
    }

    private android.graphics.drawable.Drawable sized(android.graphics.drawable.Drawable d, int dpSize) {
        int s = Ui.dpi(a, dpSize);
        d.setBounds(0, 0, s, s);
        return d;
    }

    private void favLabel() {
        mFav.setText(mGame.favourite ? "Favourite" : "Add To Favourites");
        mFav.setCompoundDrawablesRelativeWithIntrinsicBounds(
            sized(new Icon(mGame.favourite ? Icon.Kind.STAR_FULL : Icon.Kind.STAR, Ui.BLUE), 18), null, null, null);
        mFav.setCompoundDrawablePadding(Ui.dpi(a, 8));
    }

    private void detail(GridLayout grid, String label, String value) {
        if (value == null || value.isEmpty())
            return;
        LinearLayout cell = new LinearLayout(a);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setPadding(0, 0, Ui.dpi(a, 16), Ui.dpi(a, 14));
        cell.addView(Ui.text(a, label, 12, Ui.FAINT, Ui.bold()));
        TextView v = Ui.text(a, value, 15, Ui.TEXT, Ui.semi());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.dpi(a, 4);
        cell.addView(v, lp);
        GridLayout.LayoutParams gl = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        gl.width = 0;
        grid.addView(cell, gl);
    }

    private static String join(String sep, String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts)
            if (p != null && !p.isEmpty()) {
                if (b.length() > 0)
                    b.append(sep);
                b.append(p);
            }
        return b.toString();
    }

    @Override
    public void coverArrived(String key) {
        if (mCover != null && key.equals(mGame.key)) {
            android.graphics.Bitmap b = a.library().cover(mGame, Ui.dpi(a, 300));
            mCover.set(mGame, b);
            a.backdrop().setArt(Backdrop.blurSource(b));
        }
    }

    @Override
    public boolean key(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BUTTON_Y) {
            mFav.performClick();
            return true;
        }
        if (code == KeyEvent.KEYCODE_BUTTON_X) {
            a.play(mGame);
            return true;
        }
        return false;
    }
}
