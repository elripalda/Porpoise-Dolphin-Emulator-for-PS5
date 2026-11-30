/* Porpoise for Android: Porpoise's files on the phone.
 *
 * Home is the app's own folder (getFilesDir), where the app's files (the
 * fonts, sounds, Dolphin's Sys folder) are unpacked from the APK on a first
 * start or after an update. The data folder is where the player's things live:
 * a Porpoise folder on the phone's storage with all files access, else the
 * app's folder under Android/data. It is linked as <home>/data, which is where
 * the engine looks (android/porpoise_android.cpp does the same, and finds this
 * all done).
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.Build;
import android.os.Environment;
import android.system.Os;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class AppFiles {
    public interface Progress {
        void at(int done, int total);
    }

    private AppFiles() {
    }

    public static File home(Context c) {
        return c.getFilesDir();
    }

    public static File data(Context c) {
        return new File(home(c), "data");
    }

    public static boolean hasAllFilesAccess() {
        return Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager();
    }

    static long apkStamp(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).lastUpdateTime;
        } catch (Exception e) {
            return 0;
        }
    }

    /* Whether this version's files are already unpacked. */
    public static boolean unpacked(Context c) {
        return String.valueOf(apkStamp(c)).equals(readLine(new File(home(c), ".files-stamp")));
    }

    /* Unpacks the app's files (porpoise-files.txt lists them), four at a time. */
    public static boolean unpack(Context c, Progress progress) {
        final AssetManager am = c.getAssets();
        final File home = home(c);
        final List<String> files = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(am.open("porpoise-files.txt")))) {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty())
                    files.add(line);
            }
        } catch (Exception e) {
            return false;
        }
        final AtomicInteger done = new AtomicInteger(), failed = new AtomicInteger();
        final int total = files.size();
        Thread[] workers = new Thread[4];
        for (int w = 0; w < workers.length; ++w) {
            final int first = w;
            workers[w] = new Thread(() -> {
                byte[] buf = new byte[1 << 16];
                for (int i = first; i < total; i += 4) {
                    String rel = files.get(i);
                    File out = new File(home, rel);
                    File tmp = new File(home, rel + ".part");
                    out.getParentFile().mkdirs();
                    try (InputStream in = am.open("files/" + rel); OutputStream o = new FileOutputStream(tmp)) {
                        int n;
                        while ((n = in.read(buf)) > 0)
                            o.write(buf, 0, n);
                    } catch (Exception e) {
                        failed.incrementAndGet();
                        continue;
                    }
                    if (!tmp.renameTo(out))
                        failed.incrementAndGet();
                    int d = done.incrementAndGet();
                    if (progress != null && (d % 40 == 0 || d == total))
                        progress.at(d, total);
                }
            });
            workers[w].start();
        }
        for (Thread t : workers) {
            try {
                t.join();
            } catch (InterruptedException e) {
                return false;
            }
        }
        if (failed.get() == 0)
            writeLine(new File(home, ".files-stamp"), String.valueOf(apkStamp(c)));
        return failed.get() == 0;
    }

    /* The data folder: chosen once and remembered (data-location.txt), so
     * granting access later doesn't leave saves behind; then linked. */
    public static File chooseData(Context c) {
        File home = home(c);
        File remembered = new File(home, "data-location.txt");
        String chosen = readLine(remembered);
        if (chosen == null || chosen.isEmpty() || !writable(new File(chosen))) {
            File shared = new File(Environment.getExternalStorageDirectory(), "Porpoise");
            File own = c.getExternalFilesDir(null);
            if (hasAllFilesAccess() && writable(shared))
                chosen = shared.getAbsolutePath();
            else if (own != null && writable(own))
                chosen = own.getAbsolutePath();
            else
                chosen = new File(home, "userdata").getAbsolutePath();
            writeLine(remembered, chosen);
        }
        File data = new File(chosen);
        new File(data, "games").mkdirs();
        new File(data, "covers").mkdirs();
        link(new File(home, "data"), data);
        return data;
    }

    /* Moves to the shared Porpoise folder once all files access is granted
     * (only when nothing is kept in the app's folder yet). */
    public static boolean moveToShared(Context c) {
        File remembered = new File(home(c), "data-location.txt");
        File shared = new File(Environment.getExternalStorageDirectory(), "Porpoise");
        if (!hasAllFilesAccess() || !writable(shared))
            return false;
        writeLine(remembered, shared.getAbsolutePath());
        chooseData(c);
        return true;
    }

    public static String dataLocation(Context c) {
        String s = readLine(new File(home(c), "data-location.txt"));
        return s == null ? "" : s;
    }

    static boolean writable(File dir) {
        dir.mkdirs();
        File probe = new File(dir, ".porpoise-probe");
        try (FileOutputStream o = new FileOutputStream(probe)) {
            o.write(1);
        } catch (Exception e) {
            return false;
        }
        probe.delete();
        return true;
    }

    static void link(File link, File target) {
        try {
            String was = null;
            try {
                was = Os.readlink(link.getAbsolutePath());
            } catch (Exception e) {
                /* not a link */
            }
            if (target.getAbsolutePath().equals(was))
                return;
            if (was != null)
                link.delete();
            else if (link.exists())
                link.renameTo(new File(link.getParentFile(), "data-old")); /* never deleted */
            Os.symlink(target.getAbsolutePath(), link.getAbsolutePath());
        } catch (Exception e) {
            android.util.Log.w("Porpoise", "app: couldn't link data", e);
        }
    }

    static String readLine(File f) {
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String s = r.readLine();
            return s == null ? null : s.trim();
        } catch (Exception e) {
            return null;
        }
    }

    static void writeLine(File f, String s) {
        try (FileWriter w = new FileWriter(f)) {
            w.write(s);
        } catch (Exception e) {
            /* (nothing to do) */
        }
    }

    /* The phone's storage and each SD card or USB drive. */
    public static List<String> volumes(Context c) {
        List<String> out = new ArrayList<>();
        out.add(Environment.getExternalStorageDirectory().getAbsolutePath());
        File[] dirs = c.getExternalFilesDirs(null);
        if (dirs != null)
            for (File d : dirs) {
                if (d == null)
                    continue;
                String p = d.getAbsolutePath();
                int cut = p.indexOf("/Android/data/");
                if (cut > 0) {
                    String root = p.substring(0, cut);
                    if (!out.contains(root))
                        out.add(root);
                }
            }
        return out;
    }
}
