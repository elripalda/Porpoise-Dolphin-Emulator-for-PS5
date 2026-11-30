/* Porpoise 5.0 - the GameCube controller adapter (Nintendo's WUP-028 for the
 * Wii U and Switch, 057e:0337, and the Mayflash and other adapters in its
 * "Wii U" mode, which show the same ids), issue #41.
 *
 * Four real GameCube controllers on ports 1 to 4, read over the adapter's
 * ugen node the way the Switch 2's GameCube controller is
 * (porpoise_ns2gc.cpp): interface 0, an interrupt IN endpoint with 37-byte
 * reports and an interrupt OUT for its commands. 0x13 starts the reports;
 * 0x11 m1 m2 m3 m4 runs the rumble motors (the adapter's grey plug must be
 * in for rumble). Each report is 0x21, then 9 bytes a port: its state (0x10
 * a wired controller, 0x20 a WaveBird), two button bytes, the control stick,
 * the C-stick and the two triggers - the format Dolphin's own adapter code
 * reads (Core/InputCommon/GCAdapter.cpp).
 *
 * Each controller plays its own port, beside the DualSense of that player:
 * a button pressed on either is pressed, each stick whichever is pushed
 * further (porpoise_core.cpp, merge_gcadapter).
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
#pragma once

#include <cstdint>
#include <string>

namespace porpoise::gcadapter
{
constexpr std::uint16_t kVendor = 0x057e, kProduct = 0x0337;
constexpr int kPorts = 4;

/* A port's controller, in the Switch 2 controller's terms (ns2gc::Button
 * bits) so both merge the same way. Sticks: libretro's, up negative. */
struct Pad
{
    bool connected = false;
    bool wireless = false;
    std::uint32_t buttons = 0;
    std::int16_t lx = 0, ly = 0, rx = 0, ry = 0;
    std::int16_t lt = 0, rt = 0;
};

struct Status
{
    bool plugged = false; /* the adapter is open and reporting */
    std::string node;     /* "ugen1.3" */
    std::string failed;   /* the step that failed last, "" none */
    int controllers = 0;  /* ports with a controller */
    bool rumble_power = false; /* the grey plug is in (the state byte's 0x04) */
    std::uint32_t reports = 0;
};

/* Starts its thread (once): the adapter is looked for every two seconds. */
void start();
/* Lets go of the adapter before Porpoise closes (waits up to ms). */
bool close_for_exit(unsigned ms);
Status status();
Pad pad(int port);
/* The game's rumble for a port. */
void set_rumble(int port, bool on);
} // namespace porpoise::gcadapter
