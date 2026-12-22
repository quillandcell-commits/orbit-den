# Orbit Den

A bring-your-own-files Sega Saturn emulator for Android, built on the YabaSanshiro (Yabause) libretro core.
No BIOS, games, box art or download links are included. Not affiliated with or endorsed by SEGA.

* `app/`: Kotlin/Compose app and `liborbitbridge.so` (JNI, OpenGL ES 3.1, AAudio, libretro frontend)
* `core-yabasanshiro/`: the emulator core, as `libyabasanshiro_libretro.so` (see `UPSTREAM.md` there)
* `native-tests/host_test.cpp`: runs the same frontend code and core on Linux, without a phone
* `tools/demo/`: the original homebrew demo discs used for testing and store pictures (CC0)

Open the folder in Android Studio and run `app`. Needs the Android SDK 36, NDK and CMake 3.22.1.

Licence: GPL-3.0 for the app; the core is GPL-2.0-or-later. Other notices are in the app under Settings, Licences.
