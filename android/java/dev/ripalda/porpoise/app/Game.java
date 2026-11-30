/* Porpoise for Android: a game in the library (as the engine's library reads it).
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

public final class Game {
    public String key, path, id, title, platform, kind, format, region, cover;
    public String synopsis, developer, publisher, released, genre;
    public String settingsKey; /* its own settings' name: both discs share them (game-settings/<this>.ini) */
    public long bytes, lastPlayed, playSeconds;
    public boolean favourite;
    public int players, disc;

    static Game parse(String line) {
        String[] f = line.split("\t", -1);
        if (f.length < 20)
            return null;
        Game g = new Game();
        g.key = f[0];
        g.path = f[1];
        g.id = f[2];
        g.title = f[3];
        g.platform = f[4];
        g.kind = f[5];
        g.format = f[6];
        g.region = f[7];
        g.bytes = num(f[8]);
        g.lastPlayed = num(f[9]);
        g.playSeconds = num(f[10]);
        g.favourite = f[11].equals("1");
        g.cover = f[12];
        g.synopsis = f[13];
        g.developer = f[14];
        g.publisher = f[15];
        g.released = f[16];
        g.genre = f[17];
        g.players = (int) num(f[18]);
        g.disc = (int) num(f[19]);
        g.settingsKey = f.length > 20 && !f[20].isEmpty() ? f[20] : (!g.id.isEmpty() ? g.id : g.key.replaceAll("-disc\\d+$", ""));
        return g;
    }

    private static long num(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public boolean isWii() {
        return "Wii".equals(platform);
    }

    /* Discs (and Triforce) versus channels, WiiWare, Virtual Console, homebrew. */
    public boolean isDisc() {
        return kind == null || kind.isEmpty() || "Triforce".equals(kind);
    }

    public String platformLabel() {
        if (!isDisc())
            return kind;
        return isWii() ? "Wii" : "GameCube";
    }

    public String playTime() {
        if (playSeconds < 60)
            return playSeconds == 0 ? "Not Played Yet" : "Under A Minute";
        long m = playSeconds / 60, h = m / 60;
        if (h == 0)
            return m + (m == 1 ? " Minute" : " Minutes");
        return h + (h == 1 ? " Hour " : " Hours ") + (m % 60) + " Min";
    }

    public String size() {
        if (bytes <= 0)
            return "";
        double gb = bytes / 1073741824.0;
        return gb >= 1 ? String.format(java.util.Locale.US, "%.2f GB", gb)
                       : String.format(java.util.Locale.US, "%.0f MB", bytes / 1048576.0);
    }
}
