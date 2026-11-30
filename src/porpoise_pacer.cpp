/* Porpoise - frame pacing: one frame per vblank when the display allows it.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
#include "porpoise_pacer.hpp"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <time.h>

#include "porpoise_vk.hpp"
#include "trace.hpp"

namespace porpoise::pacer
{
namespace
{
constexpr int kProbeSkip = 20;     /* the first presents find free images anyway */
constexpr int kProbeFrames = 120;  /* about two seconds */
constexpr double kHeldMs = 0.25;   /* a present that waited at least this was held */
constexpr long long kReprobeNs = 20000000000LL; /* on its own clock, try the vblank again this often */
bool g_vsync = true;
/* The display's real vblank interval, timed once (enter_vblank): the mode
 * says 60 Hz on a console set to 120 Hz output. 0 until timed. */
long long g_vblank_interval_ns = 0;
/* The TV refreshes when a frame comes (VRR, the PS5's "Apply to Unsupported
 * Games"): a bare refresh then takes the TV's slowest, ~20.8 ms (48 Hz),
 * where a fixed output's is 16.7 ms (59.94 Hz) or 8.3 ms (119.88 Hz). */
bool g_vrr = false;

long long time_vblanks(bool *even = nullptr)
{
    if (!porpoise::vk::wait_vblank()) /* to the start of one */
        return 0;
    long long gaps[4];
    long long last = 0;
    {
        timespec ts;
        clock_gettime(CLOCK_MONOTONIC, &ts);
        last = static_cast<long long>(ts.tv_sec) * 1000000000LL + ts.tv_nsec;
    }
    for (long long &gap : gaps)
    {
        if (!porpoise::vk::wait_vblank())
            return 0;
        timespec ts;
        clock_gettime(CLOCK_MONOTONIC, &ts);
        const long long now = static_cast<long long>(ts.tv_sec) * 1000000000LL + ts.tv_nsec;
        gap = now - last;
        last = now;
    }
    /* The middle two of four: a late wake-up doesn't skew it. even: all four
     * within 10% of each other (no wake-up was late). */
    std::sort(gaps, gaps + 4);
    const long long middle = (gaps[1] + gaps[2]) / 2;
    if (even)
        *even = gaps[3] - gaps[0] <= middle / 10;
    return middle;
}
} // namespace

/* The TV's vblanks, timed once (the mode says 60 Hz on a console set to 120 Hz
 * output, and nothing of VRR). */
static void measure_once(double mode_hz)
{
    if (g_vblank_interval_ns == 0)
    {
        bool even = false;
        long long interval = time_vblanks(&even);
        /* VRR's long refreshes look like late wake-ups at a busy moment (the
         * start): only an even measure counts as VRR; one that isn't is taken
         * again. */
        /* 5.0: up to three tries (it took two before), so one busy start
         * doesn't leave a VRR TV paced as a fixed one for the whole session. */
        for (int tries = 0; tries < 2 && interval >= 17500000 && interval <= 26000000 && !even; ++tries)
            interval = time_vblanks(&even);
        char line[128];
        std::snprintf(line, sizeof line, "pacer: the display's vblanks come every %.3f ms (%.2f Hz; the mode says %.2f)",
                      interval / 1e6, interval > 0 ? 1e9 / double(interval) : 0.0, mode_hz);
        ps5::debug::mark(line);
        /* Something between 25 and 250 Hz, or it isn't a vblank wait. */
        g_vblank_interval_ns = interval >= 4000000 && interval <= 40000000 ? interval : -1;
        /* The PS5 outputs 59.94 or 119.88 Hz: a bare refresh of 17.5 to 26 ms
         * (38-57 Hz) is a TV waiting for frames, VRR's floor. */
        g_vrr = even && interval >= 17500000 && interval <= 26000000;
        /* 5.0: an uneven measure in VRR's range, when 119.88 Hz was taken with
         * VRR's slowest refresh at the start, is VRR all the same. */
        const long long opened = porpoise::vk::own_high_rate_period_ns();
        if (!g_vrr && interval >= 17500000 && interval <= 26000000 && opened >= 17500000 && opened <= 26000000)
        {
            g_vrr = true;
            ps5::debug::mark("pacer: VRR from the refresh timed at the start (this measure was uneven)");
        }
        if (g_vrr)
            ps5::debug::mark("pacer: VRR: the TV refreshes as each frame comes");
    }
}

void set_vsync(bool on)
{
    g_vsync = on;
}

double measure_display()
{
    if (g_vsync && porpoise::vk::vblank_ready())
        measure_once(porpoise::vk::display_hz());
    return display_rate_hz();
}

double display_rate_hz()
{
    return g_vblank_interval_ns > 0 && !g_vrr ? 1e9 / double(g_vblank_interval_ns) : 0.0;
}

bool display_vrr()
{
    return g_vrr;
}

long long now_ns()
{
    timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<long long>(ts.tv_sec) * 1000000000LL + ts.tv_nsec;
}

void sleep_until_ns(long long deadline)
{
    for (;;)
    {
        const long long left = deadline - now_ns();
        if (left <= 0)
            return;
        if (left > 1500000)
        {
            const long long nap = left - 1000000;
            timespec ts{static_cast<time_t>(nap / 1000000000LL), static_cast<long>(nap % 1000000000LL)};
            nanosleep(&ts, nullptr);
        }
    }
}

void Pacer::start(double content_hz, const char *who)
{
    who_ = who;
    const double content = content_hz > 10.0 && content_hz < 240.0 ? content_hz : 60.0;
    const double display = porpoise::vk::display_hz();
    period_ns_ = static_cast<long long>(1e9 / content);
    vblank_ns_ = static_cast<long long>(1e9 / (display > 10.0 ? display : 60.0));
    frame_floor_ns_ = period_ns_ * 24 / 25;
    vblanks_per_frame_ = 1;
    /* The display can be the clock when it runs at the content's own rate
     * (59.94 against 60 is close enough; 50 against 60 or 120 is not). Once
     * its vblanks were timed, by them: a whole number of them a frame (the
     * menus at 119.88 on a 120 Hz output, two a frame for a 60 Hz game). */
    const double ratio = display / content;
    compatible_ = ratio > 0.995 && ratio < 1.012;
    /* Frame generation under VRR: its own clock's ticks are the vblanks. */
    const double virt_hz = porpoise::vk::virtual_vblank_hz();
    const long long known = virt_hz > 0 ? static_cast<long long>(1e9 / virt_hz) : g_vrr ? 0 : g_vblank_interval_ns;
    if (known > 0)
    {
        const int n = int(std::lround(double(period_ns_) / double(known)));
        compatible_ = n >= 1 && n <= 4 && std::fabs(double(n * known - period_ns_)) <= 0.012 * double(period_ns_);
    }
    mode_ = compatible_ ? Mode::Probing : Mode::Clock;
    probe_frames_ = probe_held_ = 0;
    misses_ = 0;
    vblank_retry_ = 0;
    vblank_failures_ = 0;
    char line[160];
    std::snprintf(line, sizeof line, "pacer: %s at %.3f Hz on a %.3f Hz display: %s", who_, content, display,
                  !g_vsync          ? "own clock (V-Sync off)"
                  : mode_ == Mode::Probing ? "V-Sync" : "own clock (rates differ)");
    ps5::debug::mark(line);
    if (!g_vsync)
        mode_ = Mode::Clock;
    resync();
    if (g_vsync && compatible_ && porpoise::vk::vblank_ready())
        enter_vblank();
}

void Pacer::enter_vblank()
{
    measure_once(1e9 / double(vblank_ns_));
    const double virt_hz = porpoise::vk::virtual_vblank_hz();
    if (g_vrr && virt_hz <= 0)
    {
        /* VRR: each frame is presented on Porpoise's own clock at the game's
         * rate and the TV shows it then, so a 50 Hz game is shown at 50 and a
         * frame that runs late is shown when it's ready, without a judder.
         * Waiting on the vblank would hold frames to the TV's slowest rate. */
        const bool was_clock = mode_ == Mode::Clock;
        mode_ = Mode::Clock;
        vblank_failures_ = 1000;
        clock_since_ns_ = now_ns();
        if (!was_clock)
            deadline_ns_ = last_ns_ = clock_since_ns_;
        char line[128];
        std::snprintf(line, sizeof line, "pacer: %s: VRR, own clock at %.3f ms a frame", who_, period_ns_ / 1e6);
        ps5::debug::mark(line);
        return;
    }
    /* How many vblanks make one of the content's frames: one at 60 Hz, two at
     * 120. One that doesn't divide it within 1.2% (144 Hz) gets the own clock. */
    const long long interval = virt_hz > 0 ? static_cast<long long>(1e9 / virt_hz) : g_vblank_interval_ns;
    const int n = interval > 0 ? int(std::lround(double(period_ns_) / double(interval))) : 0;
    if (n < 1 || n > 4 || std::fabs(double(n * interval - period_ns_)) > 0.012 * double(period_ns_))
    {
        /* Not going to change while this game runs: no more tries. */
        const bool was_clock = mode_ == Mode::Clock;
        mode_ = Mode::Clock;
        vblank_failures_ = 1000;
        clock_since_ns_ = now_ns();
        if (!was_clock)
            deadline_ns_ = last_ns_ = clock_since_ns_;
        char line[128];
        std::snprintf(line, sizeof line, "pacer: %s: the vblanks don't divide %.3f ms: own clock", who_,
                      period_ns_ / 1e6);
        ps5::debug::mark(line);
        return;
    }
    vblank_ns_ = interval;
    vblanks_per_frame_ = n;
    mode_ = Mode::Vblank;
    quick_vblanks_ = 0;
    if (porpoise::vk::wait_vblank())
        last_vblank_ns_ = now_ns();
    else
        last_vblank_ns_ = now_ns() - vblank_ns_ / 2;
    last_ns_ = last_vblank_ns_;
    char line[128];
    std::snprintf(line, sizeof line, "pacer: %s: V-Sync on the display's vblank, %d per frame", who_, n);
    ps5::debug::mark(line);
}

void Pacer::vblank_failed(long long now, const char *why)
{
    mode_ = Mode::Clock;
    clock_since_ns_ = now;
    deadline_ns_ = now;
    last_ns_ = now;
    ++vblank_failures_;
    char line[160];
    std::snprintf(line, sizeof line, "pacer: %s: own clock (V-Sync given up %d time%s)", why, vblank_failures_,
                  vblank_failures_ == 1 ? "" : "s");
    ps5::debug::mark(line);
}

void Pacer::hold_to_game()
{
    const long long cap_period = period_ns_ * 1000 / 1002;
    const long long now = now_ns();
    cap_ns_ += cap_period;
    if (cap_ns_ == cap_period || now > cap_ns_ + 4 * period_ns_)
    {
        cap_ns_ = now; /* the start, or behind (a slow stretch): from here */
        return;
    }
    if (now >= cap_ns_ - period_ns_ / 2)
        return;
    /* Ahead: the next vblank (on the display's beat), else the game's time.
     * A wait that came back at once didn't hold anything: the clock then. */
    if (mode_ == Mode::Vblank && porpoise::vk::wait_vblank())
    {
        const long long woke = now_ns();
        if (woke - now >= vblank_ns_ / 4)
        {
            last_vblank_ns_ = last_ns_ = woke;
            return;
        }
        /* Waits that stopped waiting partway through a game: counted here
         * too, as every frame then looks late and never reaches the count
         * in vblank_frame. */
        if (++quick_vblanks_ > 20)
        {
            vblank_failed(woke, "the vblank wait doesn't wait");
            return;
        }
    }
    sleep_until_ns(cap_ns_ - period_ns_ / 2);
    last_ns_ = now_ns();
}

/* V-Sync: a frame done before the vblank it is meant for waits for it, so
 * the next one starts just after it and every frame is on screen for one
 * vblank. A frame done after it doesn't wait (waiting would cost a whole
 * vblank more and halve the speed of a game that is just short of 60): the
 * vblank it missed is counted and the next one becomes the aim. */
void Pacer::vblank_frame()
{
    const long long now = now_ns();
    const long long due = last_vblank_ns_ + vblank_ns_ * vblanks_per_frame_;
    if (now < due)
    {
        /* The vblank this frame is due on: at 120 Hz the next one may be a
         * frame early, so wait again until within half a vblank of it. */
        long long woke = now;
        for (int waits = 0; waits <= vblanks_per_frame_; ++waits)
        {
            if (!porpoise::vk::wait_vblank())
            {
                vblank_failed(now, "the vblank wait failed");
                return;
            }
            woke = now_ns();
            if (woke >= due - vblank_ns_ / 2)
                break;
        }
        /* A wait that ends at once when the vblank was still well away is not
         * a vblank wait: after a few, back to the own clock (a loop that
         * isn't held mustn't run fast). Judged on the wait itself, before
         * the floor below: after it, every frame looked held, and a display
         * whose waits didn't wait ran the game 4% fast (62 frames a second,
         * the sound jumping every few seconds). */
        if (woke - now < 300000 && due - now > 3000000)
        {
            if (++quick_vblanks_ > 20)
            {
                vblank_failed(woke, "the vblank wait doesn't wait");
                return;
            }
        }
        else
            quick_vblanks_ = 0;
        /* Never shorter than 96% of the game's own frame, whatever the
         * vblanks said: a game is never run faster than itself. */
        long long after = woke;
        if (after - last_ns_ < frame_floor_ns_)
        {
            sleep_until_ns(last_ns_ + frame_floor_ns_);
            after = now_ns();
        }
        last_vblank_ns_ = woke; /* the display's beat, not the floor's */
        last_ns_ = after;
        return;
    }
    /* Late: the vblank it missed is the beat now. The next frame is measured
     * from that vblank, not from this late moment, or the floor above pushed
     * it past its own vblank too and one miss became a run of them. */
    ++misses_;
    ++misses_total_;
    last_vblank_ns_ += ((now - last_vblank_ns_) / vblank_ns_) * vblank_ns_;
    last_ns_ = last_vblank_ns_;
}

void Pacer::resync()
{
    cap_ns_ = 0;
    clock_since_ns_ = now_ns();
    last_ns_ = deadline_ns_ = window_start_ns_ = now_ns();
    last_vblank_ns_ = now_ns() - vblank_ns_ / 2;
    window_frames_ = 0;
    if (mode_ == Mode::Probing)
        probe_frames_ = probe_held_ = 0;
}

void Pacer::frame_done()
{
    if (mode_ == Mode::Vblank)
    {
        vblank_frame();
        if (mode_ == Mode::Vblank)
            hold_to_game();
        return;
    }
    /* V-Sync wanted but the display's output wasn't found yet (it opens with
     * the first swapchain): look again now and then. */
    if (g_vsync && compatible_ && vblank_failures_ < 3 && ++vblank_retry_ % 60 == 0 &&
        porpoise::vk::vblank_ready())
    {
        enter_vblank();
        if (mode_ == Mode::Vblank)
            return;
        /* Still the own clock: this frame is paced by it below. */
    }
    if (g_vsync && mode_ == Mode::Clock && compatible_ && !g_vrr && now_ns() - clock_since_ns_ > kReprobeNs)
    {
        /* A slow stretch (loading, a heavy scene) can make the probe miss a
         * display that does hold the loop: try again now and then. */
        mode_ = Mode::Probing;
        probe_frames_ = probe_held_ = 0;
        last_ns_ = now_ns();
    }
    if (mode_ == Mode::Clock)
    {
        deadline_ns_ += period_ns_;
        const long long now = now_ns();
        if (now > deadline_ns_ + 4 * period_ns_)
            deadline_ns_ = now; /* fell behind: start again from here */
        else
            sleep_until_ns(deadline_ns_);
        last_ns_ = now_ns();
        return;
    }

    if (mode_ == Mode::Probing)
    {
        ++probe_frames_;
        if (probe_frames_ > kProbeSkip && porpoise::vk::last_present_wait_ms() >= kHeldMs)
            ++probe_held_;
        if (probe_frames_ >= kProbeSkip + kProbeFrames)
        {
#ifdef __ANDROID__
            /* A phone's swapchain queues a few frames and only then holds the
             * loop, in the present as often as in the acquire: the probe saw
             * none held and put the menus on a clock that beat against the
             * screen (one frame in six shown twice on an S24+). The queue does
             * hold it, so the screen is the clock. */
            const bool held = true;
#else
            const bool held = probe_held_ * 2 >= kProbeFrames;
#endif
            mode_ = held ? Mode::Locked : Mode::Clock;
            clock_since_ns_ = now_ns();
            char line[160];
            std::snprintf(line, sizeof line, "pacer: %s: the display held %d of %d presents: %s", who_, probe_held_,
                          kProbeFrames, held ? "locked to the vblank" : "own clock");
            ps5::debug::mark(line);
            deadline_ns_ = now_ns();
            window_start_ns_ = deadline_ns_;
            window_frames_ = 0;
        }
    }
    else if (mode_ == Mode::Locked)
    {
        /* Held to the vblank, the loop runs at the display's rate. If it runs
         * clearly faster over a few seconds, the display isn't holding it
         * after all: back to a clock of our own. */
        ++window_frames_;
        const long long now = now_ns();
        const long long span = now - window_start_ns_;
        if (span >= 3000000000LL)
        {
            const double rate = window_frames_ * 1e9 / double(span);
#ifdef __ANDROID__
            if (false)
#else
            if (rate > 1.012e9 / double(vblank_ns_))
#endif
            {
                mode_ = Mode::Clock;
                clock_since_ns_ = now;
                char line[128];
                std::snprintf(line, sizeof line, "pacer: %s ran at %.1f frames/s, faster than the display: own clock",
                              who_, rate);
                ps5::debug::mark(line);
                deadline_ns_ = now;
                last_ns_ = now;
                return;
            }
            window_start_ns_ = now;
            window_frames_ = 0;
        }
    }
    /* The floor: a frame never takes less than 96% of a vblank. A loop the
     * display holds waits in the acquire anyway; one it doesn't can run at
     * most 4% fast until the checks above catch it. */
    sleep_until_ns(last_ns_ + vblank_ns_ * 24 / 25);
    last_ns_ = now_ns();
    hold_to_game();
}
} // namespace porpoise::pacer
