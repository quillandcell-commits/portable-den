# =============================================================================
#  :emubridge native  -  libpocketbridge.so
#  A small libretro *frontend*: it dlopen()s the core (libpspcore.so,
#  built by :pspcore) and provides OpenGL ES 3 (EGL), Oboe audio, input and JNI.
#  It contains no emulator code; the core is reached only through the libretro C API.
# =============================================================================
cmake_minimum_required(VERSION 3.22.1)
project(pocketbridge C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(oboe REQUIRED CONFIG)

add_library(pocketbridge SHARED
  jni_bridge.cpp
  emu_session.cpp
  egl_context.cpp
  gl_renderer.cpp
  oboe_audio.cpp
  libretro_host.cpp
  core_options.cpp
  vfs.cpp
  jni_vfs.cpp
  rewind.cpp
  log.cpp)

target_include_directories(pocketbridge PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_compile_options(pocketbridge PRIVATE -Wall -Wextra -Wno-unused-parameter -fvisibility=hidden)
target_link_libraries(pocketbridge PRIVATE oboe::oboe android log EGL GLESv3 dl z)
# 16 KB page-size compatible (required for Play on Android 15+ devices).
target_link_options(pocketbridge PRIVATE "-Wl,-z,max-page-size=16384")

# -----------------------------------------------------------------------------
#  libdendisc.so: reads titles and icons out of .chd discs for the game library.
# -----------------------------------------------------------------------------
set(CHDR_WANT_TESTS OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../pspcore/ppsspp/ext/libchdr chdr EXCLUDE_FROM_ALL)
add_library(dendisc SHARED dendisc.cpp)
target_link_libraries(dendisc PRIVATE chdr-static)
target_compile_options(dendisc PRIVATE -fvisibility=hidden -O2)
target_link_options(dendisc PRIVATE "-Wl,-z,max-page-size=16384")
