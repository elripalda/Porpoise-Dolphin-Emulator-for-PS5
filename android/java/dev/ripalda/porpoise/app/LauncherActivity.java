/* Porpoise for Android: the app. A native Android UI (phones, tablets,
 * foldables, DeX windows) for the library, a game's page, Settings and game
 * folders, plus Big Picture Mode: the full Porpoise interface (the engine's
 * own), for controllers, handhelds and TVs.
 * Games run in the engine (PorpoiseActivity, its own process), which comes
 * back here when a game ends.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.DocumentsContract;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import dev.ripalda.porpoise.PorpoiseActivity;

public final class LauncherActivity extends Activity implements Library.Listener {
    static final int REQUEST_FOLDER = 41, REQUEST_FILES = 42;

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final List<Screen> mStack = new ArrayList<>();
    private FrameLayout mRoot, mContent;
    private Backdrop mBackdrop;
    private SideMenu mMenu;
    private Library mLibrary;
    private Settings mSettings;
    private boolean mReady;
    private boolean mControllerSeen;
    private boolean mConsoleDismissed;
    private int mInsetTop, mInsetBottom, mInsetLeft, mInsetRight;
    /* The edge swipe that opens the side menu. */
    private float mSwipeX0 = -1, mSwipeY0;
    private boolean mSwiping;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Ui.fonts(this);
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30)
            w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 28)
            w.getAttributes().layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        mSettings = Settings.get(this);
        mRoot = new FrameLayout(this);
        mBackdrop = new Backdrop(this);
        mRoot.addView(mBackdrop, new FrameLayout.LayoutParams(-1, -1));
        mContent = new FrameLayout(this);
        mRoot.addView(mContent, new FrameLayout.LayoutParams(-1, -1));
        mMenu = new SideMenu(this);
        mRoot.addView(mMenu, new FrameLayout.LayoutParams(-1, -1));
        mRoot.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                int types = WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout();
                android.graphics.Insets in = insets.getInsets(types);
                mInsetTop = in.top;
                mInsetBottom = in.bottom;
                mInsetLeft = in.left;
                mInsetRight = in.right;
            } else {
                mInsetTop = insets.getSystemWindowInsetTop();
                mInsetBottom = insets.getSystemWindowInsetBottom();
                mInsetLeft = insets.getSystemWindowInsetLeft();
                mInsetRight = insets.getSystemWindowInsetRight();
            }
            mContent.setPadding(mInsetLeft, mInsetTop, mInsetRight, mInsetBottom);
            mMenu.setInsets(mInsetTop, mInsetRight, mInsetBottom);
            return insets.consumeSystemWindowInsets();
        });
        if (Build.VERSION.SDK_INT < 30)
            mRoot.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        setContentView(mRoot);
        mLibrary = new Library(this);
        mLibrary.addListener(this);
        if (AppFiles.unpacked(this) && new File(AppFiles.home(this), "data-location.txt").exists()) {
            AppFiles.chooseData(this);
            ready();
        } else {
            push(new SetupScreen(this));
        }
    }

    /* Files unpacked and the data folder chosen: the library. */
    void ready() {
        mReady = true;
        phoneDefaults();
        bigPictureDefaults();
        interfaceDefaults();
        mStack.clear();
        mContent.removeAllViews();
        boolean console = mSettings.consoleMode() == Settings.CONSOLE_ALWAYS
            || (mSettings.consoleMode() == Settings.CONSOLE_AUTO && controllerConnected());
        /* Porpoise is its own interface (the engine's: every theme and view,
         * all its settings, achievements): this was only the way in. */
        Intent i = new Intent(this, PorpoiseActivity.class);
        /* Already open (the icon tapped again): that one comes back, as it was. */
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    /* Once: what suits a phone, where the engine's own defaults suit a PS5,
     * and the engine's first-start screens marked seen (the app has its own). */
    private void phoneDefaults() {
        if (mSettings.app().getBoolean("defaults_written", false))
            return;
        Ini ini = mSettings.ini();
        String[][] defaults = {
            {"resolution", "2"},      /* 2x (720p): sharp on a phone screen, light on the GPU */
            {"button_layout", "1"},   /* Standard: bottom A, right B */
            {"shader_mode", "2"},     /* Async Ubershaders: no shader stutter */
            {"welcome_45", "1"},
            {"setup_checked", "1"},
            {"sandbox_notice", "0"},
            {"menu_music", "0"},
        };
        for (String[] d : defaults)
            if (ini.get(d[0], null) == null)
                ini.set(d[0], d[1]);
        mSettings.app().edit().putBoolean("defaults_written", true).apply();
    }

    /* Once, for Big Picture Mode (test 3): the PS5's "what's new" seen, and
     * bigger text on a phone, where the interface made for a TV is small. */
    private void bigPictureDefaults() {
        if (mSettings.app().getBoolean("defaults_written_3", false))
            return;
        Ini ini = mSettings.ini();
        ini.set("whats_new", "50");
        mSettings.app().edit().putBoolean("defaults_written_3", true).apply();
    }

    /* Once (test 4): Porpoise's own welcome (choose a theme) and setup are
     * shown, and the text is the size a phone or tablet in the hand needs. */
    private void interfaceDefaults() {
        if (mSettings.app().getBoolean("defaults_written_4", false))
            return;
        Ini ini = mSettings.ini();
        ini.set("welcome_45", "0");
        ini.set("setup_checked", "0");
        ini.set("menu_music", "1"); /* Porpoise's own sound */
        ini.set("text_size", getResources().getConfiguration().smallestScreenWidthDp < 600 ? "2" : "1"); /* Larger, Large */
        mSettings.app().edit().putBoolean("defaults_written_4", true).apply();
    }

    public Library library() {
        return mLibrary;
    }

    public Settings settings() {
        return mSettings;
    }

    public Backdrop backdrop() {
        return mBackdrop;
    }

    public SideMenu menu() {
        return mMenu;
    }

    public int insetTop() {
        return mInsetTop;
    }

    /* ---- Screens ---- */

    public void push(Screen s) {
        if (!mStack.isEmpty())
            mStack.get(mStack.size() - 1).hidden();
        mStack.add(s);
        show(s, true);
    }

    /* In place of the screen on top (Library <-> Console Mode). */
    public void replace(Screen s) {
        if (!mStack.isEmpty())
            mStack.remove(mStack.size() - 1).hidden();
        mStack.add(s);
        show(s, true);
    }

    public void pop() {
        if (mStack.size() <= 1)
            return;
        mStack.remove(mStack.size() - 1).hidden();
        show(top(), false);
    }

    /* Back to the first screen (the library or Console Mode). */
    public void popToRoot() {
        while (mStack.size() > 1)
            mStack.remove(mStack.size() - 1).hidden();
        Screen t = top();
        if (t != null)
            show(t, false);
    }

    public Screen top() {
        return mStack.isEmpty() ? null : mStack.get(mStack.size() - 1);
    }

    private void show(Screen s, boolean forward) {
        View v = s.view();
        if (v.getParent() != null)
            ((ViewGroup) v.getParent()).removeView(v);
        mContent.removeAllViews();
        mContent.addView(v, new FrameLayout.LayoutParams(-1, -1));
        v.setAlpha(0f);
        v.setTranslationX(Ui.dp(this, forward ? 24 : -24));
        v.animate().alpha(1f).translationX(0).setDuration(180).start();
        if (!s.console())
            mBackdrop.setArt(null);
        s.shown();
        v.requestFocus();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        /* A fold, a rotation, a DeX window resized: every screen lays out again. */
        for (Screen s : mStack)
            s.rebuild();
        Screen t = top();
        if (t != null)
            show(t, true);
        mMenu.relayout();
    }

    /* Big Picture Mode: the engine with no game, so its own interface (every
     * view, the game cases, achievements, cheats, themes...). Leaving it (Back
     * on its library) comes back here; it doesn't open again by itself until
     * the app starts again. */
    public void bigPicture() {
        if (mMenu.isOpen())
            mMenu.close();
        mConsoleDismissed = true;
        Intent i = new Intent(this, PorpoiseActivity.class);
        i.putExtra("big_picture", true);
        startActivity(i);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    /* The library's cover size changed: its grid lays out again. */
    public void libraryLayoutChanged() {
        for (Screen s : mStack)
            if (s instanceof LibraryScreen)
                s.rebuild();
    }

    @Override
    public void libraryChanged() {
        for (Screen s : mStack)
            s.libraryChanged();
    }

    @Override
    public void coverArrived(String key) {
        Screen t = top();
        if (t != null)
            t.coverArrived(key);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mReady) {
            /* Back from a game: its play time, and maybe settings changed in it. */
            mSettings.reload();
            mLibrary.scan(mSettings);
        }
        Screen t = top();
        if (t instanceof GameScreen && mPlayed) {
            /* Its save states and screenshots, as the game left them. */
            t.rebuild();
            show(t, false);
        } else if (t != null)
            t.shown();
        mPlayed = false;
    }

    private boolean mPlayed; /* a game was started from here: its page is drawn again on the way back */

    /* ---- Playing ---- */

    public void play(Game g) {
        play(g, 0);
    }

    /* From save state slot `state` (1-3), or the start (0). */
    public void play(Game g, int state) {
        if (g == null)
            return;
        tick();
        Intent i = new Intent(this, PorpoiseActivity.class);
        i.putExtra("rom", g.path);
        i.putExtra("orientation", new String[] {"auto", "landscape", "portrait"}[Math.max(0, Math.min(2, mSettings.orientation()))]);
        i.putExtra("state", state);
        mPlayed = true;
        startActivity(i);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    /* ---- Folders ---- */

    public void pickFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        try {
            startActivityForResult(i, REQUEST_FOLDER);
        } catch (Exception e) {
            toast("No Folder Picker On This Device");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == REQUEST_FOLDER && result == RESULT_OK && data != null && data.getData() != null) {
            String path = pathOfTree(data.getData());
            if (path == null) {
                toast("Choose A Folder On Your Phone Or SD Card");
                return;
            }
            List<String> folders = new ArrayList<>(mSettings.ini().getAll("folder"));
            if (!folders.contains(path))
                folders.add(path);
            mSettings.ini().setAll("folder", folders);
            if (!AppFiles.hasAllFilesAccess())
                toast("Allow Access To Your Files In Settings So Porpoise Can Read It");
            mLibrary.scan(mSettings);
            Screen t = top();
            if (t != null)
                t.libraryChanged();
        } else if (request == REQUEST_FILES) {
            if (AppFiles.hasAllFilesAccess())
                AppFiles.moveToShared(this);
            Screen t = top();
            if (t != null)
                t.shown();
        }
    }

    /* A folder chosen in Android's picker, as a path the engine can open
     * ("primary:Games" is /storage/emulated/0/Games; "1234-ABCD:Wii" an SD card). */
    static String pathOfTree(Uri tree) {
        try {
            String id = DocumentsContract.getTreeDocumentId(tree);
            int colon = id.indexOf(':');
            if (colon < 0)
                return null;
            String vol = id.substring(0, colon), rest = id.substring(colon + 1);
            String root = vol.equalsIgnoreCase("primary") ? "/storage/emulated/0" : "/storage/" + vol;
            return rest.isEmpty() ? root : root + "/" + rest;
        } catch (Exception e) {
            return null;
        }
    }

    public void askForFiles() {
        try {
            startActivityForResult(new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                              Uri.parse("package:" + getPackageName())), REQUEST_FILES);
        } catch (Exception e) {
            try {
                startActivityForResult(new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
                                       REQUEST_FILES);
            } catch (Exception e2) {
                toast("Open Android Settings To Allow File Access");
            }
        }
    }

    /* ---- Input ---- */

    static boolean fromController(InputDevice d) {
        if (d == null)
            return false;
        int s = d.getSources();
        return (s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
            || (s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
    }

    public boolean controllerConnected() {
        for (int id : InputDevice.getDeviceIds())
            if (fromController(InputDevice.getDevice(id)) && !InputDevice.getDevice(id).isVirtual())
                return true;
        return false;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (fromController(e.getDevice()) && e.getAction() == KeyEvent.ACTION_DOWN) {
            mControllerSeen = true;
            /* A controller in hand: Big Picture Mode, when it's set to come by itself. */
            if (mReady && !mConsoleDismissed && mSettings.consoleMode() == Settings.CONSOLE_AUTO
                && top() instanceof LibraryScreen && !mMenu.isOpen()) {
                bigPicture();
                return true;
            }
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (mMenu.isOpen() && mMenu.key(e.getKeyCode(), e))
                return true;
            Screen t = top();
            if (!mMenu.isOpen() && t != null && t.key(e.getKeyCode(), e))
                return true;
            if (e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_START || e.getKeyCode() == KeyEvent.KEYCODE_MENU) {
                if (mMenu.isOpen())
                    mMenu.close();
                else
                    mMenu.open();
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (fromController(e.getDevice()))
            mControllerSeen = true;
        return super.dispatchGenericMotionEvent(e);
    }

    /* Swipe in from the right edge: the side menu (as on the PS5 launcher). */
    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (!mReady || top() instanceof SetupScreen)
            return super.dispatchTouchEvent(e);
        final float edge = Ui.dp(this, 28), width = mRoot.getWidth();
        switch (e.getActionMasked()) {
        case MotionEvent.ACTION_DOWN:
            mSwiping = false;
            mSwipeX0 = !mMenu.isOpen() && e.getX() > width - edge - mInsetRight ? e.getX() : -1;
            mSwipeY0 = e.getY();
            break;
        case MotionEvent.ACTION_MOVE:
            if (mSwipeX0 >= 0 && !mSwiping) {
                float dx = mSwipeX0 - e.getX(), dy = Math.abs(e.getY() - mSwipeY0);
                if (dx > Ui.dp(this, 16) && dx > dy * 1.5f) {
                    mSwiping = true;
                    MotionEvent cancel = MotionEvent.obtain(e);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                }
            }
            if (mSwiping) {
                mMenu.drag(mSwipeX0 - e.getX());
                return true;
            }
            break;
        case MotionEvent.ACTION_UP:
        case MotionEvent.ACTION_CANCEL:
            if (mSwiping) {
                mSwiping = false;
                mMenu.release(mSwipeX0 - e.getX());
                return true;
            }
            break;
        default:
            break;
        }
        return super.dispatchTouchEvent(e);
    }

    @Override
    public void onBackPressed() {
        if (mMenu.isOpen()) {
            mMenu.close();
            return;
        }
        Screen t = top();
        if (t != null && t.back())
            return;
        if (mStack.size() > 1) {
            pop();
            return;
        }
        super.onBackPressed();
    }

    /* ---- Little things ---- */

    public void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    /* A light tick of the phone under the finger (Settings > App > Haptics). */
    public void tick() {
        if (!mSettings.haptics())
            return;
        Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (v != null && v.hasVibrator()) {
            if (Build.VERSION.SDK_INT >= 29)
                v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK));
            else
                v.vibrate(VibrationEffect.createOneShot(8, 60));
        }
    }

    public boolean controllerSeen() {
        return mControllerSeen;
    }

    /* How wide the window is, in dp (DeX windows and foldables change it). */
    public float widthDp() {
        return mRoot.getWidth() > 0 ? mRoot.getWidth() / getResources().getDisplayMetrics().density
                                    : getResources().getConfiguration().screenWidthDp;
    }

    public float heightDp() {
        return getResources().getConfiguration().screenHeightDp;
    }

    public boolean wide() {
        return getResources().getConfiguration().screenWidthDp >= 720;
    }
}
