/* Porpoise for Android: the in-game menu, made for a phone. Over the paused
 * game: Resume, save and load states, fast forward, the settings worth
 * changing mid-game, the touch controls' size and look, Restart and Quit.
 * The engine is told what was chosen (Native.menuCommand) and does it on its
 * own thread (porpoise_main.cpp's android_menu_paused).
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.text.DateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import dev.ripalda.porpoise.Native;

public final class GameMenu extends FrameLayout {
    private final Activity a;
    private final Map<String, String> mInfo = new HashMap<>();
    private final Runnable mClosed;
    private boolean mDone;
    private View mFirst; /* Resume: where a controller starts */

    public GameMenu(Activity activity, String info, Runnable closed) {
        super(activity);
        a = activity;
        mClosed = closed;
        Ui.fonts(a);
        for (String line : info.split("\n")) {
            int eq = line.indexOf('=');
            if (eq > 0)
                mInfo.put(line.substring(0, eq), line.substring(eq + 1));
        }
        setBackgroundColor(0xC805080F);
        setClickable(true);
        setFocusable(false);
        build();
    }

    private String info(String k, String def) {
        String v = mInfo.get(k);
        return v == null || v.isEmpty() ? def : v;
    }

    private int num(String k, int def) {
        try {
            return Integer.parseInt(info(k, String.valueOf(def)).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private boolean wide() {
        return a.getResources().getConfiguration().screenWidthDp >= 560;
    }

    private void build() {
        removeAllViews();
        int pad = Ui.dpi(a, 18);
        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        LinearLayout page = new LinearLayout(a);
        page.setOrientation(wide() ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        page.setPadding(pad + Ui.dpi(a, 16), pad, pad + Ui.dpi(a, 16), pad);
        scroll.addView(page, new FrameLayout.LayoutParams(-1, -2));
        addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        /* Left (or top): the game and what to do. */
        LinearLayout left = new LinearLayout(a);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView paused = Ui.text(a, "PAUSED", 12, Ui.BLUE, Ui.extra());
        paused.setLetterSpacing(0.14f);
        left.addView(paused);
        TextView title = Ui.text(a, info("title", "Game"), 22, Ui.TEXT, Ui.extra());
        title.setMaxLines(2);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dpi(a, 4);
        lp.bottomMargin = Ui.dpi(a, 14);
        left.addView(title, lp);
        TextView resume = action(left, "Resume", true, () -> send("resume", true));
        action(left, "Save State", false, () -> slots(true));
        action(left, "Load State", false, () -> slots(false));
        action(left, "Take Screenshot", false, () -> send("shot", false));
        action(left, "Restart Game", false, () -> send("restart", true));
        action(left, "Quit Game", false, () -> send("quit", true));
        LinearLayout.LayoutParams ll = wide() ? new LinearLayout.LayoutParams(Ui.dpi(a, 260), -2) : new LinearLayout.LayoutParams(-1, -2);
        page.addView(left, ll);

        /* Right (or below): the settings, in a glass card. */
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.glass(a, 20));
        card.setPadding(0, Ui.dpi(a, 6), 0, Ui.dpi(a, 6));
        choice(card, "Fast Forward", "ff", new String[] {"Off", "2x", "4x"}, new int[] {1, 2, 4}, ffIndex(), v -> send("ff " + v, false));
        choice(card, "Internal Resolution", "resolution", new String[] {"1x (480p)", "2x (720p)", "3x (1080p)", "4x (1440p)", "5x (1800p)", "6x (4K)"},
               new int[] {1, 2, 3, 4, 5, 6}, num("resolution", 2) - 1, v -> set("resolution", v));
        toggle(card, "Frame Generation", "frame_gen", v -> set("frame_gen", v ? 1 : 0));
        toggle(card, "Dynamic Resolution", "dynamic_res", v -> set("dynamic_res", v ? 1 : 0));
        toggle(card, "Show Frame Rate", "fps_overlay", v -> set("fps_overlay", v ? 1 : 0));
        choice(card, "Screen Filter", "screen_filter",
               new String[] {"Smooth", "Sharp", "Sharpen (CAS)", "CRT", "Arcade CRT", "VHS", "Soft VHS", "8-Bit", "Pocket", "Scanlines",
                             "Shadow Mask", "LCD", "FSR 1", "16-Bit", "NTSC Composite", "Aperture Grille", "Smooth Edges (FXAA)",
                             "Smooth Edges + Sharpen", "FSR 1 + Smooth Edges"},
               null, num("screen_filter", 0), v -> set("screen_filter", v));
        choice(card, "Aspect Ratio", "aspect", new String[] {"Auto", "Force 16:9", "Force 4:3", "Stretch To Fill"}, null,
               num("aspect", 0), v -> set("aspect", v));
        choice(card, "Volume", "volume", new String[] {"0%", "10%", "20%", "30%", "40%", "50%", "60%", "70%", "80%", "90%", "100%"}, null,
               num("volume", 10), v -> set("volume", v));
        if (info("wii", "0").equals("1"))
            choice(card, "Wii Aiming", "wii_pointer", new String[] {"Tilt The Phone Or Controller", "Touch The Screen", "Right Stick"}, null,
                   num("wii_pointer", 0), v -> set("wii_pointer", v));
        toggle(card, "Touch Controls", "touch_controls", v -> touch());
        choice(card, "Touch Control Size", "touch_size", new String[] {"60%", "70%", "80%", "90%", "100%", "110%", "120%", "130%", "140%", "150%", "160%"},
               new int[] {60, 70, 80, 90, 100, 110, 120, 130, 140, 150, 160}, (num("touch_size", 100) - 60) / 10, v -> touch());
        choice(card, "Touch Controls See-Through", "touch_opacity", new String[] {"Faint", "Light", "Medium", "Solid", "Full"},
               new int[] {30, 50, 70, 85, 100}, opacityIndex(), v -> touch());
        LinearLayout.LayoutParams cl = wide() ? new LinearLayout.LayoutParams(0, -2, 1) : new LinearLayout.LayoutParams(-1, -2);
        if (wide())
            cl.leftMargin = Ui.dpi(a, 24);
        else
            cl.topMargin = Ui.dpi(a, 16);
        page.addView(card, cl);
        mFirst = resume;
        resume.post(resume::requestFocus);
    }

    private int ffIndex() {
        int ff = num("ff", 1);
        return ff >= 4 ? 2 : ff >= 2 ? 1 : 0;
    }

    private int opacityIndex() {
        int o = num("touch_opacity", 80);
        int[] v = {30, 50, 70, 85, 100};
        int best = 0;
        for (int i = 0; i < v.length; ++i)
            if (Math.abs(v[i] - o) < Math.abs(v[best] - o))
                best = i;
        return best;
    }

    private TextView action(LinearLayout into, String label, boolean primary, Runnable run) {
        TextView b = Ui.button(a, label, primary);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setPadding(Ui.dpi(a, 22), 0, Ui.dpi(a, 22), 0);
        b.setOnClickListener(v -> run.run());
        Ui.focusRing(b, 999);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dpi(a, 52));
        lp.bottomMargin = Ui.dpi(a, 10);
        into.addView(b, lp);
        return b;
    }

    interface IntSet {
        void to(int v);
    }

    interface BoolSet {
        void to(boolean v);
    }

    private LinearLayout row(LinearLayout card, String title) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dpi(a, 18);
        row.setPadding(p, 0, p, 0);
        row.setMinimumHeight(Ui.dpi(a, 56));
        row.setBackground(Ui.pressable(a, null, 16));
        row.setFocusable(true);
        row.setClickable(true);
        Ui.focusRing(row, 16);
        row.addView(Ui.text(a, title, 16, Ui.TEXT, Ui.bold()), new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private void toggle(LinearLayout card, String title, final String key, final BoolSet set) {
        LinearLayout row = row(card, title);
        final Switch sw = new Switch(a);
        sw.setChecked(info(key, "0").equals("1"));
        sw.setClickable(false);
        sw.setFocusable(false);
        sw.setThumbTintList(new ColorStateList(new int[][] {{android.R.attr.state_checked}, {}}, new int[] {Ui.BLUE, 0xFFB8C2DA}));
        sw.setTrackTintList(new ColorStateList(new int[][] {{android.R.attr.state_checked}, {}}, new int[] {0x8045D5FF, 0x40FFFFFF}));
        row.addView(sw);
        row.setOnClickListener(v -> {
            boolean now = !sw.isChecked();
            sw.setChecked(now);
            mInfo.put(key, now ? "1" : "0");
            set.to(now);
        });
    }

    private void choice(LinearLayout card, final String title, final String key, final String[] labels, final int[] values,
                        int index, final IntSet set) {
        LinearLayout row = row(card, title);
        final int[] at = {Math.max(0, Math.min(labels.length - 1, index))};
        final TextView val = Ui.text(a, labels[at[0]], 14, Ui.BLUE, Ui.bold());
        row.addView(val);
        row.setOnClickListener(v -> Picker.show(a, title, null, labels, at[0], i -> {
            at[0] = i;
            val.setText(labels[i]);
            int value = values == null ? i : values[i];
            mInfo.put(key, String.valueOf(value));
            set.to(value);
        }));
    }

    private void set(String key, int value) {
        send("set " + key + " " + value, false);
    }

    /* The touch controls: everyone's, so kept in settings.ini as well. */
    private void touch() {
        boolean on = info("touch_controls", "1").equals("1");
        int size = num("touch_size", 100), opacity = num("touch_opacity", 80);
        send("touch " + (on ? 1 : 0) + " " + size + " " + opacity, false);
        try {
            Ini ini = new Ini(new File(AppFiles.data(a), "settings.ini"));
            ini.setBool("touch_controls", on);
            ini.setInt("touch_size", size);
            ini.setInt("touch_opacity", opacity);
        } catch (Exception e) {
            /* (this time only) */
        }
    }

    private void send(String command, boolean closes) {
        Native.menuCommand(command);
        if (closes)
            close();
    }

    /* Save or load: the three slots, with when each was saved. */
    private void slots(final boolean save) {
        String[] labels = new String[3];
        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        for (int i = 0; i < 3; ++i) {
            long t = 0;
            try {
                t = Long.parseLong(info("slot" + (i + 1), "0"));
            } catch (NumberFormatException e) {
                t = 0;
            }
            labels[i] = "Slot " + (i + 1) + "   " + (t > 0 ? df.format(new Date(t * 1000)) : "Empty");
        }
        Picker.show(a, save ? "Save State" : "Load State", save ? "Saves where you are, to come back to any time." : null, labels, -1, i -> {
            if (!save && labels[i].endsWith("Empty")) {
                android.widget.Toast.makeText(a, "Nothing Saved In Slot " + (i + 1), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            send((save ? "save " : "load ") + (i + 1), false);
            if (save)
                mInfo.put("slot" + (i + 1), String.valueOf(System.currentTimeMillis() / 1000));
        });
    }

    /* From the engine: a state saved or loaded. */
    public void event(String e) {
        String[] p = e.split(" ");
        if (p.length < 3)
            return;
        boolean ok = p[2].equals("1");
        if (p[0].equals("shot")) {
            android.widget.Toast.makeText(a, ok ? "Screenshot Saved: It's On The Game's Page" : "Couldn't Take A Screenshot",
                                          android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        String what = p[0].equals("saved") ? (ok ? "Saved To Slot " : "Couldn't Save To Slot ")
                                           : (ok ? "Loaded Slot " : "Couldn't Load Slot ");
        android.widget.Toast.makeText(a, what + p[1], android.widget.Toast.LENGTH_SHORT).show();
        if (p[0].equals("loaded") && ok)
            close();
    }

    public void close() {
        if (mDone)
            return;
        mDone = true;
        ViewGroup parent = (ViewGroup) getParent();
        if (parent != null)
            parent.removeView(this);
        if (mClosed != null)
            mClosed.run();
    }

    /* A controller's first press: onto Resume (the game had the focus). */
    public void focusFirst() {
        if (mFirst != null && !hasFocus())
            mFirst.requestFocus();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_BUTTON_A) {
            /* A presses what's chosen, as Enter does. */
            View f = findFocus();
            if (e.getAction() == KeyEvent.ACTION_UP && f != null)
                f.performClick();
            return true;
        }
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_BUTTON_START) {
            if (e.getAction() == KeyEvent.ACTION_UP)
                send("resume", true);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    protected void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        build(); /* turned or unfolded: laid out again */
    }

    static int transparent() {
        return Color.TRANSPARENT;
    }
}
