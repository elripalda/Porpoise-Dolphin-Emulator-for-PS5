/* Porpoise for Android: settings. The engine's own (data/settings.ini, the same
 * keys as the PS5 and Windows builds) and the app's own (how it looks and
 * which way games turn), which the engine never sees in its file.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

public final class Settings {
    private static Settings sSettings;
    private final Context mContext;
    private Ini mIni;
    private final SharedPreferences mApp;

    /* Big Picture Mode: by itself when a controller is used, always, or never. */
    public static final int CONSOLE_AUTO = 0, CONSOLE_ALWAYS = 1, CONSOLE_NEVER = 2;

    private Settings(Context c) {
        mContext = c.getApplicationContext();
        mApp = mContext.getSharedPreferences("porpoise-app", Context.MODE_PRIVATE);
    }

    public static synchronized Settings get(Context c) {
        if (sSettings == null)
            sSettings = new Settings(c);
        return sSettings;
    }

    /* The engine's settings file (read again: a game may have changed it). */
    public synchronized Ini ini() {
        if (mIni == null)
            mIni = new Ini(new File(AppFiles.data(mContext), "settings.ini"));
        return mIni;
    }

    public void reload() {
        ini().reload();
    }

    public SharedPreferences app() {
        return mApp;
    }

    public int consoleMode() {
        return mApp.getInt("console_mode", CONSOLE_AUTO);
    }

    /* Which way a game may turn: 0 Auto (portrait too: game on top, controls
     * below), 1 Landscape, 2 Portrait. */
    public int orientation() {
        return mApp.getInt("orientation", 0);
    }

    public boolean touchControls() {
        return mApp.getBoolean("touch_controls", true);
    }

    public boolean haptics() {
        return mApp.getBoolean("haptics", true);
    }

    /* The library's covers: 0 Small, 1 Medium, 2 Large. */
    public int coverSize() {
        return mApp.getInt("cover_size", 1);
    }
}
