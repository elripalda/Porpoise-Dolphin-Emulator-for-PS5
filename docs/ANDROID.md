# Porpoise For Android

Porpoise for Android is the same Porpoise launcher (its own C++/Vulkan UI, a libretro host) with the same patched Dolphin core, built for ARM64 phones and tablets. The PS5-only parts (jailbreak and sandbox, the PS5 file system, PS Move and the PS camera, system notifications and forwarders) are left out of the Android build.

## What It Needs

- Android 10 or newer, a 64-bit (arm64-v8a) device with Vulkan 1.1.
- A controller is optional: USB and Bluetooth pads work through SDL, and without one the screen shows GameCube or Wii controls in games.

## Building

Gradle is not used. `tools/build-android.sh` drives the SDK tools directly (aapt2, javac, d8, zipalign, apksigner).

```sh
ANDROID_SDK=/path/to/android-sdk   # with ndk/27.x, build-tools/35.x, platforms/android-35, cmake
SDL3_SRC=/path/to/SDL3             # SDL 3.4 sources
JOBS=8 bash tools/build-android.sh
```

The first run builds SDL3 and the Dolphin core (`tools/build-android-core.sh`, which applies `patches/dolphin/ps5-port.patch` and `android-port.patch`). The APK lands in `dist/android/Porpoise-<version>.apk`.

Signing: set `ANDROID_KEYSTORE`, `ANDROID_KEYSTORE_PASS` and `ANDROID_KEY_ALIAS` for a release key. Without them a test key is made in `build/android/test-key.jks`. Never commit a keystore.

## On The Device

- First start asks for access to your files. With it, Porpoise uses `/storage/emulated/0/Porpoise` (put games in `Porpoise/games`); without it, the app's own folder under `Android/data`.
- Touch: swipe in from the right edge for the side menu, swipe down from the top for shortcuts, tap to choose, drag to scroll. The Android back gesture works like Circle/B.
- Logs: `adb logcat -s Porpoise`, and `trace.txt` in the Porpoise folder.
