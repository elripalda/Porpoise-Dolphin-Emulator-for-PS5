/* Porpoise - HTTPS through the console's own libSceNet / libSceSsl / libSceHttp2.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * The way the payload SDK's http2_get sample and PS5SX2's cover fetcher
 * (ps5/frontend/fe_ps5.cpp) use these libraries. */
#include "porpoise_http.hpp"

#include <algorithm>
#include <arpa/inet.h>
#include <condition_variable>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <netinet/in.h>
#include <poll.h>
#include <sys/socket.h>
#include <unistd.h>

#include "porpoise_dns.hpp"
#include "trace.hpp"

extern "C"
{
    int sceNetInit(void);
    int sceNetPoolCreate(const char *name, int size, int flags);
    int sceNetPoolDestroy(int pool);
    int sceSslInit(std::size_t pool_size);
    int sceSslTerm(int ctx);
    int sceHttp2Init(int net_pool, int ssl_ctx, std::size_t pool_size, int max_requests);
    int sceHttp2Term(int ctx);
    int sceHttp2CreateTemplate(int ctx, const char *user_agent, int http_version, int auto_proxy);
    int sceHttp2DeleteTemplate(int tmpl);
    int sceHttp2CreateRequestWithURL(int tmpl, const char *method, const char *url, std::uint64_t content_length);
    int sceHttp2DeleteRequest(int req);
    int sceHttp2SendRequest(int req, const void *data, std::size_t size);
    int sceHttp2GetStatusCode(int req, int *status);
    int sceHttp2ReadData(int req, void *data, std::size_t size);
    int sceHttp2SetResolveTimeOut(int id, std::uint32_t usec);
    int sceHttp2SetConnectTimeOut(int id, std::uint32_t usec);
    int sceHttp2SetSendTimeOut(int id, std::uint32_t usec);
    int sceHttp2SetRecvTimeOut(int id, std::uint32_t usec);
    int sceHttp2SetTimeOut(int id, std::uint32_t usec);
    int sceHttp2SetAutoRedirect(int id, int enable);
    int sceHttp2AddRequestHeader(int id, const char *name, const char *value, std::uint32_t mode);
    int sceNetCtlInit(void);
    void sceNetCtlTerm(void);
    int sceNetCtlGetState(int *state);
}

namespace porpoise::http
{
namespace
{
/* One session at a time across Porpoise. A flag, not a mutex: a session may
 * be closed on another thread than the one that opened it (RetroAchievements:
 * opened by the core's request thread, closed when the game ends), and a
 * pthread mutex may only be unlocked by its owner. */
std::mutex g_one_lock;
std::condition_variable g_one_free;
bool g_one_busy = false;

/* 5.0 Beta 3 (issue #44): GameTDB's art when the console's own lookups fail.
 * Jailbreaks that point the console's DNS at a local blocker (Y2JB's
 * 127.0.0.2 with NanoDNS) can leave libSceHttp2 unable to find any name; the
 * art then comes over plain HTTP from GameTDB, its address asked of a public
 * DNS server. Only for art.gametdb.com (public pictures, no account). */
bool plain_host(const std::string &url, std::string &host, std::string &path)
{
    const std::string kHost = "art.gametdb.com";
    for (const char *scheme : {"https://", "http://"})
    {
        const std::string pre = std::string(scheme) + kHost + "/";
        if (url.compare(0, pre.size(), pre) == 0)
        {
            host = kHost;
            path = url.substr(pre.size() - 1);
            return true;
        }
    }
    return false;
}

bool public_lookup(const std::string &host, std::uint32_t &address)
{
    static std::mutex lock;
    static std::uint32_t kept = 0;
    {
        std::lock_guard<std::mutex> l(lock);
        if (kept)
        {
            address = kept;
            return true;
        }
    }
    for (const char *server : {"1.1.1.1", "8.8.8.8", "9.9.9.9"})
    {
        int ms = 0;
        std::string text;
        if (porpoise::dns::probe(server, host, ms, text) == 1)
        {
            in_addr a{};
            if (inet_pton(AF_INET, text.c_str(), &a) == 1)
            {
                std::lock_guard<std::mutex> l(lock);
                kept = address = a.s_addr;
                ps5::debug::mark(("http: " + host + " is " + text + " (asked " + server + ")").c_str());
                return true;
            }
        }
    }
    return false;
}

int plain_get(const std::string &host, const std::string &path, std::vector<std::uint8_t> &out, std::size_t limit)
{
    out.clear();
    std::uint32_t address = 0;
    if (!public_lookup(host, address))
        return -1;
    const int fd = ::socket(AF_INET, SOCK_STREAM, 0);
    if (fd < 0)
        return -1;
    sockaddr_in sa{};
    sa.sin_family = AF_INET;
    sa.sin_port = htons(80);
    sa.sin_addr.s_addr = address;
    timeval tv{15, 0};
    ::setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof tv);
    ::setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &tv, sizeof tv);
    if (::connect(fd, reinterpret_cast<sockaddr *>(&sa), sizeof sa) != 0)
    {
        ::close(fd);
        return -1;
    }
    const std::string req = "GET " + path + " HTTP/1.0\r\nHost: " + host +
                            "\r\nUser-Agent: Porpoise\r\nConnection: close\r\n\r\n";
    if (::send(fd, req.data(), req.size(), 0) != static_cast<ssize_t>(req.size()))
    {
        ::close(fd);
        return -1;
    }
    std::vector<std::uint8_t> all;
    std::uint8_t buf[16384];
    for (;;)
    {
        const ssize_t n = ::recv(fd, buf, sizeof buf, 0);
        if (n <= 0)
            break;
        all.insert(all.end(), buf, buf + n);
        if (all.size() > limit + 65536)
        {
            ::close(fd);
            return -1;
        }
    }
    ::close(fd);
    static const std::uint8_t kEnd[] = {'\r', '\n', '\r', '\n'};
    const auto head_end = std::search(all.begin(), all.end(), kEnd, kEnd + 4);
    if (head_end == all.end())
        return -1;
    const std::string head(all.begin(), head_end);
    int status = -1;
    if (std::sscanf(head.c_str(), "HTTP/%*d.%*d %d", &status) != 1)
        return -1;
    if (status == 200)
        out.assign(head_end + 4, all.end());
    return status;
}
}

bool Session::init()
{
    {
        std::unique_lock<std::mutex> lock(g_one_lock);
        g_one_free.wait(lock, [] { return !g_one_busy; });
        g_one_busy = true;
    }
    locked_ = true;
    const int nc = sceNetCtlInit();
    netctl_ = nc == 0;
    int state[4] = {-1, 0, 0, 0};
    const int gs = sceNetCtlGetState(state);
    if (gs == 0 && state[0] >= 0 && state[0] < 3)
    {
        /* 5.0 Beta 3 (#44): only noted. Some jailbreak setups report it while
         * the network works; a request that can't reach anything fails anyway. */
        ps5::debug::mark_value((std::string(name_) + ": the console says it isn't online; trying anyway").c_str(),
                               state[0]);
        if (state[0] == 0)
            return false; /* no cable or Wi-Fi at all */
    }
    (void)sceNetInit(); /* an error only means it is up already */
    pool_ = sceNetPoolCreate(name_, 64 * 1024, 0);
    ssl_ = pool_ >= 0 ? sceSslInit(256 * 1024) : -1;
    ctx_ = ssl_ >= 0 ? sceHttp2Init(pool_, ssl_, 256 * 1024, 1) : -1;
    tmpl_ = ctx_ >= 0 ? sceHttp2CreateTemplate(ctx_, agent_, 3, 1) : -1;
    char line[160];
    std::snprintf(line, sizeof line, "%s: https pool %#x ssl %#x http2 %#x template %#x", name_, unsigned(pool_),
                  unsigned(ssl_), unsigned(ctx_), unsigned(tmpl_));
    ps5::debug::mark(line);
    return tmpl_ >= 0;
}

void Session::term()
{
    if (tmpl_ >= 0)
        sceHttp2DeleteTemplate(tmpl_);
    if (ctx_ >= 0)
        sceHttp2Term(ctx_);
    if (ssl_ >= 0)
        sceSslTerm(ssl_);
    if (pool_ >= 0)
        sceNetPoolDestroy(pool_);
    if (netctl_)
        sceNetCtlTerm();
    tmpl_ = ctx_ = ssl_ = pool_ = -1;
    netctl_ = false;
    if (locked_)
    {
        locked_ = false;
        {
            std::lock_guard<std::mutex> lock(g_one_lock);
            g_one_busy = false;
        }
        g_one_free.notify_one();
    }
}

int Session::get(const std::string &url, std::vector<std::uint8_t> &out,
                 const std::function<bool(std::size_t)> &progress, std::size_t limit)
{
    const int status = get_console(url, out, progress, limit);
    std::string host, path;
    if (status < 0 && plain_host(url, host, path))
    {
        const int plain = plain_get(host, path, out, limit);
        if (!plain_told_)
        {
            plain_told_ = true;
            ps5::debug::mark_value(("http: " + url + ": the console's request failed; plain HTTP").c_str(), plain);
        }
        return plain;
    }
    return status;
}

int Session::get_console(const std::string &url, std::vector<std::uint8_t> &out,
                         const std::function<bool(std::size_t)> &progress, std::size_t limit)
{
    out.clear();
    if (tmpl_ < 0)
        return -1;
    const int req = sceHttp2CreateRequestWithURL(tmpl_, "GET", url.c_str(), 0);
    if (req < 0)
        return -1;
    sceHttp2SetResolveTimeOut(req, 10 * 1000 * 1000);
    sceHttp2SetConnectTimeOut(req, 10 * 1000 * 1000);
    sceHttp2SetSendTimeOut(req, 10 * 1000 * 1000);
    sceHttp2SetRecvTimeOut(req, 20 * 1000 * 1000);
    sceHttp2SetTimeOut(req, progress ? 600 * 1000 * 1000 : 25 * 1000 * 1000);
    sceHttp2SetAutoRedirect(req, 1);
    int status = -1;
    if (sceHttp2SendRequest(req, nullptr, 0) != 0 || sceHttp2GetStatusCode(req, &status) != 0)
        status = -1;
    else if (status == 200)
    {
        std::vector<std::uint8_t> buf(64 * 1024);
        for (;;)
        {
            const int n = sceHttp2ReadData(req, buf.data(), buf.size());
            if (n < 0)
            {
                status = -1;
                break;
            }
            if (n == 0)
                break;
            out.insert(out.end(), buf.begin(), buf.begin() + n);
            if (out.size() > limit || (progress && !progress(out.size())))
            {
                status = -1;
                break;
            }
        }
    }
    sceHttp2DeleteRequest(req);
    return status;
}
int Session::request(const std::string &url, const std::string *form, std::vector<std::uint8_t> &out,
                     std::size_t limit, const std::vector<std::pair<std::string, std::string>> *headers)
{
    out.clear();
    if (tmpl_ < 0)
        return -1;
    const int req = sceHttp2CreateRequestWithURL(tmpl_, form ? "POST" : "GET", url.c_str(),
                                                 form ? std::uint64_t(form->size()) : 0);
    if (req < 0)
        return -1;
    sceHttp2SetResolveTimeOut(req, 10 * 1000 * 1000);
    sceHttp2SetConnectTimeOut(req, 10 * 1000 * 1000);
    sceHttp2SetSendTimeOut(req, 10 * 1000 * 1000);
    sceHttp2SetRecvTimeOut(req, 20 * 1000 * 1000);
    sceHttp2SetTimeOut(req, 30 * 1000 * 1000);
    sceHttp2SetAutoRedirect(req, 1);
    /* A body of another kind (Wii System Update's SOAP request) brings its
     * own headers; a form, the form's. */
    if (headers)
        for (const auto &[name, value] : *headers)
            sceHttp2AddRequestHeader(req, name.c_str(), value.c_str(), 0 /* overwrite */);
    else if (form)
        sceHttp2AddRequestHeader(req, "Content-Type", "application/x-www-form-urlencoded", 0 /* overwrite */);
    int status = -1;
    if (sceHttp2SendRequest(req, form ? form->data() : nullptr, form ? form->size() : 0) != 0 ||
        sceHttp2GetStatusCode(req, &status) != 0)
        status = -1;
    else
    {
        std::vector<std::uint8_t> buf(16 * 1024);
        for (;;)
        {
            const int n = sceHttp2ReadData(req, buf.data(), buf.size());
            if (n < 0)
            {
                status = -1;
                break;
            }
            if (n == 0)
                break;
            out.insert(out.end(), buf.begin(), buf.begin() + n);
            if (out.size() > limit)
            {
                status = -1;
                break;
            }
        }
    }
    sceHttp2DeleteRequest(req);
    return status;
}
} // namespace porpoise::http
