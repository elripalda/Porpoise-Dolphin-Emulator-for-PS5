/* Porpoise for Android: the shared C++ code the app asks (android/porpoise_app_jni.cpp).
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise;

public final class Native {
    private static boolean sLoaded;

    private Native() {
    }

    /* The libraries, once: SDL3 (its JNI environment, for downloads) and Porpoise. */
    public static synchronized boolean load() {
        if (sLoaded)
            return true;
        try {
            System.loadLibrary("SDL3");
            System.loadLibrary("main");
            sLoaded = true;
        } catch (Throwable t) {
            android.util.Log.e("Porpoise", "app: native code didn't load", t);
        }
        return sLoaded;
    }

    public static native void init(String dataDir);

    /* One game a line, tab-separated (see porpoise_app_jni.cpp). */
    public static native String scan(String[] roots, String[] folders, String lang);

    public static native boolean toggleFavourite(String key);

    public static native boolean fetchArt(boolean covers, boolean info, String lang, boolean force);

    public static native String takeArt();

    public static native int[] artProgress();

    public static native void stopArt();

    /* A game's cheats: kind, name, on by itself, own, help; a line each. */
    public static native String cheats(String sysDir, String ownDir, String gameId, boolean wii);

    /* The in-game menu's choices, for the engine (porpoise_android.cpp). */
    public static native void menuCommand(String command);
}
