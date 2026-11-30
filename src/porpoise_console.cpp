/* Porpoise 5.0 - which PS5 this is (porpoise_console.hpp).
 *
 * libkernel_sys's sceKernelGetHwModelName, looked up at run time (as the
 * notifications look up theirs, porpoise_notify.cpp) so a console that won't
 * give it only means "not known": Settings' Console choice then stays on
 * what the player picks.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
#include "porpoise_console.hpp"

#include <cstddef>
#include <cstdint>
#include <cstring>

#if !defined(PORPOISE_DESKTOP) && !defined(PORPOISE_HOST_PREVIEW)
#include <string>
#include <sys/stat.h>

#include "trace.hpp"

extern "C"
{
    int sceKernelLoadStartModule(const char *path, std::size_t args, const void *argp, std::uint32_t flags, void *opt,
                                 int *res);
    int sceKernelDlsym(int handle, const char *name, void **address);
}
#endif

namespace porpoise::console
{
namespace
{
std::string read_model()
{
#if defined(PORPOISE_DESKTOP) || defined(PORPOISE_HOST_PREVIEW)
    return {};
#else
    using ModelFn = int (*)(char *);
    ModelFn fn = nullptr;
    /* libkernel is loaded already: its usual handle first, then by path. */
    void *address = nullptr;
    if (sceKernelDlsym(0x2001, "sceKernelGetHwModelName", &address) == 0 && address)
        fn = reinterpret_cast<ModelFn>(address);
    static const char *const kPaths[] = {"/system/common/lib/libkernel_sys.sprx", "/system/priv/lib/libkernel_sys.sprx"};
    for (const char *path : kPaths)
    {
        if (fn)
            break;
        struct stat st;
        if (stat(path, &st) != 0)
            continue;
        int res = 0;
        const int handle = sceKernelLoadStartModule(path, 0, nullptr, 0, nullptr, &res);
        ps5::debug::mark_value((std::string("console: load ") + path).c_str(), handle);
        address = nullptr;
        if (handle >= 0 && sceKernelDlsym(handle, "sceKernelGetHwModelName", &address) == 0 && address)
            fn = reinterpret_cast<ModelFn>(address);
    }
    if (!fn)
    {
        ps5::debug::mark("console: the model name can't be asked for here");
        return {};
    }
    /* (the kernel's buffer: generous, the name is short) */
    char name[256];
    std::memset(name, 0, sizeof name);
    const int r = fn(name);
    name[sizeof name - 1] = 0;
    ps5::debug::mark_value((std::string("console: model ") + name).c_str(), r);
    if (r != 0)
        return {};
    std::string s = name;
    while (!s.empty() && (s.back() == ' ' || s.back() == '\n'))
        s.pop_back();
    return s;
#endif
}
} // namespace

const std::string &model()
{
    static const std::string m = read_model();
    return m;
}

bool is_pro()
{
    const std::string &m = model();
    return m.size() >= 5 && m.compare(0, 5, "CFI-7") == 0;
}
} // namespace porpoise::console
