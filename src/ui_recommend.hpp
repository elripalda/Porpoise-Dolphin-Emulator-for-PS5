/* Porpoise UI - recommended settings for a game, by its disc ID.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * Two sources:
 *   Dolphin's fixes   Dolphin's own per-game database (Sys/GameSettings/<ID>.ini,
 *                     shipped with the core): settings Dolphin's team found a
 *                     game needs. Dolphin applies them on its own; Porpoise
 *                     only shows them.
 *   Porpoise's picks  data/recommended.ini in Porpoise's GitHub repository,
 *                     downloaded once a day: Porpoise settings that run a game
 *                     best on PS5, as tested. The player applies them from the
 *                     game's settings.
 * Both are looked up by the six-character ID first (one region), then by its
 * first three characters (every region of the game). */
#pragma once

#include <string>
#include <utility>
#include <vector>

namespace porpoise::ui
{
namespace recommend
{
struct Fix
{
    std::string label; /* English, for tr() */
    std::string value; /* English for On / Off and the like */
    std::string why;   /* the database's own comment, when it has one (English, not translated) */
    std::string section, key, raw; /* as in the file: Video_Hacks, EFBToTextureEnable, False */
    /* The Settings key that overrides it (dolphin.<section>.<key>), and the
     * value that turns the fix off; empty when it is not an on/off setting. */
    std::string override_key, off_value;
};

struct Pick
{
    std::string note; /* why, from the feed */
    std::vector<std::pair<std::string, std::string>> values; /* Settings keys and values */
    /* 5.0: pro.<key> = value and pro_note: on a PS5 Pro, these go over values */
    std::string pro_note;
    std::vector<std::pair<std::string, std::string>> pro_values;
    bool pro = false; /* pick_for used the Pro picks */
};

/* feed: the downloaded data/recommended.ini; bundled: the copy that ships in
 * the app (the download wins game by game); game_settings: Dolphin's
 * Sys/GameSettings. */
void set_paths(const std::string &feed, const std::string &game_settings, const std::string &bundled = "");
/* A dolphin.<Section>.<Key> setting, said plainly: its label and its value. */
void describe_dolphin(const std::string &settings_key, const std::string &value, std::string &label,
                      std::string &value_text);
/* The feed was downloaded again: read it afresh next time. */
void feed_changed();
std::vector<Fix> dolphin_fixes(const std::string &id);
bool pick_for(const std::string &id, Pick &out);
/* 5.0: a game's line in Porpoise's compatibility list (data/compat.ini,
 * downloaded next to the feed; the bundled assets/compat.ini under it). */
struct Compat
{
    std::string status; /* perfect, playable, issues, slow, broken */
    std::string note;   /* English, from the list (not translated) */
    std::string issue;  /* GitHub issue number, "" none */
    std::string tested; /* the Porpoise version it was checked on */
};
bool compat_for(const std::string &id, Compat &out);
/* 5.0: the console is a PS5 Pro (Settings > Video > Console): pick_for adds a game's pro. picks. */
void set_pro(bool pro);
} // namespace recommend
} // namespace porpoise::ui
