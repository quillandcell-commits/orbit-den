# =============================================================================
#  libyabasanshiro_libretro.so: the YabaSanshiro (Yabause) core, GPLv2-or-later.
#  ys/ holds only the upstream files this build needs, with our changes applied
#  (see UPSTREAM.md). The app loads the result with dlopen() through the libretro API.
# =============================================================================
cmake_minimum_required(VERSION 3.22.1)
project(yscore C CXX ASM)
set(YS ys)
include(core_sources.cmake)

# arm64 phones use the recompiler. x86_64 (the Android Studio emulator) uses the interpreter:
# correct but slow, for development only.
if(CMAKE_SYSTEM_PROCESSOR MATCHES "aarch64|arm64")
  list(APPEND YS_SOURCES
    ${YS}/sh2_dynarec_devmiyax/DynarecSh2CInterface.cpp
    ${YS}/sh2_dynarec_devmiyax/DynarecSh2.cpp
    ${YS}/sh2_dynarec_devmiyax/dynalib_arm64.s)
endif()

add_library(ysc SHARED ${YS_SOURCES})
set_target_properties(ysc PROPERTIES OUTPUT_NAME yabasanshiro_libretro
  C_STANDARD 11 CXX_STANDARD 11 C_EXTENSIONS ON CXX_EXTENSIONS ON POSITION_INDEPENDENT_CODE ON)
target_include_directories(ysc PRIVATE
  ${YS}/libretro ${YS} ${YS}/libretro/libretro-common/include ${YS}/musashi
  ${YS}/libchdr/include ${YS}/libchdr/deps/lzma-19.00/include
  ${YS}/libchdr/deps/flac-1.3.3/include ${YS}/libchdr/deps/flac-1.3.3/src/include
  ${YS}/libchdr/deps/zlib-1.2.11)
target_compile_definitions(ysc PRIVATE
  __LIBRETRO__ HAVE_LIBGL HAVE_LROUND _7ZIP_ST FLAC__HAS_OGG=0 FLAC__NO_DLL NO_CLI
  HAVE_BUILTIN_BSWAP16=1 HAVE_BUILTIN_BSWAP32=1 HAVE_C99_VARIADIC_MACROS=1 HAVE_FLOORF=1
  HAVE_GETTIMEOFDAY=1 HAVE_STDINT_H=1 HAVE_SYS_TIME_H=1 IMPROVED_SAVESTATES ARCH_IS_LINUX=1
  HAVE_GLSYM_PRIVATE HAVE_SYS_PARAM_H HAVE_MUSASHI=1 _OGLES3_ HAVE_OPENGLES HAVE_OPENGLES3 NDEBUG
  "VERSION=\"3.4.2\"" "PACKAGE_VERSION=\"1.3.3\"" "GIT_VERSION=\" 848ad36-den1\"")
if(ANDROID)
  target_compile_definitions(ysc PRIVATE ANDROID)
endif()
if(CMAKE_SYSTEM_PROCESSOR MATCHES "aarch64|arm64")
  target_compile_definitions(ysc PRIVATE AARCH64 DYNAREC_DEVMIYAX=1)
endif()
# Always optimised, in debug builds too: an unoptimised core is unusably slow.
target_compile_options(ysc PRIVATE -w -O3 -ffast-math -fno-strict-aliasing
  $<$<COMPILE_LANGUAGE:C>:-Wno-implicit-function-declaration -Wno-int-conversion -Wno-incompatible-pointer-types>)

# Relative path: the project folder has a space in its name, which linkers handle badly here.
file(RELATIVE_PATH YS_LINK_T "${CMAKE_BINARY_DIR}" "${CMAKE_CURRENT_SOURCE_DIR}/${YS}/libretro/link.T")
target_link_options(ysc PRIVATE "-Wl,--version-script=${YS_LINK_T}" "-Wl,--no-undefined")
if(ANDROID)
  target_link_options(ysc PRIVATE "-Wl,-z,max-page-size=16384")   # 16 KB pages (Play requirement)
  target_link_libraries(ysc PRIVATE GLESv3 EGL log m)
else()
  find_package(Threads REQUIRED)
  target_link_libraries(ysc PRIVATE GLESv2 EGL m Threads::Threads)
endif()
