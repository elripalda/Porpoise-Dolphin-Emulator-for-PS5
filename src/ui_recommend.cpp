/* Porpoise UI - recommended settings for a game, by its disc ID.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
#include "ui_recommend.hpp"

#include <algorithm>
#include <cstdio>
#include <map>

namespace porpoise::ui::recommend
{
namespace
{
std::string g_feed_path, g_settings_dir, g_bundled_path;
bool g_loaded = false;
bool g_pro = false;
std::map<std::string, Pick> g_picks;
std::map<std::string, Compat> g_compat;

std::string trim(std::string s)
{
    const char *ws = " \t\r\n";
    s.erase(0, s.find_first_not_of(ws));
    const auto end = s.find_last_not_of(ws);
    s.erase(end == std::string::npos ? 0 : end + 1);
    return s;
}

std::string upper(std::string s)
{
    for (char &c : s)
        if (c >= 'a' && c <= 'z')
            c = char(c - 'a' + 'A');
    return s;
}

void read_feed(const std::string &path)
{
    std::FILE *f = std::fopen(path.c_str(), "r");
    if (!f)
        return;
    char line[1024];
    std::string id;
    std::map<std::string, Pick> here;
    while (std::fgets(line, sizeof line, f))
    {
        const std::string s = trim(line);
        if (s.empty() || s[0] == '#' || s[0] == ';')
            continue;
        if (s.front() == '[' && s.back() == ']')
        {
            id = upper(trim(s.substr(1, s.size() - 2)));
            here[id];
            continue;
        }
        const auto eq = s.find('=');
        if (id.empty() || eq == std::string::npos)
            continue;
        const std::string k = trim(s.substr(0, eq)), v = trim(s.substr(eq + 1));
        if (k == "note")
            here[id].note = v;
        else if (k == "pro_note")
            here[id].pro_note = v;
        else if (k.rfind("pro.", 0) == 0 && k.size() > 4)
            here[id].pro_values.push_back({k.substr(4), v});
        else if (!k.empty())
            here[id].values.push_back({k, v});
    }
    std::fclose(f);
    for (auto &kv : here)
        g_picks[kv.first] = kv.second; /* a later file wins, game by game */
}

/* compat.ini in the same folder as a recommended.ini. */
std::string compat_path(const std::string &feed)
{
    const std::size_t slash = feed.rfind('/');
    return slash == std::string::npos ? std::string() : feed.substr(0, slash) + "/compat.ini";
}

void read_compat(const std::string &path)
{
    std::FILE *f = path.empty() ? nullptr : std::fopen(path.c_str(), "r");
    if (!f)
        return;
    char line[1024];
    std::string id;
    std::map<std::string, Compat> here;
    while (std::fgets(line, sizeof line, f))
    {
        const std::string s = trim(line);
        if (s.empty() || s[0] == '#' || s[0] == ';')
            continue;
        if (s.front() == '[' && s.back() == ']')
        {
            id = upper(trim(s.substr(1, s.size() - 2)));
            here[id];
            continue;
        }
        const auto eq = s.find('=');
        if (id.empty() || eq == std::string::npos)
            continue;
        const std::string k = trim(s.substr(0, eq)), v = trim(s.substr(eq + 1));
        Compat &c = here[id];
        if (k == "status")
            c.status = v;
        else if (k == "note")
            c.note = v;
        else if (k == "issue")
            c.issue = v;
        else if (k == "tested")
            c.tested = v;
    }
    std::fclose(f);
    for (auto &kv : here)
        if (!kv.second.status.empty())
            g_compat[kv.first] = kv.second;
}

void load_feed()
{
    g_loaded = true;
    g_picks.clear();
    g_compat.clear();
    if (!g_bundled_path.empty())
        read_feed(g_bundled_path);
    read_feed(g_feed_path);
    read_compat(compat_path(g_bundled_path));
    read_compat(compat_path(g_feed_path));
}

/* Dolphin's keys, said plainly. Unknown ones are shown as Dolphin names them. */
struct Known
{
    const char *key, *label;
    const char *on, *off; /* how True / False read; nullptr: show the number */
};
constexpr Known kKnown[] = {
    {"SafeTextureCacheColorSamples", "Texture Cache Accuracy", nullptr, nullptr},
    {"ImmediateXFBEnable", "Show Frames Immediately (XFB)", "On", "Off"},
    {"EFBToTextureEnable", "EFB Copies", "To Texture Only", "To RAM Too (Accurate)"},
    {"XFBToTextureEnable", "XFB Copies", "To Texture Only", "To RAM Too (Accurate)"},
    {"CPUThread", "Dual Core", "On", "Off"},
    {"SyncGPU", "Dual Core in Step (Sync GPU)", "On", "Off"},
    {"EnableJIT", "CPU Recompiler", "On", "Off"},
    {"DSPHLE", "Audio Emulation", "Fast (HLE)", "Accurate (LLE)"},
    {"ForceTextureFiltering", "Texture Filtering", nullptr, nullptr},
    {"EFBAccessEnable", "CPU Access to the EFB", "On", "Off"},
    {"EFBEmulateFormatChanges", "Emulate EFB Format Changes", "On", "Off"},
    {"DeferEFBCopies", "Defer EFB Copies", "On", "Off"},
    {"MMU", "Full Memory Management (MMU)", "On", "Off"},
    {"PageTableFastmem", "Virtual Memory Mapping", "On", "Off"},
    {"VertexRounding", "Vertex Rounding", "On", "Off"},
    {"FPRF", "Floating-Point Result Flags", "On", "Off"},
    {"SyncOnSkipIdle", "Sync on Idle Skipping", "On", "Off"},
    {"CPUCull", "Cull Vertices on the CPU", "On", "Off"},
    {"FastTextureSampling", "Fast Texture Sampling", "On", "Off"},
    {"ArbitraryMipmapDetection", "Arbitrary Mipmap Detection", "On", "Off"},
    {"MemoryCardSize", "Memory Card Size", nullptr, nullptr},
    {"BBoxEnable", "Bounding Box", "On", "Off"},
    {"MSAA", "Anti-Aliasing", nullptr, nullptr},
    {"DisableICache", "Instruction Cache", "Off", "On"},
    {"VISkip", "Skip VI Interrupts", "On", "Off"},
    {"FastDepthCalc", "Fast Depth Calculation", "On", "Off"},
    {"EarlyXFBOutput", "Early XFB Output", "On", "Off"},
    {"PerfQueriesEnable", "Performance Queries", "On", "Off"},
    {"ProgressiveScan", "Progressive Scan", "On", "Off"},
    {"AccurateNaNs", "Accurate NaNs", "On", "Off"},
    {"LowDCBZHack", "Low DCBZ Hack", "On", "Off"},
    {"OverclockEnable", "CPU Overclock", "On", "Off"},
    {"EnableGPUTextureDecoding", "GPU Texture Decoding", "On", "Off"},
};
/* Settings that change nothing a player sees on PS5. */
constexpr const char *kSkip[] = {"StereoConvergence", "StereoEFBMonoDepth", "SuggestedAspectRatio", "HSPDevice",
                                 "RealWiiRemoteRepeatReports", "WidescreenHeuristicWidescreenRatio",
                                 "WidescreenHeuristicStandardRatio", "WidescreenHeuristicAspectRatioSlop"};

bool is_true(const std::string &v)
{
    return v == "True" || v == "true" || v == "1";
}

void read_fixes(const std::string &path, std::vector<Fix> &out)
{
    std::FILE *f = std::fopen(path.c_str(), "r");
    if (!f)
        return;
    char line[1024];
    std::string section, comment;
    while (std::fgets(line, sizeof line, f))
    {
        const std::string s = trim(line);
        if (s.empty())
        {
            comment.clear();
            continue;
        }
        if (s[0] == '#')
        {
            const std::string c = trim(s.substr(1));
            /* Skip the file's own boilerplate. */
            if (c.rfind("Values set here", 0) == 0 || c.rfind("Add ", 0) == 0 || c.find(" - ") != std::string::npos)
                continue;
            comment += (comment.empty() ? "" : " ") + c;
            continue;
        }
        if (s.front() == '[')
        {
            section = s;
            comment.clear();
            continue;
        }
        /* Patches and cheats are lists of codes, not settings. */
        if (section == "[OnFrame]" || section == "[ActionReplay]" || section == "[Gecko]" ||
            section.find("Enabled]") != std::string::npos || s[0] == '$' || s[0] == '*')
            continue;
        const auto eq = s.find('=');
        if (eq == std::string::npos)
            continue;
        const std::string k = trim(s.substr(0, eq)), v = trim(s.substr(eq + 1));
        bool skip = false;
        for (const char *x : kSkip)
            skip |= k == x;
        if (skip)
        {
            comment.clear();
            continue;
        }
        Fix fix;
        fix.label = k;
        fix.value = v;
        fix.why = comment;
        fix.section = section.size() > 2 ? section.substr(1, section.size() - 2) : section;
        fix.key = k;
        fix.raw = v;
        if (v == "True" || v == "False" || v == "true" || v == "false")
        {
            fix.override_key = "dolphin." + fix.section + "." + k;
            fix.off_value = is_true(v) ? "False" : "True";
        }
        else if (k == "SafeTextureCacheColorSamples" && v != "128")
        {
            /* (Oct 25: a slower texture cache can't be turned off otherwise:
             * off is the fast one, Porpoise's own) */
            fix.override_key = "dolphin." + fix.section + "." + k;
            fix.off_value = "128";
        }
        for (const Known &kn : kKnown)
            if (k == kn.key)
            {
                fix.label = kn.label;
                if (kn.on)
                    fix.value = is_true(v) ? kn.on : kn.off;
                else if (k == "SafeTextureCacheColorSamples")
                    fix.value = v == "0" ? "Safe" : v == "512" ? "Middle" : "Fast";
            }
        /* A later file for the same setting (the region's) wins. */
        for (auto it = out.begin(); it != out.end(); ++it)
            if (it->label == fix.label)
            {
                out.erase(it);
                break;
            }
        out.push_back(fix);
        comment.clear();
    }
    std::fclose(f);
}
} // namespace

void set_paths(const std::string &feed, const std::string &game_settings, const std::string &bundled)
{
    g_feed_path = feed;
    g_settings_dir = game_settings;
    g_bundled_path = bundled;
    g_loaded = false;
}

void describe_dolphin(const std::string &settings_key, const std::string &value, std::string &label,
                      std::string &value_text)
{
    const std::size_t dot = settings_key.rfind('.');
    const std::string k = dot == std::string::npos ? settings_key : settings_key.substr(dot + 1);
    label = k;
    value_text = value;
    for (const Known &kn : kKnown)
        if (k == kn.key)
        {
            label = kn.label;
            if (kn.on)
                value_text = is_true(value) ? kn.on : kn.off;
        }
}

void feed_changed()
{
    g_loaded = false;
}

std::vector<Fix> dolphin_fixes(const std::string &id)
{
    std::vector<Fix> out;
    if (id.size() < 3 || g_settings_dir.empty())
        return out;
    /* As Dolphin reads them: every region's file, then this region's. */
    read_fixes(g_settings_dir + "/" + id.substr(0, 3) + ".ini", out);
    if (id.size() >= 6)
        read_fixes(g_settings_dir + "/" + id.substr(0, 6) + ".ini", out);
    /* A game that uses the MMU: Dolphin's mapping of its virtual memory, on by
     * default, offered as a switch. On the PS5's 16 KB pages few of the game's
     * 4 KB pages can be mapped, and each change to its page table is rescanned
     * all the same; off may run such a game faster. */
    for (const Fix &fix : out)
        if (fix.key == "MMU" && is_true(fix.raw))
        {
            Fix map;
            map.label = "Virtual Memory Mapping";
            map.value = "On";
            map.section = "Core";
            map.key = "PageTableFastmem";
            map.raw = "True";
            map.override_key = "dolphin.Core.PageTableFastmem";
            map.off_value = "False";
            out.push_back(map);
            break;
        }
    return out;
}

void set_pro(bool pro)
{
    g_pro = pro;
}

bool compat_for(const std::string &id, Compat &out)
{
    if (!g_loaded)
        load_feed();
    const std::string key = upper(id);
    for (const std::string &k : {key.substr(0, std::min<std::size_t>(6, key.size())),
                                 key.substr(0, std::min<std::size_t>(3, key.size()))})
    {
        const auto it = g_compat.find(k);
        if (!k.empty() && it != g_compat.end())
        {
            out = it->second;
            return true;
        }
    }
    return false;
}

bool pick_for(const std::string &id, Pick &out)
{
    if (!g_loaded)
        load_feed();
    const std::string key = upper(id);
    for (const std::string &k : {key.substr(0, std::min<std::size_t>(6, key.size())),
                                 key.substr(0, std::min<std::size_t>(3, key.size()))})
    {
        const auto it = g_picks.find(k);
        if (!k.empty() && it != g_picks.end() && (!it->second.values.empty() || (g_pro && !it->second.pro_values.empty())))
        {
            out = it->second;
            if (g_pro && !out.pro_values.empty())
            {
                /* The Pro's value for a key the base picks have, or one more pick. */
                for (const auto &pv : out.pro_values)
                {
                    bool replaced = false;
                    for (auto &bv : out.values)
                        if (bv.first == pv.first)
                        {
                            bv.second = pv.second;
                            replaced = true;
                        }
                    if (!replaced)
                        out.values.push_back(pv);
                }
                if (!out.pro_note.empty())
                    out.note = out.pro_note;
                out.pro = true;
            }
            return true;
        }
    }
    return false;
}
} // namespace porpoise::ui::recommend
