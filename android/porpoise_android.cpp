/* Porpoise for Android: home, data folder, the app's files, and the Java side.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
#include "porpoise_android.hpp"

#include <SDL3/SDL.h>
#include <SDL3/SDL_system.h>
#include <jni.h>
#include <android/log.h>

#include <cerrno>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dirent.h>
#include <string>
#include <mutex>
#include <deque>
#include <thread>
#include <atomic>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

#include "trace.hpp"

namespace porpoise::android
{
namespace
{
std::string g_home, g_data;
jclass g_activity = nullptr, g_net = nullptr;

void log(const char *text)
{
    __android_log_print(ANDROID_LOG_INFO, "Porpoise", "%s", text);
}

JNIEnv *env()
{
    return static_cast<JNIEnv *>(SDL_GetAndroidJNIEnv());
}

jclass find(JNIEnv *e, const char *name)
{
    jclass local = e->FindClass(name);
    if (!local)
    {
        e->ExceptionClear();
        return nullptr;
    }
    jclass global = static_cast<jclass>(e->NewGlobalRef(local));
    e->DeleteLocalRef(local);
    return global;
}

bool call_bool(const char *method)
{
    JNIEnv *e = env();
    if (!e || !g_activity)
        return false;
    jmethodID m = e->GetStaticMethodID(g_activity, method, "()Z");
    if (!m)
    {
        e->ExceptionClear();
        return false;
    }
    const bool r = e->CallStaticBooleanMethod(g_activity, m);
    if (e->ExceptionCheck())
    {
        e->ExceptionClear();
        return false;
    }
    return r;
}

std::string call_string(const char *method)
{
    JNIEnv *e = env();
    if (!e || !g_activity)
        return "";
    jmethodID m = e->GetStaticMethodID(g_activity, method, "()Ljava/lang/String;");
    if (!m)
    {
        e->ExceptionClear();
        return "";
    }
    jstring s = static_cast<jstring>(e->CallStaticObjectMethod(g_activity, m));
    if (e->ExceptionCheck() || !s)
    {
        e->ExceptionClear();
        return "";
    }
    const char *c = e->GetStringUTFChars(s, nullptr);
    std::string out = c ? c : "";
    e->ReleaseStringUTFChars(s, c);
    e->DeleteLocalRef(s);
    return out;
}

long long call_long(const char *method)
{
    JNIEnv *e = env();
    if (!e || !g_activity)
        return 0;
    jmethodID m = e->GetStaticMethodID(g_activity, method, "()J");
    if (!m)
    {
        e->ExceptionClear();
        return 0;
    }
    const long long r = e->CallStaticLongMethod(g_activity, m);
    if (e->ExceptionCheck())
        e->ExceptionClear();
    return r;
}

bool make_dirs(const std::string &path)
{
    std::string p;
    for (std::size_t i = 0; i <= path.size(); ++i)
        if (i == path.size() || path[i] == '/')
        {
            p = path.substr(0, i);
            if (!p.empty())
                mkdir(p.c_str(), 0777);
        }
    struct stat st{};
    return stat(path.c_str(), &st) == 0 && S_ISDIR(st.st_mode);
}

bool writable(const std::string &dir)
{
    if (!make_dirs(dir))
        return false;
    const std::string probe = dir + "/.porpoise-probe";
    std::FILE *f = std::fopen(probe.c_str(), "w");
    if (!f)
        return false;
    std::fclose(f);
    std::remove(probe.c_str());
    return true;
}

/* The app's files (assets/ and Dolphin's Sys) live in the APK; Porpoise reads
 * them as files, so they're unpacked into its home once per install or update.
 * porpoise-files.txt lists them (tools/build-android.sh writes it). */
bool unpack_files(const std::string &home)
{
    const std::string stamp_path = home + ".files-stamp";
    char stamp[64];
    std::snprintf(stamp, sizeof stamp, "%lld", call_long("apkStamp"));
    {
        std::FILE *f = std::fopen(stamp_path.c_str(), "r");
        char was[64] = {0};
        if (f)
        {
            if (!std::fgets(was, sizeof was, f))
                was[0] = 0;
            std::fclose(f);
        }
        if (std::strcmp(was, stamp) == 0)
            return true;
    }
    std::size_t list_size = 0;
    char *list = static_cast<char *>(SDL_LoadFile("porpoise-files.txt", &list_size));
    if (!list)
    {
        log("android: porpoise-files.txt is missing from the APK");
        return false;
    }
    std::vector<std::string> files;
    char *save = nullptr;
    for (char *line = strtok_r(list, "\n", &save); line; line = strtok_r(nullptr, "\n", &save))
    {
        std::string rel = line;
        while (!rel.empty() && (rel.back() == '\r' || rel.back() == ' '))
            rel.pop_back();
        if (!rel.empty())
            files.push_back(std::move(rel));
    }
    /* Several at a time: thousands of small files, so the storage, not the
     * reading, is what's slow; 4 workers each take every 4th file. */
    std::atomic<int> count{0}, failed{0};
    auto work = [&](std::size_t first, std::size_t step) {
        for (std::size_t i = first; i < files.size(); i += step)
        {
            const std::string &rel = files[i];
            std::size_t size = 0;
            void *data = SDL_LoadFile(("files/" + rel).c_str(), &size);
            if (!data)
            {
                ++failed;
                continue;
            }
            const std::string out = home + rel;
            const std::size_t slash = out.rfind('/');
            if (slash != std::string::npos)
                make_dirs(out.substr(0, slash));
            const std::string tmp = out + ".part";
            if (std::FILE *f = std::fopen(tmp.c_str(), "wb"))
            {
                const bool ok = std::fwrite(data, 1, size, f) == size;
                std::fclose(f);
                if (ok && std::rename(tmp.c_str(), out.c_str()) == 0)
                    ++count;
                else
                    ++failed;
            }
            else
                ++failed;
            SDL_free(data);
        }
    };
    constexpr std::size_t kWorkers = 4;
    std::vector<std::thread> workers;
    for (std::size_t w = 1; w < kWorkers; ++w)
        workers.emplace_back(work, w, kWorkers);
    work(0, kWorkers);
    for (std::thread &t : workers)
        t.join();
    SDL_free(list);
    char line[128];
    std::snprintf(line, sizeof line, "android: unpacked %d files (%d failed)", count.load(), failed.load());
    log(line);
    if (failed == 0)
        if (std::FILE *f = std::fopen(stamp_path.c_str(), "w"))
        {
            std::fputs(stamp, f);
            std::fclose(f);
        }
    return failed == 0;
}

/* <home>/data points at the data folder. */
void link_data(const std::string &home, const std::string &data)
{
    const std::string link = home + "data";
    char was[1024] = {0};
    const ssize_t n = readlink(link.c_str(), was, sizeof was - 1);
    if (n > 0 && data == std::string(was, std::size_t(n)))
        return;
    struct stat st{};
    if (lstat(link.c_str(), &st) == 0)
    {
        if (S_ISLNK(st.st_mode))
            unlink(link.c_str());
        else
        {
            /* A real folder there (an older start): set aside, never deleted. */
            std::rename(link.c_str(), (home + "data-old").c_str());
        }
    }
    if (symlink(data.c_str(), link.c_str()) != 0)
        log(("android: couldn't link data: " + std::string(std::strerror(errno))).c_str());
}
} // namespace

std::string prepare()
{
    JNIEnv *e = env();
    if (e)
    {
        g_activity = find(e, "dev/ripalda/porpoise/PorpoiseActivity");
        g_net = find(e, "dev/ripalda/porpoise/PorpoiseNet");
    }
    const char *internal = SDL_GetAndroidInternalStoragePath();
    g_home = internal ? internal : "/data/local/tmp/porpoise";
    if (g_home.back() != '/')
        g_home += '/';
    make_dirs(g_home);
    unpack_files(g_home);

    /* The storage question, answered in the activity (a second at most when
     * there's nothing to ask; as long as the player takes when there is). */
    for (int waited = 0; !call_bool("storageAnswered") && waited < 600000; waited += 50)
        SDL_Delay(50);

    /* Where the data folder is: chosen once and remembered (data-location.txt),
     * so granting access later doesn't leave saves behind. Settings > System
     * can move it. */
    const std::string remembered_path = g_home + "data-location.txt";
    std::string chosen;
    if (std::FILE *f = std::fopen(remembered_path.c_str(), "r"))
    {
        char buf[1024] = {0};
        if (std::fgets(buf, sizeof buf, f))
            chosen = buf;
        std::fclose(f);
        while (!chosen.empty() && (chosen.back() == '\n' || chosen.back() == '\r'))
            chosen.pop_back();
    }
    if (chosen.empty() || !writable(chosen))
    {
        const std::string shared = call_string("sharedStorage");
        const char *own = SDL_GetAndroidExternalStoragePath();
        if (call_bool("hasAllFilesAccess") && !shared.empty() && writable(shared + "/Porpoise"))
            chosen = shared + "/Porpoise";
        else if (own && writable(own))
            chosen = own;
        else
            chosen = g_home + "userdata";
        make_dirs(chosen);
        if (std::FILE *f = std::fopen(remembered_path.c_str(), "w"))
        {
            std::fputs(chosen.c_str(), f);
            std::fclose(f);
        }
    }
    g_data = chosen;
    make_dirs(g_data + "/games");
    link_data(g_home, g_data);
    /* The trace and the core's log where the player can send them in. */
    {
        const std::string trace = g_home + "trace.txt";
        struct stat st{};
        if (lstat(trace.c_str(), &st) == 0 && !S_ISLNK(st.st_mode))
            std::rename(trace.c_str(), (g_data + "/trace-old.txt").c_str());
        unlink(trace.c_str());
        symlink((g_data + "/trace.txt").c_str(), trace.c_str());
    }
    log(("android: home " + g_home + ", data " + g_data).c_str());
    return g_home;
}

const std::string &data_folder()
{
    return g_data;
}

std::vector<std::string> volumes()
{
    std::vector<std::string> out;
    const std::string shared = call_string("sharedStorage");
    if (!shared.empty())
        out.push_back(shared);
    /* SD cards and USB drives show up as /storage/XXXX-XXXX. */
    if (DIR *d = opendir("/storage"))
    {
        while (dirent *ent = readdir(d))
        {
            const std::string name = ent->d_name;
            if (name == "." || name == ".." || name == "self" || name == "emulated")
                continue;
            const std::string p = "/storage/" + name;
            if (access(p.c_str(), R_OK) == 0)
                out.push_back(p);
        }
        closedir(d);
    }
    if (out.empty())
        out.push_back(g_data);
    return out;
}

std::string device_name()
{
    return call_string("deviceName");
}

void vibrate(int ms, int strength)
{
    JNIEnv *e = env();
    if (!e || !g_activity)
        return;
    static jmethodID m = e->GetStaticMethodID(g_activity, "vibrate", "(II)V");
    if (!m)
    {
        e->ExceptionClear();
        return;
    }
    e->CallStaticVoidMethod(g_activity, m, jint(ms), jint(strength));
    if (e->ExceptionCheck())
        e->ExceptionClear();
}

void open_url(const std::string &url)
{
    JNIEnv *e = env();
    if (!e || !g_activity)
        return;
    jmethodID m = e->GetStaticMethodID(g_activity, "openUrl", "(Ljava/lang/String;)V");
    if (!m)
    {
        e->ExceptionClear();
        return;
    }
    jstring s = e->NewStringUTF(url.c_str());
    e->CallStaticVoidMethod(g_activity, m, s);
    e->DeleteLocalRef(s);
    if (e->ExceptionCheck())
        e->ExceptionClear();
}

void performance_threads(const std::vector<int> &tids, long long target_ns)
{
    JNIEnv *e = env();
    if (!e || !g_activity || tids.empty())
        return;
    jmethodID m = e->GetStaticMethodID(g_activity, "performanceHint", "([IJ)V");
    if (!m)
    {
        e->ExceptionClear();
        return;
    }
    jintArray a = e->NewIntArray(jsize(tids.size()));
    e->SetIntArrayRegion(a, 0, jsize(tids.size()), reinterpret_cast<const jint *>(tids.data()));
    e->CallStaticVoidMethod(g_activity, m, a, jlong(target_ns));
    e->DeleteLocalRef(a);
    if (e->ExceptionCheck())
        e->ExceptionClear();
}

void frame_time(long long ns)
{
    JNIEnv *e = env();
    if (!e || !g_activity)
        return;
    static jmethodID m = e->GetStaticMethodID(g_activity, "reportFrameTime", "(J)V");
    if (!m)
    {
        e->ExceptionClear();
        return;
    }
    e->CallStaticVoidMethod(g_activity, m, jlong(ns));
    if (e->ExceptionCheck())
        e->ExceptionClear();
}

void init_classes(void *jni_env)
{
    JNIEnv *e = static_cast<JNIEnv *>(jni_env);
    if (!e)
        return;
    if (!g_activity)
        g_activity = find(e, "dev/ripalda/porpoise/PorpoiseActivity");
    if (!g_net)
        g_net = find(e, "dev/ripalda/porpoise/PorpoiseNet");
}

namespace
{
std::mutex g_menu_lock;
std::deque<std::string> g_menu_commands;

void call_static_string(const char *method, const std::string &arg)
{
    JNIEnv *e = env();
    if (!e || !g_activity)
        return;
    jmethodID m = e->GetStaticMethodID(g_activity, method, "(Ljava/lang/String;)V");
    if (!m)
    {
        e->ExceptionClear();
        return;
    }
    jstring s = e->NewStringUTF(arg.c_str());
    e->CallStaticVoidMethod(g_activity, m, s);
    if (e->ExceptionCheck())
        e->ExceptionClear();
    e->DeleteLocalRef(s);
}
} // namespace

void show_game_menu(const std::string &info)
{
    {
        std::lock_guard<std::mutex> lock(g_menu_lock);
        g_menu_commands.clear();
    }
    call_static_string("showGameMenu", info);
}

std::string take_menu_command()
{
    std::lock_guard<std::mutex> lock(g_menu_lock);
    if (g_menu_commands.empty())
        return {};
    std::string c = std::move(g_menu_commands.front());
    g_menu_commands.pop_front();
    return c;
}

void menu_event(const std::string &event)
{
    call_static_string("gameMenuEvent", event);
}

void hide_game_menu()
{
    call_static_string("hideGameMenu", "");
}

void push_menu_command(const std::string &c)
{
    std::lock_guard<std::mutex> lock(g_menu_lock);
    g_menu_commands.push_back(c);
}

void finish_engine()
{
    JNIEnv *e = env();
    if (!e || !g_activity)
        return;
    jmethodID m = e->GetStaticMethodID(g_activity, "finishEngine", "()V");
    if (!m)
    {
        e->ExceptionClear();
        return;
    }
    e->CallStaticVoidMethod(g_activity, m);
    if (e->ExceptionCheck())
        e->ExceptionClear();
}

void *net_class()
{
    return g_net;
}
} // namespace porpoise::android

/* The menu's buttons (PorpoiseActivity's GameMenu, on Android's UI thread). */
extern "C" JNIEXPORT void JNICALL Java_dev_ripalda_porpoise_Native_menuCommand(JNIEnv *e, jclass, jstring cmd)
{
    if (!cmd)
        return;
    const char *c = e->GetStringUTFChars(cmd, nullptr);
    porpoise::android::push_menu_command(c ? c : "");
    e->ReleaseStringUTFChars(cmd, c);
}
