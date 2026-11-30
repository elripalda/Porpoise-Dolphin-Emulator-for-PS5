/* Porpoise for Android: what only Android has, behind small calls the
 * platform layer (desktop/porpoise_platform.cpp) and the shared code use.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
#pragma once

#include <string>
#include <utility>
#include <vector>

namespace porpoise::android
{
/* At start, on the main thread, before anything reads a file: Porpoise's
 * home (the app's own folder, with the app's files unpacked into it on a
 * first start or after an update) and its data folder (a Porpoise folder on
 * the phone's storage with all files access, else the app's folder there),
 * linked as <home>/data. Returns the home, with a trailing slash. */
std::string prepare();
/* Where the player's things are (the data folder's real path). */
const std::string &data_folder();
/* The phone's storage and SD cards / USB drives, for the folder browser. */
std::vector<std::string> volumes();
/* The phone, for reports: "Google Pixel 8 (Android 15, Tensor G3)". */
std::string device_name();
/* A short buzz of the phone itself (menu ticks when no controller does it). */
void vibrate(int ms, int strength);
/* Open a web page in the browser. */
void open_url(const std::string &url);
/* The emulator's busy threads, kept on fast cores (Android 12's hints). */
void performance_threads(const std::vector<int> &tids, long long target_ns);
void frame_time(long long ns);
/* The class objects the JNI calls need, found on the main thread. */
void *net_class();
/* The same, from a Java thread of the app's own process (no SDL there). */
void init_classes(void *jni_env);
/* The phone's in-game menu (PorpoiseActivity): shown with what it needs to
 * know (key=value lines), its commands taken one at a time ("" when none),
 * news sent back to it (a state saved), and closed. */
void show_game_menu(const std::string &info);
std::string take_menu_command();
void push_menu_command(const std::string &command);
void menu_event(const std::string &event);
void hide_game_menu();
/* The engine is done: its activity closes (back to the app), then the process ends. */
void finish_engine();
} // namespace porpoise::android
