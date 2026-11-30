/* Porpoise for Android: Porpoise's settings file (data/settings.ini), as the
 * engine reads it: "key = value" lines. Lines the app doesn't know stay as
 * they are; a "folder" key may come more than once.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;

public final class Ini {
    private final File mFile;
    private final List<String> mLines = new ArrayList<>();

    public Ini(File file) {
        mFile = file;
        reload();
    }

    public synchronized void reload() {
        mLines.clear();
        try (BufferedReader r = new BufferedReader(new FileReader(mFile))) {
            String line;
            while ((line = r.readLine()) != null)
                mLines.add(line);
        } catch (Exception e) {
            /* none yet */
        }
        if (mLines.isEmpty())
            mLines.add("# Porpoise settings");
    }

    private static String keyOf(String line) {
        String t = line.trim();
        if (t.isEmpty() || t.startsWith("#") || t.startsWith(";"))
            return null;
        int eq = t.indexOf('=');
        return eq < 0 ? null : t.substring(0, eq).trim();
    }

    private static String valueOf(String line) {
        int eq = line.indexOf('=');
        return eq < 0 ? "" : line.substring(eq + 1).trim();
    }

    public synchronized String get(String key, String def) {
        String v = def;
        for (String l : mLines)
            if (key.equals(keyOf(l)))
                v = valueOf(l);
        return v;
    }

    public int getInt(String key, int def) {
        try {
            return Integer.parseInt(get(key, String.valueOf(def)));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public boolean getBool(String key, boolean def) {
        String v = get(key, def ? "1" : "0");
        return v.equals("1") || v.equalsIgnoreCase("true") || v.equalsIgnoreCase("on") || v.equalsIgnoreCase("yes");
    }

    public synchronized List<String> getAll(String key) {
        List<String> out = new ArrayList<>();
        for (String l : mLines)
            if (key.equals(keyOf(l)))
                out.add(valueOf(l));
        return out;
    }

    public synchronized void set(String key, String value) {
        for (int i = 0; i < mLines.size(); ++i)
            if (key.equals(keyOf(mLines.get(i)))) {
                mLines.set(i, key + " = " + value);
                save();
                return;
            }
        mLines.add(key + " = " + value);
        save();
    }

    public void setInt(String key, int v) {
        set(key, String.valueOf(v));
    }

    public void setBool(String key, boolean v) {
        set(key, v ? "1" : "0");
    }

    public synchronized void setAll(String key, List<String> values) {
        List<String> kept = new ArrayList<>();
        for (String l : mLines)
            if (!key.equals(keyOf(l)))
                kept.add(l);
        for (String v : values)
            kept.add(key + " = " + v);
        mLines.clear();
        mLines.addAll(kept);
        save();
    }

    private void save() {
        File tmp = new File(mFile.getPath() + ".tmp");
        try (FileWriter w = new FileWriter(tmp)) {
            for (String l : mLines)
                w.write(l + "\n");
        } catch (Exception e) {
            return;
        }
        tmp.renameTo(mFile);
    }
}
