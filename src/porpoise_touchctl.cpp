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

#include "porpoise_platform.hpp"
#include "ui_gfx.hpp"

namespace porpoise::touchctl
{
namespace
{
std::atomic<int> g_size{100}, g_opacity{80}; /* Settings > Controls: the touch controls' size and see-through */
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

/* Where a control sits: from an edge of the controls' frame (porpoise::
 * platform::controls_area), in layout units (a 1080-tall frame's pixels), so
 * on a 20:9 phone they reach the real edges, and on a foldable's or an
 * upright tablet's lower half they fill it. */
enum Anchor : std::uint8_t
{
    TopLeft,
    TopRight,
    TopMiddle,
    BottomLeft,
    BottomRight,
};

struct Button
{
    Anchor at;
    float dx, dy, r; /* from the anchor's edges (in), and the radius */
    std::uint32_t bits;
    const char *label; /* Title Case */
    std::uint32_t colour;
    Kind kind;
    bool pill; /* a wide button (Start, Menu, Home, Shake) */
};

/* Bright enough to find, quiet enough not to cover the game. */
const Button kGameCube[] = {
    {BottomRight, 220, 320, 78, kCross, "A", 0x45D5FF, Kind::Button, false},
    {BottomRight, 355, 200, 56, kSquare, "B", 0xFF6B7A, Kind::Button, false},
    {BottomRight, 90, 440, 50, kCircle, "X", 0xE8EEF8, Kind::Button, false},
    {BottomRight, 330, 470, 50, kTriangle, "Y", 0xE8EEF8, Kind::Button, false},
    {TopRight, 120, 290, 52, kR1, "Z", 0xB48CFF, Kind::Button, false},
    {TopLeft, 150, 150, 66, kL2, "L", 0xE8EEF8, Kind::Trigger, false},
    {TopRight, 150, 150, 66, kR2, "R", 0xE8EEF8, Kind::Trigger, false},
    {TopMiddle, 90, 70, 40, kOptions, "Start", 0xE8EEF8, Kind::Button, true},
    {TopMiddle, -90, 70, 40, kOptions | kTouchPad, "Menu", 0x45D5FF, Kind::Button, true},
};
/* A Wii Remote and Nunchuk, as Porpoise lays them on a pad (porpoise_pad.cpp's
 * kLayNunchuk): A on Cross, B on R2, 1 and 2, C and Z on L1 and L2. */
const Button kWii[] = {
    {BottomRight, 220, 320, 78, kCross, "A", 0x45D5FF, Kind::Button, false},
    {TopRight, 150, 150, 66, kR2, "B", 0xFF6B7A, Kind::Trigger, false},
    {BottomRight, 355, 200, 50, kSquare, "1", 0xE8EEF8, Kind::Button, false},
    {BottomRight, 90, 440, 50, kTriangle, "2", 0xE8EEF8, Kind::Button, false},
    {TopLeft, 150, 290, 52, kL1, "C", 0xE8EEF8, Kind::Button, false},
    {TopLeft, 150, 150, 66, kL2, "Z", 0xB48CFF, Kind::Trigger, false},
    {BottomRight, 330, 480, 42, kCircle, "Shake", 0xE8EEF8, Kind::Button, true},
    {TopMiddle, 120, 70, 36, kOptions, "+", 0xE8EEF8, Kind::Button, false},
    {TopMiddle, 0, 70, 36, kTouchPad, "-", 0xE8EEF8, Kind::Button, false},
    {TopMiddle, 250, 70, 40, kR3, "Home", 0xE8EEF8, Kind::Button, true},
    {TopMiddle, -180, 70, 40, kOptions | kTouchPad, "Menu", 0x45D5FF, Kind::Button, true},
    {TopRight, 140, 300, 40, kR1, "Center", 0x45D5FF, Kind::Button, true}, /* the pointer back to the middle */
};
/* The D-pad: a cross of four, from the bottom left. */
constexpr float kDpadDX = 175, kDpadDY = 560, kDpadStep = 62, kDpadR = 40;
/* The sticks: where a thumb starts one, and how far it goes. */
constexpr float kStickRadius = 120;
struct Stick
{
    bool active = false;
    int finger = -1;
    float cx = 0, cy = 0, x = 0, y = 0; /* layout units */
};
Stick g_left, g_right;

/* The frame this frame: its corner and size in window pixels, k pixels a
 * layout unit, and its size in units. */
struct Frame
{
    float x = 0, y = 0, k = 1, w = 1920, h = 1080;
    bool split = false;
};
Frame frame()
{
    const porpoise::platform::Area a = porpoise::platform::controls_area();
    const porpoise::platform::Area game = porpoise::platform::game_area();
    Frame f;
    f.x = a.x;
    f.y = a.y;
    f.split = a.y > 0.5f || game.h < a.h - 0.5f;
    /* Over the game: 1080 units tall (but never under 1500 across). Below it:
     * at least 1180 across and 900 down, so both hands' controls fit. */
    f.k = f.split ? std::min(a.w / 1180.0f, a.h / 900.0f) : std::min(a.h / 1080.0f, a.w / 1500.0f);
    f.k *= std::clamp(g_size.load(), 60, 160) / 100.0f; /* Settings > Controls > Size */
    f.k = std::max(f.k, 0.05f);
    f.w = a.w / f.k;
    f.h = a.h / f.k;
    return f;
}
void place(const Frame &f, Anchor at, float dx, float dy, float &x, float &y)
{
    switch (at)
    {
    case TopLeft: x = dx, y = dy; break;
    case TopRight: x = f.w - dx, y = dy; break;
    case TopMiddle: x = f.w * 0.5f + dx, y = dy; break;
    case BottomLeft: x = dx, y = f.h - dy; break;
    case BottomRight: x = f.w - dx, y = f.h - dy; break;
    }
}
void dpad_at(const Frame &f, float &x, float &y)
{
    place(f, BottomLeft, kDpadDX, kDpadDY, x, y);
}

std::mutex g_mutex;
std::atomic<bool> g_enabled{true}, g_hidden{false}, g_wii{false};
Output g_last;
std::vector<std::pair<float, float>> g_fingers;

bool in_left_zone(const Frame &f, float x, float y)
{
    float px, py;
    dpad_at(f, px, py);
    return x < f.w * 0.42f && y > 250 && !(std::hypot(x - px, y - py) < kDpadStep + kDpadR + 10);
}
bool in_right_zone(const Frame &f, float x, float y)
{
    return x > f.w - 820 && x < f.w - 440 && y > f.h - 380;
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

Output read(const std::vector<std::pair<float, float>> &fingers_px)
{
    std::lock_guard<std::mutex> lock(g_mutex);
    Output out;
    const Frame f = frame();
    const porpoise::platform::Area game = porpoise::platform::game_area();
    std::vector<std::pair<float, float>> fingers;
    for (const auto &p : fingers_px)
        fingers.emplace_back((p.first - f.x) / f.k, (p.second - f.y) / f.k);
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
        const float wx = fingers_px[std::size_t(i)].first, wy = fingers_px[std::size_t(i)].second;
        const bool on_game = f.split && wy < game.y + game.h;
        for (const Button &b : buttons())
        {
            float bx, by;
            place(f, b.at, b.dx, b.dy, bx, by);
            if (!on_game && std::hypot(x - bx, y - by) < b.r * (b.pill ? 1.5f : 1.25f))
            {
                out.buttons |= b.bits;
                if (b.bits & kL2)
                    out.left_trigger = 255;
                if (b.bits & kR2)
                    out.right_trigger = 255;
                used = true;
            }
        }
        /* The D-pad: the side of the cross the finger is on (diagonals too). */
        float dpx, dpy;
        dpad_at(f, dpx, dpy);
        const float dx = x - dpx, dy = y - dpy;
        if (!used && !on_game && std::hypot(dx, dy) < kDpadStep + kDpadR + 6)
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
        if (!used && !on_game && !g_left.active && in_left_zone(f, x, y))
        {
            g_left = {true, i, x, y, x, y};
            used = true;
        }
        if (!used && !on_game && !g_right.active && in_right_zone(f, x, y))
        {
            g_right = {true, i, x, y, x, y};
            used = true;
        }
        if (!used && !out.touch && (!f.split || on_game) && game.w > 0 && game.h > 0)
        {
            /* The touch pad: where on the game's area, 0..1920 by 0..1080. */
            out.touch = true;
            out.touch_x = std::clamp((wx - game.x) / game.w, 0.0f, 1.0f) * 1920.0f;
            out.touch_y = std::clamp((wy - game.y) / game.h, 0.0f, 1.0f) * 1080.0f;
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

void set_look(int size_percent, int opacity_percent)
{
    g_size = std::clamp(size_percent, 60, 160);
    g_opacity = std::clamp(opacity_percent, 20, 100);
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
    const float op = std::clamp(g_opacity.load(), 20, 100) / 80.0f; /* 80 is how they were made */
    auto rgbo = [op](std::uint32_t c, float a) { return porpoise::ui::rgba(c, std::clamp(a * op, 0.0f, 1.0f)); };
    const Frame f = frame();
    /* Layout units -> the Gfx's design space (its 16:9 area sits somewhere
     * in the window; what is drawn outside it still shows: set_window). */
    const float D = std::max(g.target_w(), 1.0f) / 1920.0f; /* window px per design px */
    const float S = f.k / D;                                 /* design px per layout unit */
    auto X = [&](float u) { return (f.x + u * f.k - g.origin_x()) / D; };
    auto Y = [&](float v) { return (f.y + v * f.k - g.origin_y()) / D; };
    if (f.split)
    {
        /* Below the game: a quiet panel so the controls have a home. */
        g.panel(X(0), Y(0), f.w * S, f.h * S, porpoise::ui::rgba(0x05080F, 0.92f), 1, 0, porpoise::ui::rgba(0x45D5FF, 0.18f), 1.2f);
    }
    auto disc = [&](float x, float y, float r, std::uint32_t colour, bool down) {
        g.blob(x, y + 6 * S, r * 2.5f, r * 2.5f, rgbo(0x000000, 0.18f));
        g.panel(x - r, y - r, r * 2, r * 2, rgbo(down ? colour : 0x0A1020, down ? 0.55f : 0.34f), 1, r,
                rgbo(colour, down ? 0.95f : 0.55f), 2.4f, down ? 14.0f : 0.0f);
    };
    for (const Button &b : buttons())
    {
        const bool down = (last.buttons & b.bits) == b.bits;
        const char *label = b.label;
        float ux, uy;
        place(f, b.at, b.dx, b.dy, ux, uy);
        const float bx = X(ux), by = Y(uy), r = b.r * S;
        if (b.pill)
        {
            /* Start and Menu: pills. */
            const float w = std::max(r * 2.6f, g.measure(Font::Bold, 26 * S, label) + 44 * S), h = r * 1.4f;
            g.panel(bx - w * 0.5f, by - h * 0.5f, w, h, rgbo(down ? b.colour : 0x0A1020, down ? 0.5f : 0.34f), 1,
                    h * 0.5f, rgbo(b.colour, down ? 0.95f : 0.55f), 2.0f);
            g.text_mid(Font::Bold, 26 * S, bx, by, rgbo(0xF4F7FF, 0.92f), Align::Center, label);
            continue;
        }
        disc(bx, by, r, b.colour, down);
        g.text_mid(Font::ExtraBold, r * 0.78f, bx, by, rgbo(0xF4F7FF, down ? 1.0f : 0.85f), Align::Center, label);
    }
    /* The D-pad. */
    const struct
    {
        float dx, dy, rot;
        std::uint32_t bit;
    } arms[] = {{0, -1, 0.0f, kUp}, {1, 0, 1.5707963f, kRight}, {0, 1, 3.1415926f, kDown}, {-1, 0, -1.5707963f, kLeft}};
    float dpx, dpy;
    dpad_at(f, dpx, dpy);
    for (const auto &a : arms)
    {
        const float x = X(dpx + a.dx * kDpadStep), y = Y(dpy + a.dy * kDpadStep), r = kDpadR * S;
        const bool down = (last.buttons & a.bit) != 0;
        g.panel(x - r, y - r, r * 2, r * 2, rgbo(down ? 0x45D5FF : 0x0A1020, down ? 0.5f : 0.34f), 1, 14 * S,
                rgbo(0xE8EEF8, down ? 0.95f : 0.5f), 2.0f);
        g.glyph(Glyph::Arrow, x, y, 24 * S, rgbo(0xF4F7FF, 0.85f), a.rot);
    }
    /* The sticks: a ring where they rest (or where the thumb started) and the knob. */
    auto stick = [&](const Stick &st, float hx, float hy, float scale, const char *label) {
        const float cx = X(st.active ? st.cx : hx), cy = Y(st.active ? st.cy : hy);
        const float ring = kStickRadius * scale * S;
        g.panel(cx - ring, cy - ring, ring * 2, ring * 2, rgbo(0x0A1020, 0.22f), 1, ring, rgbo(0xE8EEF8, 0.35f), 2.0f);
        float kx = cx, ky = cy;
        if (st.active)
        {
            float dx = st.x - st.cx, dy = st.y - st.cy;
            const float len = std::hypot(dx, dy);
            if (len > kStickRadius)
                dx *= kStickRadius / len, dy *= kStickRadius / len;
            kx += dx * scale * S;
            ky += dy * scale * S;
        }
        const float knob = 54 * scale * S;
        g.panel(kx - knob, ky - knob, knob * 2, knob * 2, rgbo(0x45D5FF, st.active ? 0.5f : 0.28f), 1, knob,
                rgbo(0x45D5FF, 0.85f), 2.4f, st.active ? 12.0f : 0.0f);
        if (label)
            g.text_mid(Font::Bold, 26 * scale * S, kx, ky, rgbo(0xF4F7FF, 0.9f), Align::Center, label);
    };
    stick(left, 340, f.h - 260, 1.0f, nullptr);
    stick(right, f.w - 600, f.h - 180, 0.62f, wii ? nullptr : "C");
}
} // namespace porpoise::touchctl
