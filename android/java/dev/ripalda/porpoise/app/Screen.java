/* Porpoise for Android: one screen of the app (Library, a game, Settings...).
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.view.KeyEvent;
import android.view.View;

public abstract class Screen {
    protected final LauncherActivity a;
    private View mView;

    protected Screen(LauncherActivity activity) {
        a = activity;
    }

    /* Built for the window's current size (built again when it changes). */
    protected abstract View build();

    public final View view() {
        if (mView == null)
            mView = build();
        return mView;
    }

    public final void rebuild() {
        mView = null;
    }

    public void shown() {
    }

    public void hidden() {
    }

    /* Back: true when the screen used it (closed something of its own). */
    public boolean back() {
        return false;
    }

    /* Controller buttons the screen wants before the views see them. */
    public boolean key(int keyCode, KeyEvent e) {
        return false;
    }

    public void libraryChanged() {
    }

    public void coverArrived(String key) {
    }

    /* Console Mode wants the backdrop to itself. */
    public boolean console() {
        return false;
    }
}
