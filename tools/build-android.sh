#!/usr/bin/env bash
# Porpoise for Android: the launcher (the shared src/, desktop/'s SDL platform
# layer and android/), SDL 3 and the Dolphin core (tools/build-android-core.sh)
# packed into a signed APK without Gradle: aapt2, javac, d8, zipalign, apksigner.
#
#   ANDROID_SDK=<sdk> SDL3_SRC=<SDL 3.4 source> bash tools/build-android.sh
#
# Output: dist/android/Porpoise-<version>.apk
#
# Signing: ANDROID_KEYSTORE / ANDROID_KEYSTORE_PASS / ANDROID_KEY_ALIAS name the
# release key. Without them a test key is made in build/android/ (an APK signed
# with it can't update over one signed with the release key).
#
# Copyright (C) 2026 Ruben (Project Porpoise)
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
ANDROID_SDK=${ANDROID_SDK:-$HOME/android-sdk}
SDL3_SRC=${SDL3_SRC:-$HOME/SDL3}
NDK=${ANDROID_NDK:-$(ls -d "$ANDROID_SDK"/ndk/* | sort -V | tail -1)}
BT=${ANDROID_BUILD_TOOLS:-$(ls -d "$ANDROID_SDK"/build-tools/* | sort -V | tail -1)}
PLATFORM=${ANDROID_PLATFORM_JAR:-$(ls -d "$ANDROID_SDK"/platforms/android-* | sort -V | tail -1)/android.jar}
API=29
ABI=arm64-v8a
JOBS=${JOBS:-$(nproc)}
CMAKE=${CMAKE:-$(ls -d "$ANDROID_SDK"/cmake/*/bin 2>/dev/null | sort -V | tail -1)/cmake}
[[ -x $CMAKE ]] || CMAKE=cmake
version=${PORPOISE_ANDROID_VERSION:-$(sed -n 's/.*kVersion = "\([^"]*\)".*/\1/p' "$root/src/ui_app_common.hpp" | head -1)}
version=${version:-5.0}
version_code=${PORPOISE_ANDROID_VERSION_CODE:-$(python3 -c "import sys; v=[int(x) for x in (sys.argv[1].split('-')[0].split('.')+['0','0'])[:3]]; print(v[0]*10000+v[1]*100+v[2])" "$version" 2>/dev/null || echo 50000)}
llvm="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
cxx="$llvm/aarch64-linux-android$API-clang++"
cc="$llvm/aarch64-linux-android$API-clang"
b="$root/build/android"
obj="$b/obj"
apkdir="$b/apk"
mkdir -p "$obj" "$b/sdl3" "$root/dist/android"

echo "==> [android] Porpoise $version ($version_code), NDK $(basename "$NDK"), build-tools $(basename "$BT")"

# ---- SDL 3 -------------------------------------------------------------------------------
if [[ ! -f $b/sdl3/libSDL3.so ]]; then
    echo "==> [android] SDL 3"
    "$CMAKE" -S "$SDL3_SRC" -B "$b/sdl3" -G Ninja \
        -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI=$ABI \
        -DANDROID_PLATFORM=android-$API -DCMAKE_BUILD_TYPE=Release -DSDL_SHARED=ON -DSDL_STATIC=OFF \
        -DSDL_TEST_LIBRARY=OFF -DSDL_TESTS=OFF > "$b/sdl3-configure.log"
    "$CMAKE" --build "$b/sdl3" --parallel "$JOBS" > "$b/sdl3-build.log"
fi

# ---- The core ----------------------------------------------------------------------------
core="$b/core/libdolphin_libretro.so"
[[ -f $core ]] || bash "$root/tools/build-android-core.sh"

# ---- libmain.so: Porpoise ----------------------------------------------------------------
# The PS5's own pieces stay out (as on Windows), and so do the PS5-only
# features with nothing to talk to on a phone: the jailbreak, the home screen
# forwarders, the PlayStation Move / PS3 Eye and the console's system update.
ps5_only="core_imports_ps5 core_loader_ps5 core_threads_ps5 crash_report memory_diagnostics memory_ps5 memory_status
permissions_ps5 sampler_ps5 thread_probe porpoise_jailbreak porpoise_http vulkan_trace libc_shims locale_shims
overflow_heap platform_wraps present_clock_ps5vk radv_icd_ps5 porpoise_notify porpoise_netfs porpoise_dns
porpoise_move_test"
sources=()
for f in "$root"/src/*.cpp "$root"/src/*.c "$root"/src/ps5fg/*.cpp; do
    base=$(basename "${f%.*}")
    [[ " $(echo $ps5_only) " == *" $base "* ]] && continue
    sources+=("$f")
done
sources+=("$root/desktop/porpoise_platform.cpp" "$root/desktop/porpoise_notify_desktop.cpp"
          "$root/desktop/porpoise_netfs_desktop.cpp" "$root"/android/*.cpp)
[[ -f $root/build/title_build_identity.h ]] ||
    echo "#define PS5_RETROARCH_BUILD_ID \"Porpoise build identity: android $version\"" > "$root/build/title_build_identity.h"
common=(-DPORPOISE_DESKTOP -DPORPOISE_ANDROID -DPORPOISE -DPORPOISE_ANDROID_VERSION="\"$version\"" -O2 -g0 -fPIC
    -ffunction-sections -fdata-sections -fvisibility=hidden
    -I"$root/src" -I"$root/desktop" -I"$root/android" -I"$root/desktop/include" -I"$root/third_party"
    -I"$root/third_party/libretro" -I"$root/third_party/vulkan" -I"$root/third_party/stb" -I"$root/build"
    -I"$SDL3_SRC/include" -w)
echo "==> [android] compiling ${#sources[@]} files"
objects=()
pids=()
failed=0
for f in "${sources[@]}"; do
    rel=${f#"$root/"}
    o="$obj/${rel//\//_}.o"
    objects+=("$o")
    stale=0
    if [[ ! -f $o || ! -f $o.d || $f -nt $o ]]; then
        stale=1
    else
        # A header it includes changed (the .d file lists them).
        while read -r dep; do
            [[ -n $dep && $dep -nt $o ]] && { stale=1; break; }
        done < <(sed -e 's/^[^:]*://' -e 's/\\$//' "$o.d" | tr ' ' '\n')
    fi
    if (( stale )); then
        if [[ $f == *.c ]]; then
            "$cc" -std=c11 "${common[@]}" -MMD -MF "$o.d" -c "$f" -o "$o" &
        else
            "$cxx" -std=c++20 "${common[@]}" -MMD -MF "$o.d" -c "$f" -o "$o" &
        fi
        pids+=($!)
        if (( ${#pids[@]} >= JOBS )); then
            wait "${pids[0]}" || failed=1
            pids=("${pids[@]:1}")
        fi
    fi
done
for p in "${pids[@]}"; do wait "$p" || failed=1; done
(( failed == 0 )) || { echo "error: compiling failed" >&2; exit 1; }
echo "==> [android] linking libmain.so"
"$cxx" -shared -o "$b/libmain.so" "${objects[@]}" -L"$b/sdl3" -lSDL3 -llog -landroid -static-libstdc++ \
    -Wl,--gc-sections -Wl,--no-undefined -Wl,-z,max-page-size=16384 -Wl,--exclude-libs,ALL
"$llvm/llvm-strip" --strip-unneeded "$b/libmain.so"

# ---- The APK's contents ------------------------------------------------------------------
echo "==> [android] staging"
rm -rf "$apkdir"
mkdir -p "$apkdir/lib/$ABI" "$apkdir/assets/files" "$apkdir/res" "$b/classes" "$b/gen"
cp "$b/libmain.so" "$b/sdl3/libSDL3.so" "$core" "$apkdir/lib/$ABI/"
files="$apkdir/assets/files"
cp -a "$root/assets" "$files/assets"
mkdir -p "$files/system/dolphin-emu" "$files/porpoise" "$files/cores" "$files/content" "$files/licenses"
cp -a "$b/core/Sys" "$files/system/dolphin-emu/Sys"
cp "$root/config/options.ini" "$files/porpoise/options.ini"
cp "$root/config/LEGAL.txt" "$files/LEGAL.txt"
cp "$root/LICENSE" "$files/licenses/Porpoise-GPL-3.0.txt"
[[ -f $b/core/Dolphin-COPYING.txt ]] && cp "$b/core/Dolphin-COPYING.txt" "$files/licenses/Dolphin-GPL-2.0.txt"
cp "$SDL3_SRC/LICENSE.txt" "$files/licenses/SDL3-zlib.txt"
# The list prepare() unpacks from (android/porpoise_android.cpp).
(cd "$files" && find . -type f ! -name '.*' | sed 's#^\./##' | sort) > "$apkdir/assets/porpoise-files.txt"
echo "==> [android] $(wc -l < "$apkdir/assets/porpoise-files.txt") app files"

# Icons: the white Porpoise mark on the night blue, as an adaptive icon, and
# the Android TV banner.
res="$b/res"
rm -rf "$res"
cp -a "$root/android/res" "$res"
python3 - "$root/android/brand" "$res" <<'PY'
import io, sys, cairosvg
from PIL import Image, ImageDraw, ImageFilter
brand, res = sys.argv[1], sys.argv[2]
import os
night = (5, 8, 15, 255)
def svg(name, width):
    png = cairosvg.svg2png(url=os.path.join(brand, name), output_width=width)
    return Image.open(io.BytesIO(png)).convert("RGBA")
def glow_bg(w, h):
    bg = Image.new("RGBA", (w, h), night)
    g = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(g)
    d.ellipse((w * 0.05, h * 0.25, w * 0.95, h * 1.15), fill=(69, 213, 255, 70))
    g = g.filter(ImageFilter.GaussianBlur(w * 0.18))
    return Image.alpha_composite(bg, g)
dens = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
for name, k in dens.items():
    d = os.path.join(res, "mipmap-" + name)
    os.makedirs(d, exist_ok=True)
    size = int(108 * k)
    fg = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    mark = svg("porpoise-mark.svg", int(size * 0.56))
    fg.alpha_composite(mark, ((size - mark.width) // 2, (size - mark.height) // 2))
    fg.save(os.path.join(d, "ic_launcher_foreground.png"))
    glow_bg(size, size).save(os.path.join(d, "ic_launcher_background.png"))
    legacy = int(48 * k)
    icon = glow_bg(legacy, legacy)
    m = svg("porpoise-mark.svg", int(legacy * 0.72))
    icon.alpha_composite(m, ((legacy - m.width) // 2, (legacy - m.height) // 2))
    mask = Image.new("L", (legacy, legacy), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, legacy - 1, legacy - 1), radius=int(legacy * 0.22), fill=255)
    out = Image.new("RGBA", (legacy, legacy), (0, 0, 0, 0))
    out.paste(icon, (0, 0), mask)
    out.save(os.path.join(d, "ic_launcher.png"))
os.makedirs(os.path.join(res, "drawable-xhdpi"), exist_ok=True)
banner = glow_bg(640, 360)
logo = svg("porpoise-logo.svg", 420)
banner.alpha_composite(logo, ((640 - logo.width) // 2, (360 - logo.height) // 2))
banner.save(os.path.join(res, "drawable-xhdpi", "banner.png"))
# The app's logo (white, for the dark UI): one big copy, scaled down by Android.
os.makedirs(os.path.join(res, "drawable-nodpi"), exist_ok=True)
svg("porpoise-logo.svg", 900).save(os.path.join(res, "drawable-nodpi", "porpoise_logo.png"))
PY
mkdir -p "$res/mipmap-anydpi-v26"
cat > "$res/mipmap-anydpi-v26/ic_launcher.xml" <<'XML'
<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@mipmap/ic_launcher_background" />
    <foreground android:drawable="@mipmap/ic_launcher_foreground" />
    <monochrome android:drawable="@mipmap/ic_launcher_foreground" />
</adaptive-icon>
XML
sed -e "s/@VERSION_CODE@/$version_code/" -e "s/@VERSION_NAME@/$version/" "$root/android/AndroidManifest.xml" > "$b/AndroidManifest.xml"

# ---- Resources, Java, dex ----------------------------------------------------------------
echo "==> [android] resources"
rm -rf "$b/compiled" && mkdir -p "$b/compiled"
"$BT/aapt2" compile --dir "$res" -o "$b/compiled/res.zip"
"$BT/aapt2" link -o "$b/base.apk" -I "$PLATFORM" --manifest "$b/AndroidManifest.xml" \
    --java "$b/gen" --min-sdk-version $API --target-sdk-version 35 \
    --version-code "$version_code" --version-name "$version" -A "$apkdir/assets" "$b/compiled/res.zip"
echo "==> [android] java"
rm -rf "$b/classes" && mkdir -p "$b/classes"
javac -nowarn -source 17 -target 17 -encoding UTF-8 -classpath "$PLATFORM" -d "$b/classes" \
    $(find "$SDL3_SRC/android-project/app/src/main/java" "$root/android/java" "$b/gen" -name '*.java') 2> "$b/javac.log" ||
    { cat "$b/javac.log" >&2; exit 1; }
"$BT/d8" --release --min-api $API --lib "$PLATFORM" --output "$b" $(find "$b/classes" -name '*.class')

# ---- Pack, align, sign -------------------------------------------------------------------
echo "==> [android] packing"
cp "$b/base.apk" "$b/unsigned.apk"
(cd "$b" && zip -q -X "unsigned.apk" classes.dex)
# Native libraries stored, page-aligned (zipalign -P 16); assets compressed.
(cd "$apkdir" && zip -q -X -0 -r "$b/unsigned.apk" lib)
rm -f "$b/aligned.apk"
"$BT/zipalign" -P 16 -f 4 "$b/unsigned.apk" "$b/aligned.apk"
if [[ -n ${ANDROID_KEYSTORE:-} ]]; then
    ks=$ANDROID_KEYSTORE; ks_pass=${ANDROID_KEYSTORE_PASS:?}; alias=${ANDROID_KEY_ALIAS:-porpoise}
else
    ks="$b/test-key.jks"; ks_pass=porpoise-test; alias=porpoise
    [[ -f $ks ]] || keytool -genkeypair -keystore "$ks" -storepass "$ks_pass" -keypass "$ks_pass" -alias "$alias" \
        -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Porpoise Test, O=Project Porpoise" > /dev/null 2>&1
    echo "==> [android] signing with the TEST key (set ANDROID_KEYSTORE for a release)"
fi
out="$root/dist/android/Porpoise-$version.apk"
"$BT/apksigner" sign --ks "$ks" --ks-pass "pass:$ks_pass" --ks-key-alias "$alias" --out "$out" "$b/aligned.apk"
"$BT/apksigner" verify "$out"
rm -f "$out.idsig"
echo "==> [android] $out ($(stat -c %s "$out") bytes)"
