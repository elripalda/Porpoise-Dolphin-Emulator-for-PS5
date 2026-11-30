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

import java.io.File;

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

        /* Its own settings and cheats, and Big Picture Mode. */
        LinearLayout more = new LinearLayout(c);
        more.setGravity(Gravity.CENTER_VERTICAL);
        more.addView(chip("Game Settings And Cheats", Icon.Kind.GEAR, () -> a.push(new SettingsScreen(a, mGame))),
                     new LinearLayout.LayoutParams(-2, Ui.dpi(c, 44)));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-2, Ui.dpi(c, 44));
        ml.leftMargin = Ui.dpi(c, 8);
        more.addView(chip("Big Picture", Icon.Kind.CONSOLE, a::bigPicture), ml);
        android.widget.HorizontalScrollView moreScroll = new android.widget.HorizontalScrollView(c);
        moreScroll.setHorizontalScrollBarEnabled(false);
        moreScroll.addView(more);
        lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dpi(c, 10);
        info.addView(moreScroll, lp);

        if (!mGame.synopsis.isEmpty()) {
            TextView syn = Ui.text(c, mGame.synopsis, 15, Ui.SOFT, Ui.regular());
            syn.setLineSpacing(0, 1.25f);
            lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Ui.dpi(c, 22);
            info.addView(syn, lp);
        }

        states(info);
        shots(info);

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

    private TextView chip(String label, Icon.Kind icon, Runnable run) {
        TextView b = Ui.button(a, label, false);
        b.setTextSize(14);
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(sized(new Icon(icon, Ui.BLUE), 16), null, null, null);
        b.setCompoundDrawablePadding(Ui.dpi(a, 8));
        b.setPadding(Ui.dpi(a, 16), 0, Ui.dpi(a, 18), 0);
        b.setOnClickListener(v -> {
            a.tick();
            run.run();
        });
        Ui.focusRing(b, 999);
        return b;
    }

    private TextView heading(LinearLayout into, String text) {
        TextView h = Ui.text(a, text, 18, Ui.TEXT, Ui.extra());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dpi(a, 24);
        lp.bottomMargin = Ui.dpi(a, 10);
        into.addView(h, lp);
        return h;
    }

    /* ---- Save states: the three slots, each with its picture; a tap plays from there ---- */

    private void states(LinearLayout into) {
        File dir = new File(new File(AppFiles.data(a), "states"), mGame.key);
        LinearLayout row = new LinearLayout(a);
        boolean any = false;
        java.text.DateFormat df = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT);
        for (int i = 1; i <= 3; ++i) {
            final int slot = i;
            File state = new File(dir, "slot" + i + ".state"), pic = new File(dir, "slot" + i + ".png");
            boolean used = state.length() > 0;
            any |= used;
            LinearLayout card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(Ui.pressable(a, Ui.glass(a, 16), 16));
            int p = Ui.dpi(a, 8);
            card.setPadding(p, p, p, Ui.dpi(a, 10));
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.solid(a, 0xFF0B1324, 10));
            iv.setClipToOutline(true);
            if (used && pic.exists())
                iv.setImageBitmap(thumb(pic, Ui.dpi(a, 200)));
            card.addView(iv, new LinearLayout.LayoutParams(-1, Ui.dpi(a, 72)));
            TextView t = Ui.text(a, "Slot " + i, 14, Ui.TEXT, Ui.bold());
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
            tl.topMargin = Ui.dpi(a, 8);
            card.addView(t, tl);
            card.addView(Ui.text(a, used ? df.format(new java.util.Date(state.lastModified())) : "Empty", 12, Ui.SOFT, Ui.regular()));
            card.setFocusable(used);
            card.setClickable(used);
            card.setAlpha(used ? 1f : 0.5f);
            if (used)
                card.setOnClickListener(v -> a.play(mGame, slot));
            Ui.focusRing(card, 16);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 1)
                cl.leftMargin = Ui.dpi(a, 10);
            row.addView(card, cl);
        }
        if (!any)
            return; /* none yet: saving is in the in-game menu */
        heading(into, "Save States");
        into.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    /* ---- Screenshots: the game's, newest first; a tap shows one big ---- */

    private void shots(LinearLayout into) {
        File dir = new File(new File(AppFiles.data(a), "screenshots"), mGame.key);
        File[] files = dir.listFiles((d, n) -> n.endsWith(".png"));
        if (files == null || files.length == 0)
            return;
        java.util.Arrays.sort(files, (x, y) -> y.getName().compareTo(x.getName()));
        heading(into, "Screenshots");
        LinearLayout row = new LinearLayout(a);
        for (int i = 0; i < files.length && i < 30; ++i) {
            final File f = files[i];
            File t = new File(new File(dir, ".thumbs"), f.getName());
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.solid(a, 0xFF0B1324, 12));
            iv.setClipToOutline(true);
            iv.setImageBitmap(thumb(t.exists() ? t : f, Ui.dpi(a, 240)));
            iv.setFocusable(true);
            iv.setClickable(true);
            iv.setForeground(Ui.pressable(a, null, 12));
            iv.setOnClickListener(v -> view(f));
            Ui.focusRing(iv, 12);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dpi(a, 168), Ui.dpi(a, 96));
            if (i > 0)
                lp.leftMargin = Ui.dpi(a, 10);
            row.addView(iv, lp);
        }
        android.widget.HorizontalScrollView sc = new android.widget.HorizontalScrollView(a);
        sc.setHorizontalScrollBarEnabled(false);
        sc.addView(row);
        into.addView(sc, new LinearLayout.LayoutParams(-1, -2));
    }

    private void view(File f) {
        final android.app.Dialog d = new android.app.Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setBackgroundColor(0xFF000000);
        iv.setImageBitmap(thumb(f, a.getResources().getDisplayMetrics().widthPixels));
        iv.setOnClickListener(v -> d.dismiss());
        d.setContentView(iv);
        d.show();
    }

    private static android.graphics.Bitmap thumb(File f, int width) {
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeFile(f.getPath(), o);
        int sample = 1;
        while (o.outWidth / (sample * 2) >= width)
            sample *= 2;
        o = new android.graphics.BitmapFactory.Options();
        o.inSampleSize = sample;
        return android.graphics.BitmapFactory.decodeFile(f.getPath(), o);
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
