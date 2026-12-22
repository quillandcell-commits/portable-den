
set(LIBRETRO_SRCS
	libretro.cpp
	LibretroGraphicsContext.cpp
	LibretroGLContext.cpp
	LibretroGLCoreContext.cpp
	LibretroVR.cpp
	LibretroVulkanContext.cpp
	LibretroVulkanPresentation.cpp)

if(WIN32)
	set(LIBRETRO_SRCS ${LIBRETRO_SRCS}
		LibretroD3D11Context.cpp)
endif()

set(LIBRETRO_SRCS ${LIBRETRO_SRCS}
	libretro-common/compat/compat_posix_string.c
	libretro-common/compat/fopen_utf8.c
	libretro-common/compat/compat_strl.c
	libretro-common/encodings/encoding_utf.c
	libretro-common/file/file_path.c
	libretro-common/file/file_path_io.c
	libretro-common/streams/file_stream.c
	libretro-common/streams/file_stream_transforms.c
	libretro-common/string/rstrtod.c
	libretro-common/string/stdstring.c
	libretro-common/time/rtime.c
	libretro-common/vfs/vfs_implementation.c)

include_directories(libretro)

add_library(ppsspp_libretro SHARED ${LIBRETRO_SRCS})
if(NOT ANDROID)
	set(LIBRARY_OUTPUT_PATH "${CMAKE_BINARY_DIR}")
endif()
set_target_properties(ppsspp_libretro PROPERTIES PREFIX "")
if(ANDROID)
	# Portable Den: Android only loads libraries named lib*.so.
	set_target_properties(ppsspp_libretro PROPERTIES PREFIX "lib" OUTPUT_NAME "pspcore" SUFFIX ".so")
endif()
target_include_directories(ppsspp_libretro PRIVATE libretro-common/include)

if(NOT MSVC)
   if (APPLE OR IOS)
   	target_link_libraries(ppsspp_libretro objc "-Wl,-exported_symbols_list,${CMAKE_CURRENT_SOURCE_DIR}/libretro.osx.def")
   else()
   	target_link_libraries(ppsspp_libretro "-Wl,-Bsymbolic")
   endif()
endif()
target_link_libraries(ppsspp_libretro Core ${CMAKE_THREAD_LIBS_INIT})
if(ANDROID)
	target_link_libraries(ppsspp_libretro log)
	# Portable Den: no network for games, whatever the core's settings say.
	target_sources(ppsspp_libretro PRIVATE den_no_network.c)
	foreach(f socket connect getaddrinfo gethostbyname getifaddrs)
		target_link_libraries(ppsspp_libretro "-Wl,--wrap=${f}")
	endforeach()
endif()
