/* Porpoise for Android: the engine's activity, in a process of its own. The
 * app (app/LauncherActivity) starts it with a game; SDL runs Porpoise's
 * engine (libmain.so) in it, and it closes back to the app when the game
 * ends. This adds what only Android has: the display's fastest refresh rate,
 * staying awake and immersive full screen, the performance hints and the
 * phone's vibration.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.PerformanceHintManager;
import android.os.Process;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.Display;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import org.libsdl.app.SDLActivity;

public class PorpoiseActivity extends SDLActivity {
    private static PorpoiseActivity sInstance;
    private static float sRefresh = 60f; /* the screen's fastest rate (pickFastestRefresh) */
    /* The storage question has an answer (asked and answered, or not needed). */
    private static volatile boolean sStorageAnswered = false;
    private boolean mAskedThisTime = false;

    @Override
    protected String[] getLibraries() {
        return new String[] { "SDL3", "main" };
    }

    /* The game and how to show it, for Porpoise's main(): --rom starts it
     * straight away, and --exit-after-game comes back here when it ends. */
    @Override
    protected String[] getArguments() {
        Intent i = getIntent();
        String rom = i != null ? i.getStringExtra("rom") : null;
        if (rom == null) /* Big Picture Mode: the full interface, made for 16:9 */
            return new String[] { "--orientation=landscape" };
        String orientation = i.getStringExtra("orientation");
        return new String[] { "--rom", rom, "--exit-after-game",
                              "--orientation=" + (orientation == null ? "landscape" : orientation),
                              "--state=" + i.getIntExtra("state", 0) };
    }

    /* The screen drawn at most 1080 pixels on its short side: a QHD phone or a
     * big tablet draws the same picture as a 1080p one, scaled up by the
     * display, at a third less work a frame or more. Touches are scaled to
     * match (SDL reads them against the drawn size). */
    static final class Surface extends org.libsdl.app.SDLSurface {
        private float mSx = 1f, mSy = 1f;

        Surface(Context c) {
            super(c);
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            int shortSide = Math.min(w, h);
            if (w > 0 && h > 0 && shortSide > 1080) {
                float k = 1080f / shortSide;
                int bw = Math.round(w * k) & ~1, bh = Math.round(h * k) & ~1;
                mSx = bw / (float) w;
                mSy = bh / (float) h;
                getHolder().setFixedSize(bw, bh);
            } else {
                mSx = mSy = 1f;
                getHolder().setSizeFromLayout();
            }
        }

        /* The surface says it draws at the screen's fastest rate, so Android
         * keeps the screen there (a phone otherwise drops a game to 60 Hz). */
        @Override
        public void surfaceChanged(android.view.SurfaceHolder holder, int format, int width, int height) {
            super.surfaceChanged(holder, format, width, height);
            try {
                if (Build.VERSION.SDK_INT >= 30 && sRefresh > 61f && holder.getSurface() != null && holder.getSurface().isValid())
                    holder.getSurface().setFrameRate(sRefresh, android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
            } catch (Exception e) {
                /* (the hint only) */
            }
        }

        @Override
        public boolean onTouch(View v, android.view.MotionEvent e) {
            if (mSx == 1f && mSy == 1f)
                return super.onTouch(v, e);
            android.view.MotionEvent c = android.view.MotionEvent.obtain(e);
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setScale(mSx, mSy);
            c.transform(m);
            try {
                return super.onTouch(v, c);
            } finally {
                c.recycle();
            }
        }
    }

    @Override
    protected org.libsdl.app.SDLSurface createSDLSurface(Context c) {
        return new Surface(c);
    }

    /* ---- The in-game menu (app/GameMenu), asked for by the engine ---- */

    private static dev.ripalda.porpoise.app.GameMenu sMenu;

    public static void showGameMenu(final String info) {
        final PorpoiseActivity a = sInstance;
        if (a == null)
            return;
        a.runOnUiThread(() -> {
            if (sMenu != null)
                sMenu.close();
            sMenu = new dev.ripalda.porpoise.app.GameMenu(a, info, () -> {
                sMenu = null;
                if (mSurface != null)
                    mSurface.requestFocus(); /* the game has the controller again */
            });
            mLayout.addView(sMenu, new android.view.ViewGroup.LayoutParams(-1, -1));
            sMenu.bringToFront();
        });
    }

    /* While the menu is up its keys are its own: none reach the game. False
     * lets Android move the focus between its rows (the D-pad). */
    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        if (sMenu != null) {
            int code = e.getKeyCode();
            if (code == android.view.KeyEvent.KEYCODE_VOLUME_UP || code == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)
                return false;
            sMenu.focusFirst();
            return sMenu.dispatchKeyEvent(e);
        }
        return super.dispatchKeyEvent(e);
    }

    public static void gameMenuEvent(final String event) {
        final PorpoiseActivity a = sInstance;
        if (a != null)
            a.runOnUiThread(() -> {
                if (sMenu != null)
                    sMenu.event(event);
            });
    }

    public static void hideGameMenu(String unused) {
        final PorpoiseActivity a = sInstance;
        if (a != null)
            a.runOnUiThread(() -> {
                if (sMenu != null)
                    sMenu.close();
            });
    }

    /* The game ended (Porpoise's leave()): back to the app. */
    public static void finishEngine() {
        final PorpoiseActivity a = sInstance;
        if (a != null)
            a.runOnUiThread(a::finish);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        sInstance = this;
        sStorageAnswered = true; /* the app asked already */
        dev.ripalda.porpoise.app.Ui.fonts(this);
        if (getIntent() == null || getIntent().getStringExtra("rom") == null) {
            /* Opened without a game (an old shortcut): the app instead. */
            super.onCreate(savedInstanceState);
            startActivity(new Intent(this, dev.ripalda.porpoise.app.LauncherActivity.class));
            finish();
            return;
        }
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28)
            w.getAttributes().layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        pickFastestRefresh();
        hideSystemBars();
        if (Build.VERSION.SDK_INT >= 31)
            setSustainedPerformanceIfOffered();
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        if (mAskedThisTime)
            sStorageAnswered = true; /* back from the settings page, granted or not */
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus)
            hideSystemBars();
    }

    private void hideSystemBars() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    /* The display's fastest refresh rate at its current size (90, 120, 144 Hz):
     * frame generation can then fill it. */
    private void pickFastestRefresh() {
        Display d = getWindowManager().getDefaultDisplay();
        if (d == null)
            return;
        Display.Mode now = d.getMode();
        Display.Mode best = now;
        for (Display.Mode m : d.getSupportedModes())
            if (m.getPhysicalWidth() == now.getPhysicalWidth() && m.getPhysicalHeight() == now.getPhysicalHeight()
                && m.getRefreshRate() > best.getRefreshRate())
                best = m;
        WindowManager.LayoutParams p = getWindow().getAttributes();
        p.preferredDisplayModeId = best.getModeId();
        p.preferredRefreshRate = best.getRefreshRate();
        sRefresh = best.getRefreshRate();
        getWindow().setAttributes(p);
    }

    private void setSustainedPerformanceIfOffered() {
        try {
            getWindow().setSustainedPerformanceMode(true);
        } catch (Throwable t) {
            /* not offered on this phone */
        }
    }

    /* All files access: Porpoise keeps its things in a Porpoise folder on the
     * phone's storage (games, saves, screenshots, texture packs) where the
     * player can reach them, and reads games from any folder or SD card. */
    private void askForStorage() {
        if (Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()) {
            sStorageAnswered = true;
            return;
        }
        final SharedPreferences prefs = getSharedPreferences("porpoise", Context.MODE_PRIVATE);
        if (prefs.getBoolean("storage_asked", false)) {
            sStorageAnswered = true;
            return;
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Allow Access To Your Files")
            .setMessage("Porpoise keeps your games, saves and screenshots in a Porpoise folder on your phone, "
                + "and can play games from any folder or SD card. Android asks you to allow this once.\n\n"
                + "Without it, Porpoise still works, but keeps everything in its own app folder.")
            .setCancelable(false)
            .setPositiveButton("Allow", (dlg, which) -> {
                prefs.edit().putBoolean("storage_asked", true).apply();
                mAskedThisTime = true;
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                             Uri.parse("package:" + getPackageName())));
                } catch (Exception e) {
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                    } catch (Exception e2) {
                        sStorageAnswered = true;
                    }
                }
            })
            .setNegativeButton("Not Now", (dlg, which) -> {
                prefs.edit().putBoolean("storage_asked", true).apply();
                sStorageAnswered = true;
            })
            .show();
    }

    /* ---- Called from Porpoise (android/porpoise_android.cpp) ---- */

    public static boolean storageAnswered() {
        return sStorageAnswered;
    }

    public static boolean hasAllFilesAccess() {
        return Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager();
    }

    public static String sharedStorage() {
        return Environment.getExternalStorageDirectory().getAbsolutePath();
    }

    public static String versionName() {
        try {
            return sInstance.getPackageManager().getPackageInfo(sInstance.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    public static long apkStamp() {
        try {
            return sInstance.getPackageManager().getPackageInfo(sInstance.getPackageName(), 0).lastUpdateTime;
        } catch (Exception e) {
            return 0;
        }
    }

    public static String deviceName() {
        return Build.MANUFACTURER + " " + Build.MODEL + " (Android " + Build.VERSION.RELEASE + ", " + (Build.VERSION.SDK_INT >= 31 ? Build.SOC_MODEL : Build.HARDWARE) + ")";
    }

    /* A short tick of the phone's own vibration, for touches in the menus. */
    public static void vibrate(int ms, int strength) {
        if (sInstance == null)
            return;
        Vibrator v = (Vibrator) sInstance.getSystemService(Context.VIBRATOR_SERVICE);
        if (v == null || !v.hasVibrator())
            return;
        int amp = Math.max(1, Math.min(255, strength));
        v.vibrate(VibrationEffect.createOneShot(Math.max(1, ms), v.hasAmplitudeControl() ? amp : VibrationEffect.DEFAULT_AMPLITUDE));
    }

    /* The CPU threads that run the emulator, kept on fast cores (Android 12+). */
    private static PerformanceHintManager.Session sHint;
    public static void performanceHint(int[] tids, long targetNs) {
        if (Build.VERSION.SDK_INT < 31 || sInstance == null)
            return;
        try {
            PerformanceHintManager m = (PerformanceHintManager) sInstance.getSystemService(Context.PERFORMANCE_HINT_SERVICE);
            if (m == null)
                return;
            if (sHint != null)
                sHint.close();
            sHint = m.createHintSession(tids, targetNs);
        } catch (Throwable t) {
            sHint = null;
        }
    }

    public static void reportFrameTime(long ns) {
        if (sHint != null && Build.VERSION.SDK_INT >= 31) {
            try {
                sHint.reportActualWorkDuration(ns);
            } catch (Throwable t) {
            }
        }
    }

    /* Open a web page (Report This Game, the compatibility list). */
    public static void openUrl(String url) {
        if (sInstance == null)
            return;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            sInstance.startActivity(i);
        } catch (Exception e) {
        }
    }
}
