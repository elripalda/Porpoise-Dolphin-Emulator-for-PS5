/* Porpoise 5.0 - which PS5 this is (a PS5 Pro or not), asked of the console.
 * Copyright (C) 2026 Ruben (Project Porpoise)
 * SPDX-License-Identifier: GPL-3.0-or-later */
#pragma once

#include <string>

namespace porpoise::console
{
/* The console's model name ("CFI-1215A", "CFI-7021"...), "" when it couldn't be
 * read (asked once, then kept). */
const std::string &model();
/* A PS5 Pro: its models are CFI-7xxx. False when the model couldn't be read. */
bool is_pro();
} // namespace porpoise::console
