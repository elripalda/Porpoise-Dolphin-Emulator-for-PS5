/* Porpoise for Android: Console Mode. The cover flow, the chosen game's name
 * and details, filters on L1 / R1, and the buttons along the bottom in the
 * controller's own names. For controllers, handhelds and TVs; a finger works
 * too (fling the covers, tap the middle one for its page).
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

public final class ConsoleScreen extends Screen {
    private static int sFilter = 0;
    private static String sSelectedKey;
    private static final String[] FILTERS = {"All Games", "Recently Played", "GameCube", "Wii", "Favourites"};
    private CoverFlow mFlow;
    private TextView mTitle, mMeta, mFilter, mClock, mEmpty;
    private LinearLayout mHints;
    private List<Game> mGames = new ArrayList<>();
    private final Runnable mTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            if (mClock != null)
                mClock.postDelayed(this, 20000);
        }
    };

    ConsoleScreen(LauncherActivity a) {
        super(a);
    }

    @Override
    public boolean console() {
        return true;
    }

    private ImageView iconButton(Icon.Kind kind, String what, View.OnClickListener click) {
        ImageView b = new ImageView(a);
        b.setImageDrawable(new Icon(kind, Ui.TEXT));
        int p = Ui.dpi(a, 11);
        b.setPadding(p, p, p, p);
        b.setBackground(Ui.pressable(a, Ui.glass(a, 999), 999));
        b.setContentDescription(what);
        b.setFocusable(false);
        b.setOnClickListener(v -> {
            a.tick();
            click.onClick(v);
        });
        return b;
    }

    @Override
    protected View build() {
        final Context c = a;
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dpi(c, a.wide() ? 36 : 18);

        LinearLayout bar = new LinearLayout(c);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(side, Ui.dpi(c, 12), side, 0);
        ImageView logo = new ImageView(c);
        logo.setImageResource(c.getResources().getIdentifier("porpoise_logo", "drawable", c.getPackageName()));
        logo.setAdjustViewBounds(true);
        bar.addView(logo, new LinearLayout.LayoutParams(-2, Ui.dpi(c, 30)));
        bar.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
        mClock = Ui.text(c, "", 16, Ui.TEXT, Ui.bold());
        bar.addView(mClock);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(Ui.dpi(c, 44), Ui.dpi(c, 44));
        bl.leftMargin = Ui.dpi(c, 12);
        bar.addView(iconButton(Icon.Kind.GRID, "Library", v -> a.toggleConsole()), bl);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(Ui.dpi(c, 44), Ui.dpi(c, 44));
        gl.leftMargin = Ui.dpi(c, 8);
        bar.addView(iconButton(Icon.Kind.GEAR, "Settings", v -> a.push(new SettingsScreen(a))), gl);
        root.addView(bar);

        mFilter = Ui.text(c, "", 15, Ui.BLUE, Ui.extra());
        mFilter.setGravity(Gravity.CENTER);
        mFilter.setPadding(0, Ui.dpi(c, 6), 0, 0);
        mFilter.setOnClickListener(v -> filter(1));
        root.addView(mFilter, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout stage = new FrameLayout(c);
        mFlow = new CoverFlow(c, a.library());
        mFlow.setListener(new CoverFlow.Listener() {
            @Override
            public void chosen(int index) {
                a.tick();
                describe();
            }

            @Override
            public void tappedCentre(int index) {
                if (index >= 0 && index < mGames.size())
                    a.push(new GameScreen(a, mGames.get(index)));
            }
        });
        stage.addView(mFlow, new FrameLayout.LayoutParams(-1, -1));
        mEmpty = Ui.text(c, "No Games Yet: Add Some In Game Folders", 18, Ui.SOFT, Ui.bold());
        mEmpty.setGravity(Gravity.CENTER);
        stage.addView(mEmpty, new FrameLayout.LayoutParams(-1, -1));
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));

        mTitle = Ui.text(c, "", a.wide() ? 30 : 24, Ui.TEXT, Ui.extra());
        mTitle.setGravity(Gravity.CENTER);
        mTitle.setMaxLines(2);
        mTitle.setPadding(side, 0, side, 0);
        root.addView(mTitle, new LinearLayout.LayoutParams(-1, -2));
        mMeta = Ui.text(c, "", 14, Ui.SOFT, Ui.semi());
        mMeta.setGravity(Gravity.CENTER);
        mMeta.setPadding(side, Ui.dpi(c, 6), side, 0);
        root.addView(mMeta, new LinearLayout.LayoutParams(-1, -2));

        mHints = new LinearLayout(c);
        mHints.setGravity(Gravity.CENTER);
        mHints.setPadding(side, Ui.dpi(c, 14), side, Ui.dpi(c, 16));
        root.addView(mHints, new LinearLayout.LayoutParams(-1, -2));
        load();
        return root;
    }

    /* The controller's own names: PlayStation shapes, else Xbox letters. */
    private boolean playStation() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d != null && LauncherActivity.fromController(d)) {
                String n = d.getName().toLowerCase();
                if (n.contains("dualsense") || n.contains("dualshock") || n.contains("wireless controller") || n.contains("playstation"))
                    return true;
            }
        }
        return false;
    }

    private void hints() {
        mHints.removeAllViews();
        boolean ps = playStation();
        hint(ps ? "✕" : "A", "Play", () -> play());
        hint(ps ? "△" : "Y", "Details", () -> details());
        hint(ps ? "□" : "X", "Favourite", () -> favourite());
        hint(ps ? "L1 R1" : "LB RB", "Filter", () -> filter(1));
        hint(ps ? "Options" : "Menu", "Menu", () -> a.menu().open());
    }

    private void hint(String glyph, String label, Runnable tap) {
        LinearLayout h = new LinearLayout(a);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(Ui.dpi(a, 6), Ui.dpi(a, 4), Ui.dpi(a, 10), Ui.dpi(a, 4));
        h.setBackground(Ui.pressable(a, Ui.glass(a, 999), 999));
        h.setOnClickListener(v -> tap.run());
        TextView g = Ui.text(a, glyph, 13, Ui.NIGHT, Ui.extra());
        g.setGravity(Gravity.CENTER);
        g.setPadding(Ui.dpi(a, 8), 0, Ui.dpi(a, 8), 0);
        g.setBackground(Ui.solid(a, Ui.TEXT, 999));
        g.setMinWidth(Ui.dpi(a, 26));
        h.addView(g, new LinearLayout.LayoutParams(-2, Ui.dpi(a, 26)));
        TextView t = Ui.text(a, label, 14, Ui.TEXT, Ui.bold());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Ui.dpi(a, 8);
        h.addView(t, lp);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-2, -2);
        hl.leftMargin = Ui.dpi(a, 5);
        hl.rightMargin = Ui.dpi(a, 5);
        mHints.addView(h, hl);
    }

    private void load() {
        Library lib = a.library();
        switch (sFilter) {
        case 1:
            mGames = lib.recent(60);
            break;
        case 2:
            mGames = lib.view(Library.Show.GAMECUBE, Library.Sort.TITLE, "");
            break;
        case 3:
            mGames = lib.view(Library.Show.WII, Library.Sort.TITLE, "");
            break;
        case 4:
            mGames = lib.view(Library.Show.FAVOURITES, Library.Sort.TITLE, "");
            break;
        default:
            mGames = lib.view(Library.Show.ALL, Library.Sort.TITLE, "");
            break;
        }
        int select = 0;
        for (int i = 0; i < mGames.size(); ++i)
            if (mGames.get(i).key.equals(sSelectedKey))
                select = i;
        mFlow.setGames(mGames, select);
        mFilter.setText("‹  " + FILTERS[sFilter] + "  ›");
        mEmpty.setVisibility(mGames.isEmpty() ? View.VISIBLE : View.GONE);
        describe();
        hints();
    }

    private Game chosen() {
        int i = mFlow.selected();
        return i >= 0 && i < mGames.size() ? mGames.get(i) : null;
    }

    private void describe() {
        Game g = chosen();
        if (g == null) {
            mTitle.setText("");
            mMeta.setText("");
            a.backdrop().setArt(null);
            return;
        }
        sSelectedKey = g.key;
        mTitle.setText(g.title);
        StringBuilder m = new StringBuilder(g.platformLabel());
        if (!g.region.isEmpty())
            m.append("  •  ").append(g.region);
        if (g.playSeconds > 0)
            m.append("  •  ").append(g.playTime()).append(" Played");
        if (g.favourite)
            m.append("  •  ★ Favourite");
        mMeta.setText(m);
        a.backdrop().setArt(Backdrop.blurSource(a.library().cover(g, 300)));
    }

    private void play() {
        Game g = chosen();
        if (g != null)
            a.play(g);
    }

    private void details() {
        Game g = chosen();
        if (g != null)
            a.push(new GameScreen(a, g));
    }

    private void favourite() {
        Game g = chosen();
        if (g == null)
            return;
        boolean fav = a.library().toggleFavourite(g);
        a.toast(fav ? "Added To Favourites" : "Removed From Favourites");
        describe();
    }

    private void filter(int by) {
        sFilter = (sFilter + by + FILTERS.length) % FILTERS.length;
        sSelectedKey = null;
        a.tick();
        load();
    }

    private void updateClock() {
        if (mClock == null)
            return;
        String time = DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date());
        Intent bat = a.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int level = bat == null ? -1 : bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = bat == null ? 100 : bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        mClock.setText(level >= 0 ? time + "   " + Math.round(level * 100f / scale) + "%" : time);
    }

    @Override
    public void shown() {
        load();
        mClock.removeCallbacks(mTick);
        mTick.run();
    }

    @Override
    public void hidden() {
        if (mClock != null)
            mClock.removeCallbacks(mTick);
    }

    @Override
    public void libraryChanged() {
        if (mFlow != null)
            load();
    }

    @Override
    public void coverArrived(String key) {
        if (mFlow != null) {
            mFlow.invalidate();
            Game g = chosen();
            if (g != null && g.key.equals(key))
                describe();
        }
    }

    @Override
    public boolean key(int code, KeyEvent e) {
        switch (code) {
        case KeyEvent.KEYCODE_DPAD_LEFT:
            mFlow.step(-1);
            return true;
        case KeyEvent.KEYCODE_DPAD_RIGHT:
            mFlow.step(1);
            return true;
        case KeyEvent.KEYCODE_DPAD_UP:
            filter(-1);
            return true;
        case KeyEvent.KEYCODE_DPAD_DOWN:
            filter(1);
            return true;
        case KeyEvent.KEYCODE_BUTTON_L1:
            filter(-1);
            return true;
        case KeyEvent.KEYCODE_BUTTON_R1:
            filter(1);
            return true;
        case KeyEvent.KEYCODE_BUTTON_L2:
            mFlow.step(-8);
            return true;
        case KeyEvent.KEYCODE_BUTTON_R2:
            mFlow.step(8);
            return true;
        case KeyEvent.KEYCODE_BUTTON_A:
        case KeyEvent.KEYCODE_DPAD_CENTER:
        case KeyEvent.KEYCODE_ENTER:
            play();
            return true;
        case KeyEvent.KEYCODE_BUTTON_Y:
            details();
            return true;
        case KeyEvent.KEYCODE_BUTTON_X:
            favourite();
            return true;
        case KeyEvent.KEYCODE_BUTTON_B:
            return true; /* (not out of the app by accident) */
        case KeyEvent.KEYCODE_BUTTON_SELECT:
            a.toggleConsole();
            return true;
        default:
            return false;
        }
    }
}
