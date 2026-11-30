/* Porpoise for Android: what the Android app (dev.ripalda.porpoise.Native)
 * asks of the shared C++ code, so the app's library is the engine's: the same
 * search, disc headers, titles, GameTDB covers and game info, favourites and
 * play time.
 *
 * Runs in the app's own process (not the engine's): no SDL window there, so
 * nothing here touches SDL beyond its JNI environment for downloads.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
#include <jni.h>

#include <mutex>
#include <string>
#include <sys/stat.h>
#include <vector>

#include "porpoise_android.hpp"
#include "porpoise_covers.hpp"
#include "ui_cheats.hpp"
#include "ui_library.hpp"

namespace
{
std::mutex g_lock;
porpoise::ui::Library g_library;
std::string g_data; /* the data folder: <home>/data */
bool g_cache_set = false;

std::string str(JNIEnv *e, jstring s)
{
    if (!s)
        return {};
    const char *c = e->GetStringUTFChars(s, nullptr);
    std::string out = c ? c : "";
    e->ReleaseStringUTFChars(s, c);
    return out;
}

std::vector<std::string> strs(JNIEnv *e, jobjectArray a)
{
    std::vector<std::string> out;
    if (!a)
        return out;
    const jsize n = e->GetArrayLength(a);
    for (jsize i = 0; i < n; ++i)
    {
        jstring s = static_cast<jstring>(e->GetObjectArrayElement(a, i));
        out.push_back(str(e, s));
        e->DeleteLocalRef(s);
    }
    return out;
}

bool exists(const std::string &p)
{
    struct stat st{};
    return stat(p.c_str(), &st) == 0;
}

std::string info_path(const std::string &lang)
{
    if (lang.empty() || lang == "EN")
        return g_data + "/info.tsv";
    std::string lower = lang;
    for (char &c : lower)
        if (c >= 'A' && c <= 'Z')
            c = char(c - 'A' + 'a');
    const std::string own = g_data + "/info-" + lower + ".tsv";
    return own;
}

/* A field for the table the app reads: no tabs or line breaks in it. */
std::string clean(std::string s)
{
    for (char &c : s)
        if (c == '\t' || c == '\n' || c == '\r')
            c = ' ';
    return s;
}

porpoise::ui::Game *find(const std::string &key)
{
    for (porpoise::ui::Game &g : g_library.games())
        if (porpoise::ui::Library::key_of(g) == key || g.path == key)
            return &g;
    return nullptr;
}
} // namespace

extern "C"
{
    /* Once, on the app's main thread: the classes the downloads' JNI calls use. */
    JNIEXPORT void JNICALL Java_dev_ripalda_porpoise_Native_init(JNIEnv *e, jclass, jstring data)
    {
        porpoise::android::init_classes(e);
        std::lock_guard<std::mutex> lock(g_lock);
        g_data = str(e, data);
        if (!g_cache_set)
        {
            porpoise::ui::set_header_cache(g_data + "/disc-cache.tsv");
            g_cache_set = true;
        }
    }

    /* The library: every game in roots (four folders down) and the folders
     * the player chose, as a table, one game a line:
     * key, path, id, title, platform, kind, format, region, bytes,
     * last played, play seconds, favourite, cover, synopsis, developer,
     * publisher, released, genre, players, disc number, settings key. */
    JNIEXPORT jstring JNICALL Java_dev_ripalda_porpoise_Native_scan(JNIEnv *e, jclass, jobjectArray roots,
                                                                   jobjectArray folders, jstring lang)
    {
        std::lock_guard<std::mutex> lock(g_lock);
        porpoise::ui::LibraryPaths paths;
        paths.roots = strs(e, roots);
        paths.deep = strs(e, folders);
        paths.covers = g_data + "/covers";
        paths.state = g_data + "/library.txt";
        const std::string own = info_path(str(e, lang));
        paths.info = exists(own) ? own : g_data + "/info.tsv";
        g_library.scan(paths);
        g_library.load_info();
        std::string out;
        for (const porpoise::ui::Game &g : g_library.games())
        {
            if (g.boot_menu)
                continue;
            const std::string cover = g_library.cover_path(g);
            const std::string title = !g.db_title.empty() ? g.db_title : g.title;
            out += clean(porpoise::ui::Library::key_of(g)) + '\t' + clean(g.path) + '\t' + clean(g.id) + '\t' +
                   clean(title) + '\t' + clean(g.platform) + '\t' + clean(g.kind) + '\t' + clean(g.format) + '\t' +
                   clean(g.region) + '\t' + std::to_string(g.bytes) + '\t' + std::to_string(g.last_played) + '\t' +
                   std::to_string(g.play_seconds) + '\t' + (g.favourite ? "1" : "0") + '\t' + clean(cover) + '\t' +
                   clean(g.synopsis) + '\t' + clean(g.developer) + '\t' + clean(g.publisher) + '\t' +
                   clean(g.released) + '\t' + clean(g.genre) + '\t' + std::to_string(g.players) + '\t' +
                   std::to_string(g.disc_number) + '\t' + clean(porpoise::ui::Library::settings_key_of(g)) + '\n';
        }
        return e->NewStringUTF(out.c_str());
    }

    /* A game's favourite mark, flipped and kept (library.txt). */
    JNIEXPORT jboolean JNICALL Java_dev_ripalda_porpoise_Native_toggleFavourite(JNIEnv *e, jclass, jstring key)
    {
        std::lock_guard<std::mutex> lock(g_lock);
        porpoise::ui::Game *g = find(str(e, key));
        if (!g)
            return JNI_FALSE;
        g_library.toggle_favourite(*g);
        g_library.save();
        return g->favourite ? JNI_TRUE : JNI_FALSE;
    }

    /* Box art and game info from GameTDB for the library's games, in the
     * background (porpoise_covers): what's missing, or again when forced. */
    JNIEXPORT jboolean JNICALL Java_dev_ripalda_porpoise_Native_fetchArt(JNIEnv *e, jclass, jboolean covers,
                                                                        jboolean info, jstring lang, jboolean force)
    {
        porpoise::covers::Request request;
        {
            std::lock_guard<std::mutex> lock(g_lock);
            request.dir = g_data + "/covers";
            for (const porpoise::ui::Game &g : g_library.games())
                if (!g.id.empty())
                    request.ids.push_back(g.id);
        }
        const std::string l = str(e, lang);
        request.covers = covers;
        request.discs = false;
        request.force = force;
        if (info)
        {
            request.info_path = info_path(l);
            request.info_lang = l.empty() ? "EN" : l;
        }
        if (covers || info)
            request.feed_path = g_data + "/recommended.ini";
        return porpoise::covers::start(request) ? JNI_TRUE : JNI_FALSE;
    }

    /* The next game whose art just arrived (its disc ID), or null. "*info"
     * when the game info table was just written. */
    JNIEXPORT jstring JNICALL Java_dev_ripalda_porpoise_Native_takeArt(JNIEnv *e, jclass)
    {
        std::string id;
        if (porpoise::covers::take_ready(id))
            return e->NewStringUTF(id.c_str());
        if (porpoise::covers::take_info_ready())
            return e->NewStringUTF("*info");
        return nullptr;
    }

    /* "Getting Covers 3 Of 12" style progress: phase, done, total; null when idle. */
    JNIEXPORT jintArray JNICALL Java_dev_ripalda_porpoise_Native_artProgress(JNIEnv *e, jclass)
    {
        int phase = 0, done = 0, total = 0;
        if (!porpoise::covers::progress(phase, done, total))
            return nullptr;
        jintArray a = e->NewIntArray(3);
        const jint v[3] = {phase, done, total};
        e->SetIntArrayRegion(a, 0, 3, v);
        return a;
    }

    /* A game's cheats and patches (Dolphin's lists and the player's own), one
     * a line: kind, name (with its '$'), on by itself, the player's own, what
     * it is. The game's settings turn them on and off (ui_cheats.hpp). */
    JNIEXPORT jstring JNICALL Java_dev_ripalda_porpoise_Native_cheats(JNIEnv *e, jclass, jstring sys, jstring own,
                                                                     jstring id, jboolean wii)
    {
        const std::string game = str(e, id);
        std::string out;
        if (game.size() == 6)
            for (const porpoise::ui::Cheat &c : porpoise::ui::cheats_for(str(e, sys), game, str(e, own), wii))
                out += clean(c.kind) + '\t' + clean(c.name) + '\t' + (c.default_on ? "1" : "0") + '\t' + (c.own ? "1" : "0") +
                       '\t' + clean(porpoise::ui::cheat_help(c)) + '\n';
        return e->NewStringUTF(out.c_str());
    }

    JNIEXPORT void JNICALL Java_dev_ripalda_porpoise_Native_stopArt(JNIEnv *, jclass)
    {
        porpoise::covers::stop();
    }
}
