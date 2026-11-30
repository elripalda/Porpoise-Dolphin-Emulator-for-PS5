/* Porpoise on a desktop: the window, events and where things are.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
#pragma once

#include <string>
#include <utility>
#include <vector>

struct SDL_Window;

namespace porpoise::platform
{
/* SDL, the window and the working directory (the program's folder). */
bool init(int argc, char **argv);
/* Window and controller events; on the main thread, once a frame. */
void pump();
/* The window was closed (or Alt+F4): Porpoise should leave. */
bool quit_requested();
SDL_Window *window();
/* The window's drawable size changed since the last call. */
bool take_resized();
/* The refresh rate of the display the window is on. */
double display_hz();
/* A path made whole (from the program's folder). */
std::string absolute(const std::string &path);
/* A game is running: Escape opens the in-game menu instead of going back. */
void set_in_game(bool in_game);
void shutdown();

/* The touchscreen (Android). The first finger, in the launcher's 1920 x 1080
 * design space (the picture's 16:9 area; outside it reads past the edges). */
struct Touch
{
    bool down = false;       /* a finger is on the screen */
    float x = 0, y = 0;      /* where it is */
    float x0 = 0, y0 = 0;    /* where it went down */
    bool moved = false;      /* it went more than a little way: a drag, not a tap */
    double held_s = 0;       /* how long it's been down */
    int fingers = 0;         /* how many are down */
};
Touch touch();
/* A tap since the last call (down and up again, without dragging): where. */
bool take_tap(float &x, float &y);
/* Every finger, for the in-game controls: design-space points. */
std::vector<std::pair<float, float>> fingers();
/* The screen went away (the app went to the background): the next swapchain
 * needs a new surface. */
bool take_surface_lost();
/* The controller used last: 0 PlayStation, 1 Xbox-style (most Android
 * controllers, and the touchscreen), 2 Nintendo. */
int pad_style();
/* The launcher's 16:9 area in the window, in pixels: x, y, width, height. */
void design_area(float &x, float &y, float &w, float &h);
/* Every finger in window pixels. */
std::vector<std::pair<float, float>> fingers_px();
/* The window's size in pixels. */
void window_px(float &w, float &h);
/* Where things go in a game, in window pixels. The game's picture fits in
 * game_area; the touch controls lie over controls_area. On a tall screen
 * (portrait, a foldable's inner screen, a tablet held upright) with the
 * controls showing, the game sits on top and the controls get the space
 * below it; otherwise both are the whole window. */
struct Area
{
    float x = 0, y = 0, w = 0, h = 0;
};
Area game_area();
Area controls_area();
/* For the folder browser: the computer's drives ("C:/") and the player's own
 * folders (Downloads, Documents, Desktop), as label and path. */
std::vector<std::string> drives();
std::vector<std::pair<std::string, std::string>> user_folders();
} // namespace porpoise::platform
