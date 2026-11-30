/* Porpoise 5.0 - shared shader lists (porpoise_shaderlists.hpp).
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
#include "porpoise_shaderlists.hpp"

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <sstream>
#include <string_view>
#include <sys/stat.h>
#include <unordered_set>

#if defined(PORPOISE_DESKTOP) || defined(PORPOISE_UI_PREVIEW)
#include <dirent.h>
#define LIST_OPENDIR opendir
#define LIST_READDIR readdir
#define LIST_CLOSEDIR closedir
#else
#include <ps5platform/libc.h> /* a title's own opendir is refused */
#define LIST_OPENDIR ps5_opendir
#define LIST_READDIR ps5_readdir
#define LIST_CLOSEDIR ps5_closedir
#endif

#include "trace.hpp"

namespace porpoise::shaderlists
{
namespace
{
bool read_file(const std::string &path, std::vector<std::uint8_t> &out)
{
    out.clear();
    std::FILE *f = std::fopen(path.c_str(), "rb");
    if (!f)
        return false;
    std::uint8_t buf[1 << 15];
    std::size_t n;
    while ((n = std::fread(buf, 1, sizeof buf, f)) > 0)
        out.insert(out.end(), buf, buf + n);
    const bool ok = !std::ferror(f);
    std::fclose(f);
    return ok;
}

/* Written whole or not at all (a .part renamed into place). */
bool write_file(const std::string &path, const std::uint8_t *data, std::size_t size)
{
    const std::string part = path + ".part";
    std::FILE *f = std::fopen(part.c_str(), "wb");
    if (!f)
        return false;
    bool ok = size == 0 || std::fwrite(data, 1, size, f) == size;
    ok = std::fclose(f) == 0 && ok;
    if (ok)
        ok = std::rename(part.c_str(), path.c_str()) == 0;
    if (!ok)
        std::remove(part.c_str());
    return ok;
}

long long file_size(const std::string &path)
{
    struct stat st;
    return stat(path.c_str(), &st) == 0 ? (long long)st.st_size : -1;
}

bool plain_id(const std::string &id)
{
    if (id.size() != 6)
        return false;
    for (const char c : id)
        if (!((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')))
            return false;
    return true;
}
} // namespace

bool valid(const std::vector<std::uint8_t> &data)
{
    if (data.size() < 8 || (data.size() - 8) % kRecord != 0)
        return false;
    std::uint32_t magic = 0, version = 0;
    std::memcpy(&magic, data.data(), 4);
    std::memcpy(&version, data.data() + 4, 4);
    return magic == kMagic && version == kVersion;
}

int download(const std::string &dir, const std::vector<std::string> &ids,
             const std::function<int(const std::string &, std::vector<std::uint8_t> &)> &get)
{
    mkdir(dir.c_str(), 0777);
    std::vector<std::uint8_t> index;
    const int status = get(std::string(kBaseUrl) + "index.txt", index);
    /* Kept whatever the answer (an empty one for none yet), so the next look
     * is a day away. */
    if (status != 200)
        index.clear();
    write_file(dir + "/index.txt", index.data(), index.size());
    if (status != 200)
    {
        ps5::debug::mark_value("shaderlists: no index", status);
        return 0;
    }
    std::istringstream in(std::string(index.begin(), index.end()));
    std::string line;
    int saved = 0;
    while (std::getline(in, line))
    {
        if (line.empty() || line[0] == '#')
            continue;
        std::istringstream row(line);
        std::string id;
        long long bytes = 0;
        if (!(row >> id >> bytes) || !plain_id(id) || bytes <= 8)
            continue;
        if (std::find(ids.begin(), ids.end(), id) == ids.end())
            continue; /* not in this library */
        const std::string path = dir + "/" + id + ".uidcache";
        if (file_size(path) == bytes)
            continue; /* have it */
        std::vector<std::uint8_t> data;
        if (get(std::string(kBaseUrl) + id + ".uidcache", data) == 200 && valid(data) &&
            write_file(path, data.data(), data.size()))
            ++saved;
    }
    return saved;
}

int merge_into(const std::string &dir, const std::string &cache_dir, const std::string &id)
{
    if (!plain_id(id))
        return -1;
    const std::string shared_path = dir + "/" + id + ".uidcache", own_path = cache_dir + "/" + id + ".uidcache";
    const std::string stamp = own_path + ".shared";
    struct stat shared_st, stamp_st;
    if (stat(shared_path.c_str(), &shared_st) != 0)
        return -1;
    /* Merged already since this shared list came. */
    if (stat(stamp.c_str(), &stamp_st) == 0 && stamp_st.st_mtime >= shared_st.st_mtime)
        return -1;
    std::vector<std::uint8_t> shared, own;
    if (!read_file(shared_path, shared) || !valid(shared))
        return -1;
    int added = 0;
    if (!read_file(own_path, own) || !valid(own))
    {
        /* None of its own yet (or one Dolphin would start over anyway). */
        mkdir(cache_dir.c_str(), 0777);
        if (!write_file(own_path, shared.data(), shared.size()))
            return -1;
        added = int((shared.size() - 8) / kRecord);
    }
    else
    {
        std::unordered_set<std::string_view> have;
        have.reserve((own.size() - 8) / kRecord * 2);
        const std::size_t own_size = own.size();
        for (std::size_t at = 8; at < own_size; at += kRecord)
            have.insert(std::string_view(reinterpret_cast<const char *>(own.data() + at), kRecord));
        std::vector<std::uint8_t> extra;
        for (std::size_t at = 8; at < shared.size(); at += kRecord)
        {
            const std::string_view rec(reinterpret_cast<const char *>(shared.data() + at), kRecord);
            if (have.find(rec) == have.end())
            {
                extra.insert(extra.end(), shared.begin() + std::ptrdiff_t(at),
                             shared.begin() + std::ptrdiff_t(at + kRecord));
                ++added;
            }
        }
        if (added > 0)
        {
            std::vector<std::uint8_t> merged = own; /* (have points into own: copied, not moved) */
            merged.insert(merged.end(), extra.begin(), extra.end());
            if (!write_file(own_path, merged.data(), merged.size()))
                return -1;
        }
    }
    if (std::FILE *f = std::fopen(stamp.c_str(), "w"))
        std::fclose(f);
    char line[160];
    std::snprintf(line, sizeof line, "shaderlists: %s: %d shared shader combinations added", id.c_str(), added);
    ps5::debug::mark(line);
    return added;
}

int export_to(const std::string &cache_dir, const std::string &out_dir)
{
    DIR *d = LIST_OPENDIR(cache_dir.c_str());
    if (!d)
        return 0;
    std::vector<std::string> names;
    while (const dirent *e = LIST_READDIR(d))
    {
        const std::string name = e->d_name;
        if (name.size() == 6 + 9 && name.compare(6, 9, ".uidcache") == 0 && plain_id(name.substr(0, 6)))
            names.push_back(name);
    }
    LIST_CLOSEDIR(d);
    if (names.empty())
        return 0;
    mkdir(out_dir.c_str(), 0777);
    int copied = 0;
    for (const std::string &name : names)
    {
        std::vector<std::uint8_t> data;
        if (read_file(cache_dir + "/" + name, data) && valid(data) &&
            write_file(out_dir + "/" + name, data.data(), data.size()))
            ++copied;
    }
    return copied;
}
} // namespace porpoise::shaderlists
