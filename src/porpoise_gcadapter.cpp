/* Porpoise 5.0 - the GameCube controller adapter (porpoise_gcadapter.hpp says
 * what and why).
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * The node's transfer table, opened once while the adapter is there:
 *
 *   transfer 1, 2  two reads armed on the interrupt IN (the reports)
 *   transfer 3     the interrupt OUT (start, rumble)
 *
 * One thread touches the node: it collects finished reads (USB_FS_COMPLETE,
 * which never waits), arms them again and sends the rumble when it changes,
 * about every 2 ms. What it reads is published under g_lock. */
#include "porpoise_gcadapter.hpp"

#include <algorithm>
#include <atomic>
#include <cerrno>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <vector>

#include "porpoise_ns2gc.hpp" /* the Button bits */

#ifdef PORPOISE_DESKTOP
namespace porpoise::gcadapter
{
void start() {}
bool close_for_exit(unsigned) { return true; }
Status status() { return {}; }
Pad pad(int) { return {}; }
void set_rumble(int, bool) {}
} // namespace porpoise::gcadapter
#else

#include <fcntl.h>
#include <pthread.h>
#include <sys/ioctl.h>
#include <time.h>
#include <unistd.h>

#include <ps5platform/libc.h> /* ps5_opendir */
#include "porpoise_dolphinbar.hpp"
#include "porpoise_ugen.hpp"
#include "porpoise_usbhid.hpp"
#include "title_threads.hpp"

namespace porpoise::gcadapter
{
namespace
{
using namespace porpoise::ugen;
namespace n2 = porpoise::ns2gc;

void logf(const char *fmt, ...) __attribute__((format(printf, 1, 2)));
void logf(const char *fmt, ...)
{
    char line[400];
    va_list ap;
    va_start(ap, fmt);
    std::vsnprintf(line, sizeof line, fmt, ap);
    va_end(ap);
    porpoise::dolphinbar::log("%s", line);
}

std::uint64_t now_ms()
{
    timespec t{};
    clock_gettime(CLOCK_MONOTONIC, &t);
    return std::uint64_t(t.tv_sec) * 1000u + std::uint64_t(t.tv_nsec) / 1000000u;
}

constexpr const char *kConsoleBluetooth = "ugen0.2";
constexpr int kTransfers = 4;
constexpr int kReadA = 1, kReadB = 2, kOut = 3;
constexpr std::uint32_t kBuf = 64;
constexpr std::uint32_t kReport = 37;

std::mutex g_lock;
Status g_status;
Pad g_pads[kPorts];
std::atomic<bool> g_started{false}, g_run{false}, g_finished{true};
std::atomic<unsigned> g_rumble{0}; /* bit per port */

struct Device
{
    std::string node;
    int fd = -1;
    bool dead = false;
    std::uint8_t ep_in = 0, ep_out = 0;
    std::uint16_t in_size = kReport, out_size = 5;
    FsEndpoint eps[kTransfers];
    void *buf_ptr[kTransfers];
    std::uint32_t buf_len[kTransfers];
    std::uint8_t buf[kTransfers][kBuf];
    bool opened[kTransfers];
    bool pending[kTransfers];
    bool clear_stall = false;
    unsigned sent_rumble = 0;
    std::uint64_t rumble_at = 0;
    unsigned errors = 0;
};

void mark_dead(Device &d, const char *what)
{
    if (!d.dead)
        logf("gcadapter: %s: %s failed (errno %d): the adapter is gone", d.node.c_str(), what, errno);
    d.dead = true;
}

/* A report onto the four pads. */
void handle_report(const std::uint8_t *r, std::uint32_t len)
{
    if (len < kReport || r[0] != 0x21)
        return;
    int count = 0;
    bool power = false;
    Pad pads[kPorts];
    for (int i = 0; i < kPorts; ++i)
    {
        const std::uint8_t *c = r + 1 + 9 * i;
        const int type = c[0] >> 4;
        power |= (c[0] & 0x04) != 0;
        Pad &p = pads[i];
        if (type != 1 && type != 2)
            continue;
        ++count;
        p.connected = true;
        p.wireless = type == 2;
        const std::uint8_t b1 = c[1], b2 = c[2];
        std::uint32_t b = 0;
        if (b1 & 0x01)
            b |= n2::GcA;
        if (b1 & 0x02)
            b |= n2::GcB;
        if (b1 & 0x04)
            b |= n2::GcX;
        if (b1 & 0x08)
            b |= n2::GcY;
        if (b1 & 0x10)
            b |= n2::GcLeft;
        if (b1 & 0x20)
            b |= n2::GcRight;
        if (b1 & 0x40)
            b |= n2::GcDown;
        if (b1 & 0x80)
            b |= n2::GcUp;
        if (b2 & 0x01)
            b |= n2::GcStart;
        if (b2 & 0x02)
            b |= n2::GcZ;
        if (b2 & 0x04)
            b |= n2::GcR;
        if (b2 & 0x08)
            b |= n2::GcL;
        p.buttons = b;
        /* Sticks: 0..255 about 128, up positive as sent; libretro wants up
         * negative. A little dead zone (a worn stick rests a few counts off). */
        auto axis = [](std::uint8_t v, bool flip) {
            int d = int(v) - 128;
            if (d > -6 && d < 6)
                d = 0;
            int out = std::clamp(d * 32767 / 100, -32767, 32767); /* a GameCube stick reaches about 100 */
            return std::int16_t(flip ? -out : out);
        };
        p.lx = axis(c[3], false);
        p.ly = axis(c[4], true);
        p.rx = axis(c[5], false);
        p.ry = axis(c[6], true);
        auto trig = [](std::uint8_t v) {
            const int t = std::max(0, int(v) - 30); /* rests near 30 */
            return std::int16_t(std::min(32767, t * 32767 / 180));
        };
        p.lt = trig(c[7]);
        p.rt = trig(c[8]);
    }
    std::lock_guard<std::mutex> g(g_lock);
    for (int i = 0; i < kPorts; ++i)
        g_pads[i] = pads[i];
    g_status.controllers = count;
    g_status.rumble_power = power;
    ++g_status.reports;
}

void reap(Device &d)
{
    for (;;)
    {
        FsIndex c{};
        if (::ioctl(d.fd, kFsComplete, &c) != 0)
        {
            if (errno == ENXIO || errno == ENODEV)
                mark_dead(d, "USB_FS_COMPLETE");
            return;
        }
        const int t = c.ep_index;
        if (t <= 0 || t >= kTransfers)
            continue;
        d.pending[t] = false;
        if (t != kReadA && t != kReadB)
            continue;
        const int status = d.eps[t].status;
        if (status == 0 && d.eps[t].aFrames > 0)
            handle_report(d.buf[t], d.buf_len[t]);
        else if (status != 0 && status != kErrCancelled)
        {
            d.clear_stall = true;
            if (d.errors++ < 5)
                logf("gcadapter: %s: read status %d", d.node.c_str(), status);
        }
    }
}

bool start_transfer(Device &d, int t, std::uint32_t len, std::uint16_t flags, std::uint16_t timeout)
{
    d.buf_len[t] = len;
    d.eps[t].nFrames = 1;
    d.eps[t].aFrames = 0;
    d.eps[t].status = 0;
    d.eps[t].flags = flags;
    d.eps[t].timeout = timeout;
    FsIndex s{std::uint8_t(t)};
    if (::ioctl(d.fd, kFsStart, &s) != 0)
    {
        if (errno == ENXIO || errno == ENODEV)
            mark_dead(d, "USB_FS_START");
        return false;
    }
    d.pending[t] = true;
    return true;
}

bool send(Device &d, const std::uint8_t *data, std::uint32_t len)
{
    if (!d.opened[kOut] || d.pending[kOut])
        return false;
    std::memcpy(d.buf[kOut], data, len);
    if (!start_transfer(d, kOut, len, 0, 200))
        return false;
    const std::uint64_t until = now_ms() + 250;
    while (d.pending[kOut] && !d.dead && now_ms() < until)
    {
        reap(d);
        if (d.pending[kOut])
            ::usleep(1000);
    }
    if (d.pending[kOut])
    {
        FsIndex s{kOut};
        ::ioctl(d.fd, kFsStop, &s);
        return false;
    }
    return d.eps[kOut].status == 0;
}

void arm_reads(Device &d)
{
    for (int t : {kReadA, kReadB})
    {
        if (!d.opened[t] || d.pending[t] || d.dead)
            continue;
        std::uint16_t flags = kFlagSingleShortOk;
        if (d.clear_stall)
        {
            flags |= kFlagClearStall;
            d.clear_stall = false;
        }
        start_transfer(d, t, std::min<std::uint32_t>(kBuf, std::max<std::uint32_t>(d.in_size, kReport)), flags, 0);
    }
}

bool read_layout(Device &d)
{
    std::uint8_t cfg[256];
    GenDescriptor g{};
    g.ugd_data = cfg;
    g.ugd_maxlen = sizeof cfg;
    g.ugd_config_index = 0xff;
    if (::ioctl(d.fd, kGetFullDesc, &g) != 0 || g.ugd_actlen < 9)
        return false;
    int iface = -1;
    for (std::size_t off = 0; off + 2 <= g.ugd_actlen;)
    {
        const std::uint8_t blen = cfg[off], type = cfg[off + 1];
        if (blen < 2 || off + blen > g.ugd_actlen)
            break;
        if (type == 4 && blen >= 9)
            iface = cfg[off + 3] == 0 ? cfg[off + 2] : -1;
        else if (type == 5 && blen >= 7 && iface == 0 && (cfg[off + 3] & 3) == 3)
        {
            const std::uint8_t addr = cfg[off + 2];
            const std::uint16_t size = std::uint16_t(cfg[off + 4] | (cfg[off + 5] << 8)) & 0x7ff;
            if ((addr & 0x80) && !d.ep_in)
                d.ep_in = addr, d.in_size = size;
            else if (!(addr & 0x80) && !d.ep_out)
                d.ep_out = addr, d.out_size = size;
        }
        off += blen;
    }
    logf("gcadapter: %s: interrupt IN %#x (%u) OUT %#x (%u)", d.node.c_str(), d.ep_in, d.in_size, d.ep_out,
         d.out_size);
    return d.ep_in && d.ep_out;
}

bool open_slot(Device &d, int t, std::uint8_t ep, std::uint32_t size)
{
    FsOpen o{};
    o.max_bufsize = std::min<std::uint32_t>(std::max<std::uint32_t>(size, 37), kBuf);
    o.max_frames = 1;
    o.ep_index = std::uint8_t(t);
    o.ep_no = ep;
    if (::ioctl(d.fd, kFsOpen, &o) != 0)
        return false;
    d.opened[t] = true;
    return true;
}

void close_device(Device &d)
{
    if (d.fd < 0)
        return;
    if (!d.dead)
    {
        const std::uint8_t off[5] = {0x11, 0, 0, 0, 0};
        if (d.sent_rumble)
            send(d, off, 5);
        for (int t = 1; t < kTransfers; ++t)
            if (d.opened[t] && d.pending[t])
            {
                FsIndex s{std::uint8_t(t)};
                ::ioctl(d.fd, kFsStop, &s);
            }
        const std::uint64_t until = now_ms() + 300;
        auto running = [&] {
            for (int t = 1; t < kTransfers; ++t)
                if (d.pending[t])
                    return true;
            return false;
        };
        while (running() && !d.dead && now_ms() < until)
        {
            reap(d);
            if (running())
                ::usleep(1000);
        }
        FsIndex u{0};
        ::ioctl(d.fd, kFsUninit, &u);
    }
    ::close(d.fd);
    d.fd = -1;
    porpoise::usbhid::set_node_in_use(d.node, false);
}

Device *open_device(const std::string &node)
{
    auto fail = [&](Device *d, const char *step) -> Device * {
        logf("gcadapter: %s: %s failed (errno %d)", node.c_str(), step, errno);
        {
            std::lock_guard<std::mutex> g(g_lock);
            g_status.failed = step;
        }
        if (d)
        {
            close_device(*d);
            delete d;
        }
        return nullptr;
    };
    Device *d = new Device;
    d->node = node;
    d->fd = ::open(("/dev/" + node).c_str(), O_RDWR);
    if (d->fd < 0)
    {
        delete d;
        return fail(nullptr, "open");
    }
    porpoise::usbhid::set_node_in_use(node, true);
    std::memset(d->eps, 0, sizeof d->eps);
    for (int t = 0; t < kTransfers; ++t)
    {
        d->buf_ptr[t] = d->buf[t];
        d->buf_len[t] = kBuf;
        d->eps[t].ppBuffer = &d->buf_ptr[t];
        d->eps[t].pLength = &d->buf_len[t];
        d->eps[t].nFrames = 1;
        d->opened[t] = d->pending[t] = false;
    }
    if (!read_layout(*d))
        return fail(d, "reading its descriptors");
    FsInit init{};
    init.pEndpoints = d->eps;
    init.ep_index_max = kTransfers;
    if (::ioctl(d->fd, kFsInit, &init) != 0)
        return fail(d, "USB_FS_INIT");
    if (!open_slot(*d, kReadA, d->ep_in, d->in_size) || !open_slot(*d, kReadB, d->ep_in, d->in_size) ||
        !open_slot(*d, kOut, d->ep_out, d->out_size))
    {
        int iface = 0;
        if (::ioctl(d->fd, kIfaceDriverDetach, &iface) == 0)
            logf("gcadapter: %s: the console's driver detached", node.c_str());
        if ((!d->opened[kReadA] && !open_slot(*d, kReadA, d->ep_in, d->in_size)) ||
            (!d->opened[kReadB] && !open_slot(*d, kReadB, d->ep_in, d->in_size)) ||
            (!d->opened[kOut] && !open_slot(*d, kOut, d->ep_out, d->out_size)))
            return fail(d, "opening its endpoints");
    }
    const std::uint8_t begin = 0x13;
    if (!send(*d, &begin, 1))
        return fail(d, "starting its reports");
    arm_reads(*d);
    logf("gcadapter: %s: reporting", node.c_str());
    return d;
}

/* The adapter's node, or "". */
std::vector<std::string> g_checked; /* nodes known not to be one */
std::string find_adapter()
{
    std::vector<std::string> names;
    if (DIR *dir = ps5_opendir("/dev"))
    {
        while (const dirent *e = ps5_readdir(dir))
            if (std::strncmp(e->d_name, "ugen", 4) == 0)
                names.emplace_back(e->d_name);
        ps5_closedir(dir);
    }
    g_checked.erase(std::remove_if(g_checked.begin(), g_checked.end(),
                                   [&](const std::string &s) {
                                       return std::find(names.begin(), names.end(), s) == names.end();
                                   }),
                    g_checked.end());
    std::sort(names.begin(), names.end());
    for (const std::string &n : names)
    {
        const std::size_t dot = n.find('.');
        if (n == kConsoleBluetooth || dot == std::string::npos || n.compare(dot, std::string::npos, ".1") == 0)
            continue;
        if (std::find(g_checked.begin(), g_checked.end(), n) != g_checked.end())
            continue;
        const int fd = ::open(("/dev/" + n).c_str(), O_RDWR | O_NONBLOCK);
        if (fd < 0)
            continue; /* busy (another of Porpoise's drivers has it) or refused: next time */
        DeviceInfo info{};
        const bool ok = ::ioctl(fd, kDeviceInfoPs5, &info) == 0 || ::ioctl(fd, kDeviceInfo, &info) == 0;
        ::close(fd);
        if (ok && info.vendorNo == kVendor && info.productNo == kProduct)
        {
            logf("gcadapter: found on /dev/%s", n.c_str());
            return n;
        }
        if (ok)
            g_checked.push_back(n);
    }
    return {};
}

void *thread_main(void *)
{
    while (g_run)
    {
        const std::string node = find_adapter();
        Device *d = node.empty() ? nullptr : open_device(node);
        if (!d)
        {
            for (int i = 0; i < 20 && g_run; ++i)
                ::usleep(100000);
            continue;
        }
        {
            std::lock_guard<std::mutex> g(g_lock);
            g_status = Status{};
            g_status.plugged = true;
            g_status.node = node;
        }
        while (g_run && !d->dead)
        {
            reap(*d);
            arm_reads(*d);
            const unsigned want = g_rumble.load();
            const std::uint64_t t = now_ms();
            /* Rumble: sent when it changes, and again every half second while on. */
            if (want != d->sent_rumble || (want && t - d->rumble_at > 500))
            {
                const std::uint8_t cmd[5] = {0x11, std::uint8_t(want & 1), std::uint8_t((want >> 1) & 1),
                                             std::uint8_t((want >> 2) & 1), std::uint8_t((want >> 3) & 1)};
                send(*d, cmd, 5);
                d->sent_rumble = want;
                d->rumble_at = t;
            }
            ::usleep(2000);
        }
        close_device(*d);
        delete d;
        {
            std::lock_guard<std::mutex> g(g_lock);
            g_status.plugged = false;
            g_status.controllers = 0;
            for (Pad &p : g_pads)
                p = Pad{};
        }
    }
    g_finished = true;
    return nullptr;
}
} // namespace

void start()
{
    if (g_started.exchange(true))
        return;
    g_run = true;
    g_finished = false;
    pthread_t t{};
    if (create_title_thread(&t, &thread_main, nullptr) != 0)
    {
        g_finished = true;
        return;
    }
    pthread_detach(t);
}

bool close_for_exit(unsigned ms)
{
    if (!g_started)
        return true;
    g_run = false;
    const std::uint64_t until = now_ms() + ms;
    while (!g_finished && now_ms() < until)
        ::usleep(2000);
    return g_finished;
}

Status status()
{
    std::lock_guard<std::mutex> g(g_lock);
    return g_status;
}

Pad pad(int port)
{
    if (port < 0 || port >= kPorts)
        return {};
    std::lock_guard<std::mutex> g(g_lock);
    return g_status.plugged ? g_pads[port] : Pad{};
}

void set_rumble(int port, bool on)
{
    if (port < 0 || port >= kPorts)
        return;
    if (on)
        g_rumble.fetch_or(1u << port);
    else
        g_rumble.fetch_and(~(1u << port));
}
} // namespace porpoise::gcadapter
#endif
