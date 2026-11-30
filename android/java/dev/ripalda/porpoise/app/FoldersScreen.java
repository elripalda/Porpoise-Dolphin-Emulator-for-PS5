/* Porpoise for Android: game folders. Where Porpoise looks by itself, the
 * folders you added (Android's own folder picker), and removing them.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public final class FoldersScreen extends Screen {
    private LinearLayout mList;

    FoldersScreen(LauncherActivity a) {
        super(a);
    }

    @Override
    protected View build() {
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dpi(a, a.wide() ? 28 : 16);
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(side, Ui.dpi(a, 10), side, Ui.dpi(a, 10));
        ImageView back = new ImageView(a);
        back.setImageDrawable(new Icon(Icon.Kind.BACK, Ui.TEXT));
        int bp = Ui.dpi(a, 10);
        back.setPadding(bp, bp, bp, bp);
        back.setBackground(Ui.pressable(a, Ui.glass(a, 999), 999));
        back.setFocusable(true);
        back.setContentDescription("Back");
        back.setOnClickListener(v -> a.pop());
        Ui.focusRing(back, 999);
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dpi(a, 44), Ui.dpi(a, 44)));
        TextView title = Ui.text(a, "Game Folders", 24, Ui.TEXT, Ui.extra());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.leftMargin = Ui.dpi(a, 14);
        bar.addView(title, lp);
        TextView add = Ui.button(a, "Add Folder", true);
        add.setOnClickListener(v -> a.pickFolder());
        Ui.focusRing(add, 999);
        bar.addView(add, new LinearLayout.LayoutParams(-2, Ui.dpi(a, 44)));
        root.addView(bar);

        ScrollView sv = new ScrollView(a);
        mList = new LinearLayout(a);
        mList.setOrientation(LinearLayout.VERTICAL);
        mList.setPadding(side, 0, side, side);
        sv.addView(mList);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        fill();
        return root;
    }

    private void fill() {
        mList.removeAllViews();
        mList.addView(heading("Your Folders"));
        List<String> folders = a.settings().ini().getAll("folder");
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.glass(a, 20));
        card.setPadding(0, Ui.dpi(a, 6), 0, Ui.dpi(a, 6));
        if (folders.isEmpty())
            card.addView(line("None Yet", "Add a folder with your games in it: Porpoise searches it four folders deep.", null));
        for (final String f : folders)
            card.addView(line(f.substring(f.lastIndexOf('/') + 1), f, () -> {
                List<String> left = new ArrayList<>(a.settings().ini().getAll("folder"));
                left.remove(f);
                a.settings().ini().setAll("folder", left);
                a.library().scan(a.settings());
                fill();
            }));
        mList.addView(card);

        mList.addView(heading("Searched By Itself"));
        LinearLayout auto = new LinearLayout(a);
        auto.setOrientation(LinearLayout.VERTICAL);
        auto.setBackground(Ui.glass(a, 20));
        auto.setPadding(0, Ui.dpi(a, 6), 0, Ui.dpi(a, 6));
        String data = AppFiles.dataLocation(a);
        auto.addView(line("Porpoise Folder", data + "/games", null));
        boolean on = a.settings().ini().getBool("auto_search", true);
        auto.addView(line(on ? "Download, Games, ROMs, GameCube, Wii" : "Find Games By Itself Is Off",
                          on ? "On your phone's storage and on each SD card or USB drive." : "Turn it on in Settings > Library.", null));
        mList.addView(auto);
        if (!AppFiles.hasAllFilesAccess()) {
            TextView files = Ui.button(a, "Allow Access To Your Files", false);
            files.setOnClickListener(v -> a.askForFiles());
            Ui.focusRing(files, 999);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = Ui.dpi(a, 16);
            mList.addView(files, lp);
        }
    }

    private TextView heading(String s) {
        TextView t = Ui.text(a, s.toUpperCase(), 12, Ui.FAINT, Ui.extra());
        t.setLetterSpacing(0.1f);
        t.setPadding(Ui.dpi(a, 6), Ui.dpi(a, 18), 0, Ui.dpi(a, 8));
        return t;
    }

    private View line(String title, String sub, final Runnable remove) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dpi(a, 18);
        row.setPadding(p, Ui.dpi(a, 12), Ui.dpi(a, 8), Ui.dpi(a, 12));
        ImageView icon = new ImageView(a);
        icon.setImageDrawable(new Icon(Icon.Kind.FOLDER, Ui.BLUE));
        row.addView(icon, new LinearLayout.LayoutParams(Ui.dpi(a, 22), Ui.dpi(a, 22)));
        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        text.addView(Ui.text(a, title, 16, Ui.TEXT, Ui.bold()));
        TextView s = Ui.text(a, sub, 13, Ui.SOFT, Ui.regular());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dpi(a, 3);
        text.addView(s, lp);
        lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.leftMargin = Ui.dpi(a, 14);
        row.addView(text, lp);
        if (remove != null) {
            ImageView del = new ImageView(a);
            del.setImageDrawable(new Icon(Icon.Kind.TRASH, Ui.DANGER));
            int bp = Ui.dpi(a, 11);
            del.setPadding(bp, bp, bp, bp);
            del.setBackground(Ui.pressable(a, Ui.solid(a, Color.TRANSPARENT, 999), 999));
            del.setContentDescription("Remove");
            del.setFocusable(true);
            del.setOnClickListener(v -> remove.run());
            Ui.focusRing(del, 999);
            row.addView(del, new LinearLayout.LayoutParams(Ui.dpi(a, 44), Ui.dpi(a, 44)));
        }
        return row;
    }

    @Override
    public void libraryChanged() {
        if (mList != null)
            fill();
    }

    @Override
    public void shown() {
        if (mList != null)
            fill();
    }
}
