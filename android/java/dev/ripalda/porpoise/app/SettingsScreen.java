/* Porpoise for Android: Settings. The engine's settings (the same file and
 * keys as on the PS5 and Windows: what a game reads when it starts) and the
 * app's own. On a wide window the sections sit in a rail on the left; on a
 * phone they're a list, each opening its own page.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public final class SettingsScreen extends Screen {
    /* A row: a toggle, a choice, or something to do. */
    static final class Row {
        String title, help, key;
        boolean app;          /* the app's own setting (not the engine's file) */
        boolean toggle;
        boolean def;
        String[] options;
        int offset, defIndex; /* options[i] is the value offset + i */
        Runnable action;
        String value;         /* an action's line on the right */
    }

    static final class Section {
        String name;
        Icon.Kind icon;
        List<Row> rows = new ArrayList<>();

        Section(String n, Icon.Kind i) {
            name = n;
            icon = i;
        }

        Section toggle(String key, String title, String help, boolean def) {
            Row r = new Row();
            r.key = key;
            r.title = title;
            r.help = help;
            r.toggle = true;
            r.def = def;
            rows.add(r);
            return this;
        }

        Section appToggle(String key, String title, String help, boolean def) {
            toggle(key, title, help, def);
            rows.get(rows.size() - 1).app = true;
            return this;
        }

        Section choice(String key, String title, String help, int offset, int def, String... options) {
            Row r = new Row();
            r.key = key;
            r.title = title;
            r.help = help;
            r.options = options;
            r.offset = offset;
            r.defIndex = def;
            rows.add(r);
            return this;
        }

        Section appChoice(String key, String title, String help, int def, String... options) {
            choice(key, title, help, 0, def, options);
            rows.get(rows.size() - 1).app = true;
            return this;
        }

        Section action(String title, String help, String value, Runnable run) {
            Row r = new Row();
            r.title = title;
            r.help = help;
            r.value = value;
            r.action = run;
            rows.add(r);
            return this;
        }
    }

    private final List<Section> mSections = new ArrayList<>();
    private int mSection = -1; /* the page open on a phone; the rail's choice on a wide window */
    private FrameLayout mBody;

    SettingsScreen(LauncherActivity a) {
        super(a);
        define();
    }

    private void define() {
        mSections.clear();
        mSections.add(new Section("Library", Icon.Kind.GRID)
            .toggle("auto_search", "Find Games By Itself",
                    "Looks in the Porpoise folder, Download, Games and ROMs, on your phone and on SD cards.", true)
            .action("Game Folders", "Folders of your own for Porpoise to search.", "", () -> a.push(new FoldersScreen(a)))
            .toggle("download_covers", "Download Covers", "Box art from GameTDB.com while you're online.", true)
            .toggle("download_info", "Download Game Info", "Descriptions, developers and dates from GameTDB.com.", true)
            .appChoice("cover_size", "Cover Size", "How big the covers are in the library.", 1, "Small", "Medium", "Large")
            .action("Get Covers And Game Info Now", "Downloads what's missing, and looks again for art GameTDB lacked.", "",
                    () -> {
                        a.library().fetchArt(a.settings(), true);
                        a.toast("Getting Covers From GameTDB");
                    }));
        mSections.add(new Section("Graphics", Icon.Kind.IMAGE)
            .choice("resolution", "Internal Resolution",
                    "How sharp games render. Higher is sharper and works the phone harder: 2x suits most phones.", 1, 1,
                    "1x (480p)", "2x (720p)", "3x (1080p)", "4x (1440p)", "5x (1800p)", "6x (4K)")
            .toggle("dynamic_res", "Dynamic Resolution",
                    "The resolution steps down while the phone holds a game back, and back up when it can.", false)
            .choice("aspect", "Aspect Ratio", "The picture's shape. Auto follows the game; Stretch fills the screen.", 0, 0,
                    "Auto", "Force 16:9", "Force 4:3", "Stretch To Fill")
            .choice("wide", "Widescreen",
                    "Auto: 16:9 for games with a widescreen code or option. On: Dolphin's widescreen hack for the rest too. "
                        + "Universal: Porpoise widens the 3D view where it can.",
                    0, 0, "Auto", "On", "Off", "Universal (Beta)")
            .choice("anisotropy", "Anisotropic Filtering", "Sharper textures on floors and walls seen at an angle.", 0, 2,
                    "1x", "2x", "4x", "8x", "16x")
            .choice("antialiasing", "Anti-Aliasing", "Smooths jagged edges. SSAA is the sharpest and the heaviest.", 0, 0,
                    "Off", "2x MSAA", "4x MSAA", "8x MSAA", "2x SSAA", "4x SSAA", "8x SSAA")
            .choice("smaa", "SMAA", "Smooths edges on the finished picture, far cheaper than MSAA.", 0, 0, "Off", "SMAA", "SMAA Ultra")
            .choice("screen_filter", "Screen Filter", "Porpoise's own filter on the way to the screen.", 0, 0,
                    "Smooth", "Sharp", "Sharpen (CAS)", "CRT", "Arcade CRT", "VHS", "Soft VHS", "8-Bit", "Pocket", "Scanlines",
                    "Shadow Mask", "LCD", "FSR 1", "16-Bit", "NTSC Composite", "Aperture Grille", "Smooth Edges (FXAA)",
                    "Smooth Edges + Sharpen", "FSR 1 + Smooth Edges")
            .choice("filter_strength", "Filter Strength", "How strong the screen filter is.", 1, 5,
                    "10%", "20%", "30%", "40%", "50%", "60%", "70%", "80%", "90%", "100%")
            .choice("shader_mode", "Shader Compilation",
                    "Async Ubershaders: no stutter while a game builds its shaders. Synchronous: exact, with stutter.", 0, 2,
                    "Synchronous", "Ubershaders", "Async Ubershaders", "Async, Skip Drawing")
            .toggle("fps_overlay", "Show Frame Rate", "The frames a second in a corner while you play.", false));
        mSections.add(new Section("Performance", Icon.Kind.REFRESH)
            .toggle("frame_gen", "Frame Generation",
                    "Porpoise makes frames between the game's own, so 30 FPS games move like 60 (or more on a 120 Hz screen).", false)
            .choice("fg_multiplier", "Frame Generation Amount", "How many frames for each of the game's own.", 0, 0, "2x", "3x", "4x")
            .choice("cpu_clock", "Emulated CPU Speed", "Over 100% helps games that slow down on their own; under it saves battery.",
                    0, 5, "50%", "60%", "70%", "80%", "90%", "100%", "150%", "200%", "250%", "300%")
            .toggle("dual_core", "Dual Core", "The emulated GPU on a core of its own: faster, rarely less exact.", true)
            .toggle("skip_dupes", "Skip Duplicate Frames", "Frames that didn't change aren't drawn again.", true)
            .toggle("fast_disc", "Fast Disc Speed", "Shorter loading. A few games need the real speed.", false)
            .toggle("wait_shaders", "Build Shaders Before Starting", "A game's known shaders are built first, so it stutters less.", true)
            .toggle("quick_resume", "Quick Resume (Beta)", "Leaving a game keeps your place; it picks up there next time.", false));
        mSections.add(new Section("Controls", Icon.Kind.CONSOLE)
            .appToggle("touch_controls", "Touch Controls",
                       "GameCube and Wii controls on the screen. They hide when you use a controller.", true)
            .appChoice("orientation", "Game Orientation",
                       "Auto: turn the phone, or unfold it, and the game goes on top with the controls below it.", 0,
                       "Auto", "Landscape", "Portrait")
            .choice("button_layout", "Button Layout",
                    "Standard: the bottom button is A and the right one is B. GameCube: the right button is A, as on the GameCube controller.",
                    0, 1, "GameCube", "Standard")
            .toggle("rumble", "Rumble", "Controllers rumble when games rumble.", true)
            .appChoice("console_mode", "Open Big Picture Mode",
                       "The full Porpoise interface, made for controllers and TVs: every library view, game cases, achievements, cheats and themes.",
                       0, "When A Controller Is Used", "Every Time", "Only When I Ask"));
        mSections.add(new Section("Audio", Icon.Kind.INFO)
            .choice("volume", "Volume", "Games' volume.", 0, 10, "0%", "10%", "20%", "30%", "40%", "50%", "60%", "70%", "80%", "90%", "100%")
            .choice("audio_buffer", "Audio Buffer", "Safe holds more sound ready, against crackling, for a little delay.", 0, 1,
                    "Low", "Normal", "Safe")
            .toggle("audio_stretch", "Audio Stretching", "When a game slows down, its sound stretches instead of crackling.", true)
            .toggle("dsp_accurate", "Accurate Audio (LLE)", "Exact sound for the few games that need it; heavier.", false));
        mSections.add(new Section("Console", Icon.Kind.GRID)
            .toggle("wii_widescreen", "Wii Widescreen", "The Wii's own 16:9 setting, for games that offer it.", true)
            .toggle("pal60", "PAL60", "European games at 60 Hz.", true)
            .toggle("gc_bios", "GameCube Startup", "The GameCube's startup animation (needs its IPL in bios).", false));
        mSections.add(new Section("App", Icon.Kind.GEAR)
            .appToggle("haptics", "Haptics", "A light tick of the phone as you tap.", true)
            .action("Access To Your Files", AppFiles.hasAllFilesAccess()
                        ? "Allowed: Porpoise keeps its things in a Porpoise folder and reads games anywhere."
                        : "Not allowed: Porpoise keeps everything in its own app folder.",
                    AppFiles.hasAllFilesAccess() ? "Allowed" : "Allow", () -> a.askForFiles())
            .action("Porpoise Folder", AppFiles.dataLocation(a), "", null)
            .action("About Porpoise", "Porpoise for Android, by Ruben. Powered by Dolphin (GPLv2+). Covers and game info from GameTDB.com.",
                    version(), null));
    }

    private String version() {
        try {
            return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    @Override
    protected View build() {
        final Context c = a;
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dpi(c, a.wide() ? 28 : 16);
        LinearLayout bar = new LinearLayout(c);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(side, Ui.dpi(c, 10), side, Ui.dpi(c, 10));
        ImageView back = new ImageView(c);
        back.setImageDrawable(new Icon(Icon.Kind.BACK, Ui.TEXT));
        int bp = Ui.dpi(c, 10);
        back.setPadding(bp, bp, bp, bp);
        back.setBackground(Ui.pressable(c, Ui.glass(c, 999), 999));
        back.setContentDescription("Back");
        back.setFocusable(true);
        back.setOnClickListener(v -> a.onBackPressed());
        Ui.focusRing(back, 999);
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dpi(c, 44), Ui.dpi(c, 44)));
        TextView title = Ui.text(c, "Settings", 24, Ui.TEXT, Ui.extra());
        title.setTag("title");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Ui.dpi(c, 14);
        bar.addView(title, lp);
        root.addView(bar);

        mBody = new FrameLayout(c);
        root.addView(mBody, new LinearLayout.LayoutParams(-1, 0, 1));
        if (a.wide() && mSection < 0)
            mSection = 0;
        fillBody(title);
        return root;
    }

    private void fillBody(TextView title) {
        mBody.removeAllViews();
        int side = Ui.dpi(a, a.wide() ? 28 : 16);
        if (a.wide()) {
            LinearLayout split = new LinearLayout(a);
            ScrollView railScroll = new ScrollView(a);
            LinearLayout rail = new LinearLayout(a);
            rail.setOrientation(LinearLayout.VERTICAL);
            rail.setPadding(side, 0, Ui.dpi(a, 8), side);
            for (int i = 0; i < mSections.size(); ++i) {
                final int index = i;
                rail.addView(sectionRow(mSections.get(i), i == mSection, v -> {
                    mSection = index;
                    a.tick();
                    fillBody(title);
                }));
            }
            railScroll.addView(rail);
            split.addView(railScroll, new LinearLayout.LayoutParams(Ui.dpi(a, 260), -1));
            split.addView(rows(mSections.get(mSection), side), new LinearLayout.LayoutParams(0, -1, 1));
            mBody.addView(split, new FrameLayout.LayoutParams(-1, -1));
            title.setText("Settings");
        } else if (mSection < 0) {
            ScrollView sv = new ScrollView(a);
            LinearLayout list = new LinearLayout(a);
            list.setOrientation(LinearLayout.VERTICAL);
            list.setPadding(side, 0, side, side);
            for (int i = 0; i < mSections.size(); ++i) {
                final int index = i;
                list.addView(sectionRow(mSections.get(i), false, v -> {
                    mSection = index;
                    a.tick();
                    fillBody(title);
                }));
            }
            sv.addView(list);
            mBody.addView(sv, new FrameLayout.LayoutParams(-1, -1));
            title.setText("Settings");
        } else {
            mBody.addView(rows(mSections.get(mSection), side), new FrameLayout.LayoutParams(-1, -1));
            title.setText(mSections.get(mSection).name);
        }
        mBody.post(() -> {
            View f = mBody.focusSearch(View.FOCUS_DOWN);
            if (f != null && !mBody.isInTouchMode())
                f.requestFocus();
        });
    }

    private View sectionRow(Section s, boolean on, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dpi(a, 14);
        row.setPadding(p, 0, p, 0);
        row.setMinimumHeight(Ui.dpi(a, 54));
        row.setBackground(Ui.pressable(a, on ? Ui.solid(a, 0x2645D5FF, 14) : Ui.solid(a, Color.TRANSPARENT, 14), 14));
        row.setFocusable(true);
        row.setClickable(true);
        row.setOnClickListener(click);
        Ui.focusRing(row, 14);
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(new Icon(s.icon, on ? Ui.BLUE : Ui.SOFT));
        row.addView(iv, new LinearLayout.LayoutParams(Ui.dpi(a, 22), Ui.dpi(a, 22)));
        TextView t = Ui.text(a, s.name, 16, on ? Ui.BLUE : Ui.TEXT, Ui.bold());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Ui.dpi(a, 14);
        row.addView(t, lp);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
        rl.bottomMargin = Ui.dpi(a, 4);
        row.setLayoutParams(rl);
        return row;
    }

    private View rows(Section s, int side) {
        ScrollView sv = new ScrollView(a);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(a.wide() ? Ui.dpi(a, 8) : side, 0, side, side);
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.glass(a, 20));
        card.setPadding(0, Ui.dpi(a, 6), 0, Ui.dpi(a, 6));
        for (Row r : s.rows)
            card.addView(row(r));
        list.addView(card);
        sv.addView(list);
        return sv;
    }

    private int value(Row r) {
        if (r.app)
            return a.settings().app().getInt(r.key, r.defIndex);
        return a.settings().ini().getInt(r.key, r.offset + r.defIndex) - r.offset;
    }

    private boolean on(Row r) {
        if (r.app)
            return a.settings().app().getBoolean(r.key, r.def);
        return a.settings().ini().getBool(r.key, r.def);
    }

    private View row(final Row r) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dpi(a, 18);
        row.setPadding(p, Ui.dpi(a, 12), p, Ui.dpi(a, 12));
        row.setMinimumHeight(Ui.dpi(a, 64));
        row.setBackground(Ui.pressable(a, null, 16));
        row.setFocusable(r.action != null || r.toggle || r.options != null);
        row.setClickable(row.isFocusable());
        Ui.focusRing(row, 16);
        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        text.addView(Ui.text(a, r.title, 16, Ui.TEXT, Ui.bold()));
        if (r.help != null && !r.help.isEmpty()) {
            TextView h = Ui.text(a, r.help, 13, Ui.SOFT, Ui.regular());
            h.setLineSpacing(0, 1.15f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Ui.dpi(a, 4);
            text.addView(h, lp);
        }
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        if (r.toggle) {
            final Switch sw = new Switch(a);
            sw.setChecked(on(r));
            sw.setClickable(false);
            sw.setFocusable(false);
            sw.setThumbTintList(new ColorStateList(new int[][] {{android.R.attr.state_checked}, {}}, new int[] {Ui.BLUE, 0xFFB8C2DA}));
            sw.setTrackTintList(new ColorStateList(new int[][] {{android.R.attr.state_checked}, {}}, new int[] {0x8045D5FF, 0x40FFFFFF}));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = Ui.dpi(a, 12);
            row.addView(sw, lp);
            row.setOnClickListener(v -> {
                boolean now = !on(r);
                if (r.app)
                    a.settings().app().edit().putBoolean(r.key, now).apply();
                else
                    a.settings().ini().setBool(r.key, now);
                sw.setChecked(now);
                a.tick();
            });
        } else if (r.options != null) {
            final TextView val = Ui.text(a, label(r), 14, Ui.BLUE, Ui.bold());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = Ui.dpi(a, 12);
            row.addView(val, lp);
            row.setOnClickListener(v -> Picker.show(a, r.title, r.help, r.options, value(r), i -> {
                if (r.app)
                    a.settings().app().edit().putInt(r.key, i).apply();
                else
                    a.settings().ini().setInt(r.key, r.offset + i);
                val.setText(label(r));
                if ("cover_size".equals(r.key))
                    a.libraryLayoutChanged();
            }));
        } else {
            if (r.value != null && !r.value.isEmpty()) {
                TextView val = Ui.text(a, r.value, 14, Ui.BLUE, Ui.bold());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.leftMargin = Ui.dpi(a, 12);
                row.addView(val, lp);
            }
            if (r.action != null)
                row.setOnClickListener(v -> {
                    a.tick();
                    r.action.run();
                });
        }
        return row;
    }

    private String label(Row r) {
        int v = value(r);
        return v >= 0 && v < r.options.length ? r.options[v] : r.options[Math.max(0, Math.min(r.options.length - 1, r.defIndex))];
    }

    @Override
    public void shown() {
        /* Back from Android's files page: the App section says what's true now. */
        define();
        View v = view();
        TextView title = v.findViewWithTag("title");
        if (title != null && mBody != null)
            fillBody(title);
    }

    @Override
    public boolean back() {
        if (!a.wide() && mSection >= 0) {
            mSection = -1;
            TextView title = view().findViewWithTag("title");
            fillBody(title);
            return true;
        }
        return false;
    }
}
