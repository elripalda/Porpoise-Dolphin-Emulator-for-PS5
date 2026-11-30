#!/bin/bash
# Porpoise 5.0: builds and runs tests/smaa on the host's Vulkan (lavapipe will do:
# VK_ICD_FILENAMES=/usr/share/vulkan/icd.d/lvp_icd.json). SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)
out=$(mktemp -d)
c++ -std=c++20 -O1 -Wall -Wextra -Wno-missing-field-initializers -I"$root/src" "$root/tests/smaa/test_smaa.cpp" -lvulkan -o "$out/test_smaa"
for mode in 1 2; do "$out/test_smaa" $mode; done
