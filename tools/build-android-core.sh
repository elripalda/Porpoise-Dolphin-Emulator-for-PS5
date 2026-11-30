#!/usr/bin/env bash
# Porpoise for Android: Dolphin's libretro core (the same pinned libretro/dolphin
# tree and patches/dolphin/ps5-port.patch as the PS5's), built with the Android
# NDK for arm64-v8a. Dolphin picks its ARM64 JIT with fastmem there, and renders
# through Porpoise's Vulkan device like on the PS5.
#
#   ANDROID_SDK=<sdk dir with ndk/<version>> bash tools/build-android-core.sh
#
# Output: build/android/core/libdolphin_libretro.so and build/android/core/Sys
# (Dolphin's Sys data, staged into the APK's assets).
#
# Copyright (C) 2026 Ruben (Project Porpoise)
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
ANDROID_SDK=${ANDROID_SDK:-$HOME/android-sdk}
NDK=${ANDROID_NDK:-$(ls -d "$ANDROID_SDK"/ndk/* | sort -V | tail -1)}
ABI=${ABI:-arm64-v8a}
API=${ANDROID_API:-29}
JOBS=${JOBS:-$(nproc)}
CMAKE=${CMAKE:-cmake}

revision=4d23cf151640eb810cb1b8e9d9fc922cf59c0b87  # same pin as tools/build-dolphin.sh
src="$root/.deps/dolphin-src"
if [[ ! -d $src/.git ]]; then
    git clone --filter=blob:none --no-checkout https://github.com/libretro/dolphin.git "$src"
fi
if [[ -z ${DOLPHIN_DEV:-} ]]; then
    git -C "$src" cat-file -e "$revision^{commit}" 2>/dev/null || git -C "$src" fetch --quiet origin "$revision"
    git -C "$src" checkout --force --quiet "$revision"
    git -C "$src" clean -qfdx
    git -C "$src" -c url.https://github.com/libarchive/bzip2.git.insteadOf=https://gitlab.com/bzip2/bzip2.git \
        submodule update --init --recursive --quiet --jobs 8
    git -C "$src" apply --whitespace=nowarn "$root/patches/dolphin/ps5-port.patch"
    git -C "$src" apply --whitespace=nowarn "$root/patches/dolphin/android-port.patch"
fi

build="$root/build/android/core-$ABI"
out="$root/build/android/core"
mkdir -p "$build" "$out"
export GIT_CEILING_DIRECTORIES="$root/build"
echo "==> [android core] configuring ($ABI, API $API, NDK $(basename "$NDK"))"
"$CMAKE" -S "$src" -B "$build" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$ABI" -DANDROID_PLATFORM="android-$API" -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release \
    -DLIBRETRO=ON -DENABLE_X11=OFF -DENABLE_EGL=OFF -DUSE_SYSTEM_LIBS=OFF \
    -DUSE_MGBA=OFF -DENABLE_LLVM=OFF -DENCODE_FRAMEDUMPS=OFF -DUSE_UPNP=OFF \
    -DENABLE_SDL=OFF -DENABLE_CLI_TOOL=OFF -DENABLE_TESTS=OFF -DENABLE_QT=OFF \
    -DENABLE_AUTOUPDATE=OFF -DENABLE_ANALYTICS=OFF -DUSE_DISCORD_PRESENCE=OFF \
    -DUSE_RETRO_ACHIEVEMENTS=ON > "$build/configure.log" 2>&1 ||
    { tail -40 "$build/configure.log" >&2; exit 1; }
echo "==> [android core] building"
"$CMAKE" --build "$build" --target dolphin_libretro --parallel "$JOBS"
so=$(find "$build" -maxdepth 2 -name 'dolphin_libretro*.so' | head -1)
[[ -f $so ]] || { echo "error: no dolphin_libretro.so" >&2; exit 2; }
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded -o "$out/libdolphin_libretro.so" "$so"
rm -rf "$out/Sys"
cp -a "$src/Data/Sys" "$out/Sys"
rm -f "$out/Sys/totaldb.dsy"
find "$out/Sys" -maxdepth 1 -name 'wiitdb-*.txt' ! -name 'wiitdb-en.txt' -delete
cp -f "$src/COPYING" "$out/Dolphin-COPYING.txt"
echo "==> [android core] $out/libdolphin_libretro.so ($(stat -c %s "$out/libdolphin_libretro.so") bytes)"
