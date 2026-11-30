/* Porpoise 5.0 - shared shader lists: no stutter the first time a game is played.
 *
 * Dolphin keeps, for each game, the list of every shader combination it has
 * met (User/Cache/<ID>.uidcache, "PUID" version 9: an 8-byte header, then
 * fixed-size records). It is portable: the same list built on one console
 * names the same shaders on every other. With it, Dolphin builds those
 * shaders before or while the game starts instead of the moment they're
 * first drawn, which is the stutter. Every PS5 has the same GPU and Porpoise
 * ships one driver, so lists gathered from players fit every console.
 *
 * Porpoise downloads the lists published in the repository's shader-lists/v9
 * folder (an index.txt naming each game and its size), with the covers, once
 * a day, for the games in the library; at a game's start the shared list is
 * merged into the game's own (records it lacks are added; nothing of its own
 * is lost). Players give theirs with Settings > About > Share Shader Lists,
 * which copies them to a USB drive; tools/merge-shader-lists.py merges what
 * comes in and writes the index.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
#pragma once

#include <cstdint>
#include <functional>
#include <string>
#include <vector>

namespace porpoise::shaderlists
{
constexpr const char *kBaseUrl =
    "https://raw.githubusercontent.com/elripalda/Porpoise-Dolphin-Emulator-for-PS5/Main/shader-lists/v9/";
constexpr std::uint32_t kMagic = 0x44495550u; /* "PUID" */
constexpr std::uint32_t kVersion = 9;          /* GX_PIPELINE_UID_VERSION of the pinned Dolphin */
constexpr std::size_t kRecord = 566;           /* sizeof(SerializedGXPipelineUid) there */

/* Whether data is a list this Dolphin reads. */
bool valid(const std::vector<std::uint8_t> &data);
/* The index, then each listed game of ids whose list here differs in size;
 * get(url, out) returns the HTTP status. The number of lists saved. */
int download(const std::string &dir, const std::vector<std::string> &ids,
             const std::function<int(const std::string &, std::vector<std::uint8_t> &)> &get);
/* At a game's start: the shared list (dir/<ID>.uidcache) merged into the
 * game's own (cache_dir/<ID>.uidcache). The records added, -1 none to add. */
int merge_into(const std::string &dir, const std::string &cache_dir, const std::string &id);
/* Every game's own list copied to out_dir (made if needed). The number copied. */
int export_to(const std::string &cache_dir, const std::string &out_dir);
} // namespace porpoise::shaderlists
