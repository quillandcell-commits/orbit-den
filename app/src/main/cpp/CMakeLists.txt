# =============================================================================
#  liborbitbridge.so — the app's own native code (NOT GPL-derived source):
#  libretro frontend, OpenGL ES presenter, AAudio output, JNI.
#  It talks to the core (libyabasanshiro_libretro.so, built by :core-yabasanshiro) only
#  through dlopen() + the MIT-licensed libretro.h API.
# =============================================================================
cmake_minimum_required(VERSION 3.22.1)
project(orbitbridge CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(orbitbridge SHARED
    core/libretro_core.cpp
    core/hw_presenter.cpp
    core/vfs.cpp
    core/rewind.cpp
    android/aaudio_output.cpp
    android/gl_renderer.cpp
    android/emu_session.cpp
    android/jni_bridge.cpp
    android/jni_vfs.cpp)

target_include_directories(orbitbridge PRIVATE include core)
target_compile_options(orbitbridge PRIVATE -Wall -Wextra -Wno-unused-parameter -fvisibility=hidden)
target_link_options(orbitbridge PRIVATE "-Wl,-z,max-page-size=16384")  # 16 KB pages (Play requirement)
target_link_libraries(orbitbridge PRIVATE android log EGL GLESv3 aaudio dl z)
