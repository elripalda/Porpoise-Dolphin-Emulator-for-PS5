/* Porpoise - on-screen controls for a touchscreen (Android).
 *
 * A GameCube pad drawn over the game: a control stick that starts where the
 * thumb lands on the left, the C-stick on the right, A B X Y, Z, L, R, Start,
 * the D-pad, and a Menu button for Porpoise's in-game menu. They hide when a
 * controller is in use and come back at the next touch. The buttons are the
 * DualSense's as Porpoise reads them (the GameCube layout: Cross A, Square B,
 * Circle X, Triangle Y, R1 Z, L2 / R2 the analog L and R, Options Start), so
 * every game, mapping and setting works as with a controller.
 *
 * A finger on the game itself (not on a control) is the touch pad: the Wii
 * Remote's pointer where Settings has it on the touch pad.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
#pragma once

#include <cstdint>
#include <utility>
#include <vector>

namespace porpoise::ui
{
class Gfx;
}

namespace porpoise::touchctl
{
struct Output
{
    std::uint32_t buttons = 0; /* the console's pad bits (porpoise_platform.cpp's pad_*) */
    int left_x = 128, left_y = 128, right_x = 128, right_y = 128; /* 0..255, 128 the middle */
    int left_trigger = 0, right_trigger = 0;
    bool touch = false;   /* a finger on the game: the touch pad */
    float touch_x = 0, touch_y = 0; /* on the game: 0..1920 by 0..1080 */
    bool any = false;     /* a finger is on a control */
};
/* From the fingers (window pixels) this frame. */
Output read(const std::vector<std::pair<float, float>> &fingers);
/* A controller was used: the controls hide until the screen is touched. */
void controller_used();
/* Shown (a touchscreen, no controller in use, the setting on). */
bool shown();
void set_enabled(bool on);
/* Settings > Controls: their size (percent, 60..160) and how solid (20..100). */
void set_look(int size_percent, int opacity_percent);
bool enabled();
/* What the buttons say: GameCube (A B X Y Z) or Wii (A B 1 2 - +). */
void set_wii(bool wii);
/* Over the game, each frame (porpoise_main.cpp's launch_frame). */
void draw(porpoise::ui::Gfx &g);
} // namespace porpoise::touchctl
