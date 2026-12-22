# Changes to the PPSSPP source

`ppsspp/` is PPSSPP v2.0.1 (https://github.com/hrydgard/ppsspp, tag v2.0.1), GPL-2.0-or-later,
with unused folders removed (tests, other platforms, docs, icons, UI images). Changes, each marked
"Portable Den" in the source:

* `libretro/CMakeLists.txt`: the Android library is named `libpspcore.so`.
* `Common/File/FileUtil.cpp`, `Common/File/DirListing.cpp`: folders granted through Android's file
  picker (`/saf/...`) can be listed and inspected through the frontend's libretro VFS.
* `libretro/libretro.cpp`: asks for VFS version 3; adds `den_boot_state`, `den_boot_error`, `den_reload_cheats`.
* `Core/FileSystems/BlockDevices.*`, `Core/Loaders.cpp`: `.zso` discs (the `.cso` layout with LZ4 blocks).
* `libretro/den_no_network.c`: the core's network calls always fail, so games can't go online.
* `ext/glslang/CMakeLists.txt`: skips its tests when their folder isn't there.
* Placeholder `README.txt` in the asset folders whose contents were removed.
