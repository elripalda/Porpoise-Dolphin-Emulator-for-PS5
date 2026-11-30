/* Porpoise for Android: HTTPS through Android's own stack (PorpoiseNet.java),
 * behind the same Session the PS5 build makes with libSceHttp. GETs (covers,
 * game info, shader lists, the compatibility list, updates) and form POSTs
 * (RetroAchievements).
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
#include "porpoise_http.hpp"

#include <SDL3/SDL.h>
#include <SDL3/SDL_system.h>
#include <jni.h>

#include <mutex>
#include <string>

#include "porpoise_android.hpp"
#include "trace.hpp"

namespace porpoise::http
{
namespace
{
JNIEnv *env()
{
    return static_cast<JNIEnv *>(SDL_GetAndroidJNIEnv());
}

/* One request: status, then the body in pieces. */
int fetch(const char *agent, const std::string &url, const std::string *form,
          const std::vector<std::pair<std::string, std::string>> *headers, std::vector<std::uint8_t> &out,
          std::size_t limit, const std::function<bool(std::size_t)> &progress, bool body_on_error)
{
    out.clear();
    JNIEnv *e = env();
    jclass net = static_cast<jclass>(porpoise::android::net_class());
    if (!e || !net)
        return -1;
    e->PushLocalFrame(32);
    int status = -1;
    jmethodID open = e->GetStaticMethodID(net, "open",
                                          "(Ljava/lang/String;Ljava/lang/String;[B[Ljava/lang/String;)Ldev/ripalda/porpoise/PorpoiseNet;");
    jmethodID status_m = e->GetMethodID(net, "status", "()I");
    jmethodID read_m = e->GetMethodID(net, "read", "([B)I");
    jmethodID close_m = e->GetMethodID(net, "close", "()V");
    if (open && status_m && read_m && close_m)
    {
        jstring jurl = e->NewStringUTF(url.c_str());
        jstring jagent = e->NewStringUTF(agent);
        jbyteArray jform = nullptr;
        if (form)
        {
            jform = e->NewByteArray(jsize(form->size()));
            e->SetByteArrayRegion(jform, 0, jsize(form->size()), reinterpret_cast<const jbyte *>(form->data()));
        }
        jobjectArray jheaders = nullptr;
        if (headers && !headers->empty())
        {
            jheaders = e->NewObjectArray(jsize(headers->size() * 2), e->FindClass("java/lang/String"), nullptr);
            for (std::size_t i = 0; i < headers->size(); ++i)
            {
                e->SetObjectArrayElement(jheaders, jsize(i * 2), e->NewStringUTF((*headers)[i].first.c_str()));
                e->SetObjectArrayElement(jheaders, jsize(i * 2 + 1), e->NewStringUTF((*headers)[i].second.c_str()));
            }
        }
        jobject conn = e->CallStaticObjectMethod(net, open, jurl, jagent, jform, jheaders);
        if (e->ExceptionCheck())
        {
            e->ExceptionClear();
            conn = nullptr;
        }
        if (conn)
        {
            status = e->CallIntMethod(conn, status_m);
            if (status == 200 || (body_on_error && status > 0))
            {
                jbyteArray buf = e->NewByteArray(64 * 1024);
                for (;;)
                {
                    const int n = e->CallIntMethod(conn, read_m, buf);
                    if (e->ExceptionCheck())
                    {
                        e->ExceptionClear();
                        status = -1;
                        break;
                    }
                    if (n < 0)
                    {
                        status = -1;
                        break;
                    }
                    if (n == 0)
                        break;
                    const std::size_t at = out.size();
                    if (at + std::size_t(n) > limit)
                    {
                        status = -1;
                        break;
                    }
                    out.resize(at + std::size_t(n));
                    e->GetByteArrayRegion(buf, 0, n, reinterpret_cast<jbyte *>(out.data() + at));
                    if (progress && !progress(out.size()))
                    {
                        status = -1;
                        break;
                    }
                }
            }
            e->CallVoidMethod(conn, close_m);
            if (e->ExceptionCheck())
                e->ExceptionClear();
        }
    }
    else
        e->ExceptionClear();
    e->PopLocalFrame(nullptr);
    if (!body_on_error && status != 200 && status != -1)
        out.clear();
    return status;
}
} // namespace

bool Session::init()
{
    pool_ = 1;
    return porpoise::android::net_class() != nullptr;
}

void Session::term()
{
    pool_ = -1;
}

int Session::get(const std::string &url, std::vector<std::uint8_t> &out,
                 const std::function<bool(std::size_t)> &progress, std::size_t limit)
{
    if (pool_ < 0 && !init())
        return -1;
    return fetch(agent_, url, nullptr, nullptr, out, limit, progress, false);
}

int Session::request(const std::string &url, const std::string *form, std::vector<std::uint8_t> &out,
                     std::size_t limit, const std::vector<std::pair<std::string, std::string>> *headers)
{
    if (pool_ < 0 && !init())
        return -1;
    return fetch(agent_, url, form, headers, out, limit, {}, true);
}
} // namespace porpoise::http
