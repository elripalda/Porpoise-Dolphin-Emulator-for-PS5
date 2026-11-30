/* Porpoise - on-screen controls for a touchscreen (porpoise_touchctl.hpp).
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
#include "porpoise_touchctl.hpp"

#include <algorithm>
#include <atomic>
#include <cmath>
#include <mutex>
#include <iterator>
#include <string>

#include "ui_gfx.hpp"

namespace porpoise::touchctl
{
namespace
{
/* The console's pad bits (as porpoise_pad.cpp reads them). */
constexpr std::uint32_t kL3 = 0x000002u, kR3 = 0x000004u, kOptions = 0x000008u, kUp = 0x000010u,
                        kRight = 0x000020u, kDown = 0x000040u, kLeft = 0x000080u, kL2 = 0x000100u,
                        kR2 = 0x000200u, kL1 = 0x000400u, kR1 = 0x000800u, kTriangle = 0x001000u,
                        kCircle = 0x002000u, kCross = 0x004000u, kSquare = 0x008000u, kTouchPad = 0x100000u;

enum class Kind
{
    Button,
    Trigger, /* also the analog value, all the way */
};

struct Button
{
    float x, y, r; /* centre and radius, design space */
    std::uint32_t bits;
    const char *label; /* Title Case */
    std::uint32_t colour;
    Kind kind;
    bool pill; /* a wide button (Start, Menu, Home, Shake) */
};

/* Bright enough to find, quiet enough not to cover the game. */
const Button kGameCube[] = {
    {1700, 760, 78, kCross, "A", 0x45D5FF, Kind::Button, false},
    {1565, 870, 56, kSquare, "B", 0xFF6B7A, Kind::Button, false},
    {1830, 640, 50, kCircle, "X", 0xE8EEF8, Kind::Button, false},
    {1600, 625, 50, kTriangle, "Y", 0xE8EEF8, Kind::Button, false},
    {1800, 300, 52, kR1, "Z", 0xB48CFF, Kind::Button, false},
    {150, 170, 66, kL2, "L", 0xE8EEF8, Kind::Trigger, false},
    {1770, 170, 66, kR2, "R", 0xE8EEF8, Kind::Trigger, false},
    {1040, 76, 40, kOptions, "Start", 0xE8EEF8, Kind::Button, true},
    {880, 76, 40, kOptions | kTouchPad, "Menu", 0x45D5FF, Kind::Button, true},
};
/* A Wii Remote and Nunchuk, as Porpoise lays them on a pad (porpoise_pad.cpp's
 * kLayNunchuk): A on Cross, B on R2, 1 and 2, C and Z on L1 and L2. */
const Button kWii[] = {
    {1700, 760, 78, kCross, "A", 0x45D5FF, Kind::Button, false},
    {1770, 170, 66, kR2, "B", 0xFF6B7A, Kind::Trigger, false},
    {1565, 880, 50, kSquare, "1", 0xE8EEF8, Kind::Button, false},
    {1830, 640, 50, kTriangle, "2", 0xE8EEF8, Kind::Button, false},
    {150, 300, 52, kL1, "C", 0xE8EEF8, Kind::Button, false},
    {150, 170, 66, kL2, "Z", 0xB48CFF, Kind::Trigger, false},
    {1610, 600, 42, kCircle, "Shake", 0xE8EEF8, Kind::Button, true},
    {1080, 76, 36, kOptions, "+", 0xE8EEF8, Kind::Button, false},
    {960, 76, 36, kTouchPad, "-", 0xE8EEF8, Kind::Button, false},
    {1200, 76, 40, kR3, "Home", 0xE8EEF8, Kind::Button, true},
    {780, 76, 40, kOptions | kTouchPad, "Menu", 0x45D5FF, Kind::Button, true},
};
/* The D-pad: a cross of four. */
constexpr float kDpadX = 175, kDpadY = 470, kDpadStep = 62, kDpadR = 40;
/* The sticks: where a thumb starts one, and how far it goes. */
constexpr float kStickRadius = 120;
struct Stick
{
    bool active = false;
    int finger = -1;
    float cx = 0, cy = 0, x = 0, y = 0;
};
Stick g_left, g_right;
const float kLeftHomeX = 340, kLeftHomeY = 800, kRightHomeX = 1340, kRightHomeY = 900;

std::mutex g_mutex;
std::atomic<bool> g_enabled{true}, g_hidden{false}, g_wii{false};
Output g_last;
std::vector<std::pair<float, float>> g_fingers;

bool in_left_zone(float x, float y)
{
    return x < 760 && y > 330 && !(std::hypot(x - kDpadX, y - kDpadY) < kDpadStep + kDpadR + 10);
}
bool in_right_zone(float x, float y)
{
    return x > 1100 && x < 1480 && y > 720;
}

struct Buttons
{
    const Button *first, *last;
    const Button *begin() const { return first; }
    const Button *end() const { return last; }
};
Buttons buttons()
{
    if (g_wii)
        return {std::begin(kWii), std::end(kWii)};
    return {std::begin(kGameCube), std::end(kGameCube)};
}

int to_byte(float v) /* -1..1 */
{
    return std::clamp(int(std::lround(128.0f + v * 127.0f)), 0, 255);
}
} // namespace

Output read(const std::vector<std::pair<float, float>> &fingers)
{
    std::lock_guard<std::mutex> lock(g_mutex);
    Output out;
    g_fingers = fingers;
    if (!fingers.empty())
        g_hidden = false;
    if (!g_enabled || g_hidden)
    {
        g_left = g_right = Stick{};
        g_last = out;
        return out;
    }
    /* The sticks keep their finger (matched by nearness: SDL's finger order
     * holds while they're down). */
    auto follow = [&](Stick &s) {
        if (!s.active)
            return;
        int best = -1;
        float best_d = 1e9f;
        for (int i = 0; i < int(fingers.size()); ++i)
        {
            const float d = std::hypot(fingers[std::size_t(i)].first - s.x, fingers[std::size_t(i)].second - s.y);
            if (d < best_d)
                best_d = d, best = i;
        }
        if (best < 0 || best_d > 260)
        {
            s = Stick{};
            return;
        }
        s.finger = best;
        s.x = fingers[std::size_t(best)].first;
        s.y = fingers[std::size_t(best)].second;
    };
    follow(g_left);
    follow(g_right);
    for (int i = 0; i < int(fingers.size()); ++i)
    {
        const float x = fingers[std::size_t(i)].first, y = fingers[std::size_t(i)].second;
        if (i == g_left.finger && g_left.active)
            continue;
        if (i == g_right.finger && g_right.active)
            continue;
        bool used = false;
        for (const Button &b : buttons())
            if (std::hypot(x - b.x, y - b.y) < b.r * (b.pill ? 1.5f : 1.25f))
            {
                out.buttons |= b.bits;
                if (b.bits & kL2)
                    out.left_trigger = 255;
                if (b.bits & kR2)
                    out.right_trigger = 255;
                used = true;
            }
        /* The D-pad: the side of the cross the finger is on (diagonals too). */
        const float dx = x - kDpadX, dy = y - kDpadY;
        if (!used && std::hypot(dx, dy) < kDpadStep + kDpadR + 6)
        {
            if (dx < -kDpadR * 0.6f)
                out.buttons |= kLeft;
            if (dx > kDpadR * 0.6f)
                out.buttons |= kRight;
            if (dy < -kDpadR * 0.6f)
                out.buttons |= kUp;
            if (dy > kDpadR * 0.6f)
                out.buttons |= kDown;
            used = true;
        }
        if (!used && !g_left.active && in_left_zone(x, y))
        {
            g_left = {true, i, x, y, x, y};
            used = true;
        }
        if (!used && !g_right.active && in_right_zone(x, y))
        {
            g_right = {true, i, x, y, x, y};
            used = true;
        }
        if (!used && !out.touch)
        {
            out.touch = true;
            out.touch_x = x;
            out.touch_y = y;
        }
        out.any |= used;
    }
    auto value = [](const Stick &s, int &vx, int &vy) {
        if (!s.active)
            return;
        float dx = (s.x - s.cx) / kStickRadius, dy = (s.y - s.cy) / kStickRadius;
        const float len = std::hypot(dx, dy);
        if (len > 1.0f)
            dx /= len, dy /= len;
        vx = to_byte(dx);
        vy = to_byte(dy);
    };
    value(g_left, out.left_x, out.left_y);
    value(g_right, out.right_x, out.right_y);
    out.any |= g_left.active || g_right.active;
    g_last = out;
    return out;
}

void controller_used()
{
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_fingers.empty())
        g_hidden = true;
}

bool shown()
{
    return g_enabled && !g_hidden;
}

void set_enabled(bool on)
{
    g_enabled = on;
}

bool enabled()
{
    return g_enabled;
}

void set_wii(bool wii)
{
    g_wii = wii;
}

void draw(porpoise::ui::Gfx &g)
{
    using namespace porpoise::ui;
    Output last;
    Stick left, right;
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        if (!g_enabled || g_hidden)
            return;
        last = g_last;
        left = g_left;
        right = g_right;
    }
    const bool wii = g_wii;
    auto disc = [&](float x, float y, float r, std::uint32_t colour, bool down) {
        g.blob(x, y + 6, r * 2.5f, r * 2.5f, rgba(0x000000, 0.18f));
        g.panel(x - r, y - r, r * 2, r * 2, rgba(down ? colour : 0x0A1020, down ? 0.55f : 0.34f), 1, r,
                rgba(colour, down ? 0.95f : 0.55f), 2.4f, down ? 14.0f : 0.0f);
    };
    for (const Button &b : buttons())
    {
        const bool down = (last.buttons & b.bits) == b.bits;
        const char *label = b.label;
        if (b.pill)
        {
            /* Start and Menu: pills. */
            const float w = std::max(b.r * 2.6f, g.measure(Font::Bold, 26, label) + 44), h = b.r * 1.4f;
            g.panel(b.x - w * 0.5f, b.y - h * 0.5f, w, h, rgba(down ? b.colour : 0x0A1020, down ? 0.5f : 0.34f), 1,
                    h * 0.5f, rgba(b.colour, down ? 0.95f : 0.55f), 2.0f);
            g.text_mid(Font::Bold, 26, b.x, b.y, rgba(0xF4F7FF, 0.92f), Align::Center, label);
            continue;
        }
        disc(b.x, b.y, b.r, b.colour, down);
        g.text_mid(Font::ExtraBold, b.r * 0.78f, b.x, b.y, rgba(0xF4F7FF, down ? 1.0f : 0.85f), Align::Center, label);
    }
    /* The D-pad. */
    const struct
    {
        float dx, dy, rot;
        std::uint32_t bit;
    } arms[] = {{0, -1, 0.0f, kUp}, {1, 0, 1.5707963f, kRight}, {0, 1, 3.1415926f, kDown}, {-1, 0, -1.5707963f, kLeft}};
    for (const auto &a : arms)
    {
        const float x = kDpadX + a.dx * kDpadStep, y = kDpadY + a.dy * kDpadStep;
        const bool down = (last.buttons & a.bit) != 0;
        g.panel(x - kDpadR, y - kDpadR, kDpadR * 2, kDpadR * 2, rgba(down ? 0x45D5FF : 0x0A1020, down ? 0.5f : 0.34f), 1,
                14, rgba(0xE8EEF8, down ? 0.95f : 0.5f), 2.0f);
        g.glyph(Glyph::Arrow, x, y, 24, rgba(0xF4F7FF, 0.85f), a.rot);
    }
    /* The sticks: a ring where they rest (or where the thumb started) and the knob. */
    auto stick = [&](const Stick &s, float hx, float hy, float scale, const char *label) {
        const float cx = s.active ? s.cx : hx, cy = s.active ? s.cy : hy;
        const float ring = kStickRadius * scale;
        g.panel(cx - ring, cy - ring, ring * 2, ring * 2, rgba(0x0A1020, 0.22f), 1, ring, rgba(0xE8EEF8, 0.35f), 2.0f);
        float kx = cx, ky = cy;
        if (s.active)
        {
            float dx = s.x - s.cx, dy = s.y - s.cy;
            const float len = std::hypot(dx, dy);
            if (len > kStickRadius)
                dx *= kStickRadius / len, dy *= kStickRadius / len;
            kx += dx * scale;
            ky += dy * scale;
        }
        const float knob = 54 * scale;
        g.panel(kx - knob, ky - knob, knob * 2, knob * 2, rgba(0x45D5FF, s.active ? 0.5f : 0.28f), 1, knob,
                rgba(0x45D5FF, 0.85f), 2.4f, s.active ? 12.0f : 0.0f);
        if (label)
            g.text_mid(Font::Bold, 26 * scale, kx, ky, rgba(0xF4F7FF, 0.9f), Align::Center, label);
    };
    stick(left, kLeftHomeX, kLeftHomeY, 1.0f, nullptr);
    stick(right, kRightHomeX, kRightHomeY, 0.62f, wii ? nullptr : "C");
}
} // namespace porpoise::touchctl
