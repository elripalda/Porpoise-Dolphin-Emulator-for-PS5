/* Porpoise for Android: the library, searched by the engine's own code
 * (Native.scan) on a worker thread, kept for an instant next start, with the
 * covers decoded off the main thread and kept in memory.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
package dev.ripalda.porpoise.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.ripalda.porpoise.Native;

public final class Library {
    public interface Listener {
        void libraryChanged();

        void coverArrived(String key);
    }

    public enum Sort { TITLE, RECENT, MOST_PLAYED }
    public enum Show { ALL, GAMECUBE, WII, CHANNELS, FAVOURITES }

    private final Context mContext;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final ExecutorService mScan = Executors.newSingleThreadExecutor();
    private final ExecutorService mDecode = Executors.newFixedThreadPool(2);
    private final List<Listener> mListeners = new ArrayList<>();
    private final LruCache<String, Bitmap> mCovers;
    private final Set<String> mDecoding = new HashSet<>();
    private final Set<String> mMissing = new HashSet<>();
    private List<Game> mGames = new ArrayList<>();
    private boolean mScanning;
    private boolean mNativeReady;

    public Library(Context c) {
        mContext = c.getApplicationContext();
        int kb = (int) (Runtime.getRuntime().maxMemory() / 1024 / 6);
        mCovers = new LruCache<String, Bitmap>(kb) {
            @Override
            protected int sizeOf(String key, Bitmap b) {
                return b.getByteCount() / 1024;
            }
        };
        readCache();
    }

    public void addListener(Listener l) {
        mListeners.add(l);
    }

    public void removeListener(Listener l) {
        mListeners.remove(l);
    }

    public List<Game> games() {
        return mGames;
    }

    public boolean scanning() {
        return mScanning;
    }

    private File cacheFile() {
        return new File(mContext.getFilesDir(), "library-app.tsv");
    }

    private void readCache() {
        List<Game> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new FileReader(cacheFile()))) {
            String line;
            while ((line = r.readLine()) != null) {
                Game g = Game.parse(line);
                if (g != null)
                    out.add(g);
            }
        } catch (Exception e) {
            /* none yet */
        }
        mGames = out;
    }

    /* The search: the usual places (when the setting is on) and the player's folders. */
    public void scan(final Settings settings) {
        if (mScanning)
            return;
        mScanning = true;
        final List<String> roots = new ArrayList<>();
        final File data = AppFiles.data(mContext);
        roots.add(new File(AppFiles.home(mContext), "content").getAbsolutePath());
        roots.add(new File(data, "games").getAbsolutePath());
        if (settings.ini().getBool("auto_search", true))
            for (String v : AppFiles.volumes(mContext))
                for (String d : new String[] {"/Download", "/Downloads", "/Games", "/games", "/ROMs", "/roms",
                                              "/GameCube", "/Wii", "/Dolphin", "/Porpoise/games"})
                    roots.add(v + d);
        final List<String> folders = settings.ini().getAll("folder");
        final String lang = "EN";
        mScan.execute(() -> {
            String table = "";
            if (ensureNative())
                table = Native.scan(roots.toArray(new String[0]), folders.toArray(new String[0]), lang);
            final List<Game> out = new ArrayList<>();
            if (table != null)
                for (String line : table.split("\n")) {
                    Game g = Game.parse(line);
                    if (g != null)
                        out.add(g);
                }
            try (FileWriter w = new FileWriter(cacheFile())) {
                w.write(table == null ? "" : table);
            } catch (Exception e) {
                /* (next time) */
            }
            mMain.post(() -> {
                mGames = out;
                mScanning = false;
                mMissing.clear();
                for (Listener l : new ArrayList<>(mListeners))
                    l.libraryChanged();
            });
        });
    }

    private boolean ensureNative() {
        if (mNativeReady)
            return true;
        if (!Native.load())
            return false;
        Native.init(AppFiles.data(mContext).getAbsolutePath());
        mNativeReady = true;
        return true;
    }

    /* Box art and game info from GameTDB, then the library read again. */
    public void fetchArt(final Settings settings, final boolean force) {
        final boolean covers = settings.ini().getBool("download_covers", true) || force;
        final boolean info = settings.ini().getBool("download_info", true) || force;
        if (!covers && !info)
            return;
        mScan.execute(() -> {
            if (!ensureNative())
                return;
            Native.fetchArt(covers, info, "EN", force);
            mMain.post(mPoll);
        });
    }

    private final Runnable mPoll = new Runnable() {
        @Override
        public void run() {
            boolean info = false, any = false;
            for (int i = 0; i < 32; ++i) {
                String id = Native.takeArt();
                if (id == null)
                    break;
                if (id.equals("*info"))
                    info = true;
                else {
                    any = true;
                    for (Game g : mGames)
                        if (id.equals(g.id)) {
                            mMissing.remove(g.key);
                            if (g.cover == null || g.cover.isEmpty())
                                g.cover = new File(AppFiles.data(mContext), "covers/" + id + ".png").getAbsolutePath();
                            mCovers.remove(g.key);
                            for (Listener l : new ArrayList<>(mListeners))
                                l.coverArrived(g.key);
                        }
                }
            }
            if (info)
                scanAgainQuietly();
            if (Native.artProgress() != null || any)
                mMain.postDelayed(this, 400);
        }
    };

    private void scanAgainQuietly() {
        Settings s = Settings.get(mContext);
        scan(s);
    }

    /* Flipped at once on screen; kept (library.txt) on the worker. */
    public boolean toggleFavourite(final Game g) {
        g.favourite = !g.favourite;
        final String key = g.key;
        mScan.execute(() -> {
            if (ensureNative())
                Native.toggleFavourite(key);
        });
        return g.favourite;
    }

    /* A game's cover, or null while it decodes (coverArrived follows). */
    public Bitmap cover(final Game g, final int width) {
        Bitmap b = mCovers.get(g.key);
        if (b != null || g.cover == null || g.cover.isEmpty() || mMissing.contains(g.key))
            return b;
        if (mDecoding.add(g.key)) {
            final String path = g.cover, key = g.key;
            mDecode.execute(() -> {
                Bitmap bm = decode(path, width);
                mMain.post(() -> {
                    mDecoding.remove(key);
                    if (bm == null) {
                        mMissing.add(key);
                        return;
                    }
                    mCovers.put(key, bm);
                    for (Listener l : new ArrayList<>(mListeners))
                        l.coverArrived(key);
                });
            });
        }
        return null;
    }

    private static Bitmap decode(String path, int width) {
        if (!new File(path).exists()) {
            String jpg = path.endsWith(".png") ? path.substring(0, path.length() - 4) + ".jpg" : null;
            if (jpg == null || !new File(jpg).exists())
                return null;
            path = jpg;
        }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        int sample = 1;
        while (o.outWidth / (sample * 2) >= width)
            sample *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = sample;
        return BitmapFactory.decodeFile(path, o);
    }

    /* What a screen shows: filtered, searched and sorted. */
    public List<Game> view(Show show, Sort sort, String query) {
        List<Game> out = new ArrayList<>();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        for (Game g : mGames) {
            switch (show) {
            case GAMECUBE:
                if (!g.isDisc() || g.isWii())
                    continue;
                break;
            case WII:
                if (!g.isDisc() || !g.isWii())
                    continue;
                break;
            case CHANNELS:
                if (g.isDisc())
                    continue;
                break;
            case FAVOURITES:
                if (!g.favourite)
                    continue;
                break;
            default:
                break;
            }
            if (!q.isEmpty() && !g.title.toLowerCase(Locale.ROOT).contains(q) && !g.id.toLowerCase(Locale.ROOT).contains(q))
                continue;
            out.add(g);
        }
        switch (sort) {
        case RECENT:
            Collections.sort(out, (a, b) -> Long.compare(b.lastPlayed, a.lastPlayed));
            break;
        case MOST_PLAYED:
            Collections.sort(out, (a, b) -> Long.compare(b.playSeconds, a.playSeconds));
            break;
        default:
            Collections.sort(out, (a, b) -> a.title.compareToIgnoreCase(b.title));
            break;
        }
        return out;
    }

    public List<Game> recent(int max) {
        List<Game> out = new ArrayList<>();
        for (Game g : mGames)
            if (g.lastPlayed > 0)
                out.add(g);
        Collections.sort(out, (a, b) -> Long.compare(b.lastPlayed, a.lastPlayed));
        return out.size() > max ? out.subList(0, max) : out;
    }
}
