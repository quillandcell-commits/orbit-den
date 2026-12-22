// =============================================================================
//  :core-yabasanshiro — YabaSanshiro (Yabause) libretro core (GPLv2-or-later), native only.
//  Produces libyabasanshiro_libretro.so; contains no Kotlin/Java code.
//  Source: third_party/yabasanshiro (upstream commit and our changes: see UPSTREAM.md there)
// =============================================================================
plugins {
    id("com.android.library")
}

android {
    namespace = "com.quillandcell.orbitden.coreyabasanshiro"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
        ndk {
            // arm64 = real phones; x86_64 = the Android Studio emulator
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_static")
            }
        }
    }

    buildTypes {
        release { isMinifyEnabled = false }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}
