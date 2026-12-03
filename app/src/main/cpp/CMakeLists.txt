# Native decoders for the formats Android can't play by itself: tracker modules (libopenmpt),
# FLAC above 24-bit or 192 kHz (libFLAC) and Speex (libogg + libspeex).
#
# The library sources are downloaded at configure time from their official release archives
# and checked against a SHA-256 hash, so nothing third-party is stored in this repository.
# To update one, change its URL and hash below.
#
# Builds on a desktop too (needs a JDK for jni.h), which is handy for testing the decoders.
cmake_minimum_required(VERSION 3.22.1)
project(bapdecoders C CXX)

set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -ffunction-sections -fdata-sections")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -ffunction-sections -fdata-sections")
if(ANDROID AND ANDROID_ABI STREQUAL "arm64-v8a")
    # Every core in the target phone (Exynos 2200: Cortex-X2, A710, A510) is Armv9, which
    # includes all of Armv8.2-A.
    set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -march=armv8.2-a+fp16+dotprod")
    set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -march=armv8.2-a+fp16+dotprod")
endif()

include(FetchContent)
# The FLAC archive contains a test file with a non-ASCII name, which CMake can't unpack
# under the plain "C" locale that build tools often run with.
set(ENV{LC_ALL} C.UTF-8)

FetchContent_Declare(ogg
    URL https://downloads.xiph.org/releases/ogg/libogg-1.3.6.tar.xz
    URL_HASH SHA256=5c8253428e181840cd20d41f3ca16557a9cc04bad4a3d04cce84808677fa1061)
FetchContent_Declare(flac
    URL https://downloads.xiph.org/releases/flac/flac-1.5.0.tar.xz
    URL_HASH SHA256=f2c1c76592a82ffff8413ba3c4a1299b6c7ab06c734dee03fd88630485c2b920)
FetchContent_Declare(speex
    URL https://downloads.xiph.org/releases/speex/speex-1.2.1.tar.gz
    URL_HASH SHA256=4b44d4f2b38a370a2d98a78329fefc56a0cf93d1c1be70029217baae6628feea)
FetchContent_Declare(openmpt
    URL https://lib.openmpt.org/files/libopenmpt/src/libopenmpt-0.8.10%2Brelease.makefile.tar.gz
    URL_HASH SHA256=95073a10d33d0ed4352f41b68edccb9636002d2626f9fd2e00b191fcaabdd876)

# libogg and libFLAC have their own CMake builds; only the libraries are wanted.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(BUILD_TESTING OFF CACHE BOOL "" FORCE)
set(INSTALL_DOCS OFF CACHE BOOL "" FORCE)
set(INSTALL_PKG_CONFIG_MODULE OFF CACHE BOOL "" FORCE)
set(INSTALL_CMAKE_PACKAGE_MODULE OFF CACHE BOOL "" FORCE)
set(BUILD_CXXLIBS OFF CACHE BOOL "" FORCE)
set(BUILD_PROGRAMS OFF CACHE BOOL "" FORCE)
set(BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(BUILD_DOCS OFF CACHE BOOL "" FORCE)
set(INSTALL_MANPAGES OFF CACHE BOOL "" FORCE)
set(INSTALL_PKGCONFIG_MODULES OFF CACHE BOOL "" FORCE)
set(INSTALL_CMAKE_CONFIG_MODULE OFF CACHE BOOL "" FORCE)
set(WITH_OGG OFF CACHE BOOL "" FORCE)
set(ENABLE_MULTITHREADING OFF CACHE BOOL "" FORCE)
FetchContent_MakeAvailable(ogg flac speex openmpt)

# libspeex: the decoder half of the library, floating-point build.
set(SPEEX_DIR ${speex_SOURCE_DIR}/libspeex)
add_library(speex STATIC
    ${SPEEX_DIR}/bits.c ${SPEEX_DIR}/cb_search.c ${SPEEX_DIR}/exc_10_16_table.c
    ${SPEEX_DIR}/exc_10_32_table.c ${SPEEX_DIR}/exc_20_32_table.c ${SPEEX_DIR}/exc_5_256_table.c
    ${SPEEX_DIR}/exc_5_64_table.c ${SPEEX_DIR}/exc_8_128_table.c ${SPEEX_DIR}/filters.c
    ${SPEEX_DIR}/gain_table.c ${SPEEX_DIR}/gain_table_lbr.c ${SPEEX_DIR}/hexc_10_32_table.c
    ${SPEEX_DIR}/hexc_table.c ${SPEEX_DIR}/high_lsp_tables.c ${SPEEX_DIR}/lpc.c ${SPEEX_DIR}/lsp.c
    ${SPEEX_DIR}/lsp_tables_nb.c ${SPEEX_DIR}/ltp.c ${SPEEX_DIR}/modes.c ${SPEEX_DIR}/modes_wb.c
    ${SPEEX_DIR}/nb_celp.c ${SPEEX_DIR}/quant_lsp.c ${SPEEX_DIR}/sb_celp.c ${SPEEX_DIR}/speex.c
    ${SPEEX_DIR}/speex_callbacks.c ${SPEEX_DIR}/speex_header.c ${SPEEX_DIR}/stereo.c
    ${SPEEX_DIR}/vbr.c ${SPEEX_DIR}/vq.c ${SPEEX_DIR}/window.c)
# Normally written by Speex's configure script.
set(SPEEX_GENERATED ${CMAKE_CURRENT_BINARY_DIR}/speex_generated)
file(WRITE ${SPEEX_GENERATED}/speex_config_types.h
    "#ifndef __SPEEX_TYPES_H__\n#define __SPEEX_TYPES_H__\n#include <stdint.h>\n"
    "typedef int16_t spx_int16_t;\ntypedef uint16_t spx_uint16_t;\n"
    "typedef int32_t spx_int32_t;\ntypedef uint32_t spx_uint32_t;\n#endif\n")
target_include_directories(speex PUBLIC ${speex_SOURCE_DIR}/include ${SPEEX_GENERATED})
target_compile_definitions(speex PRIVATE FLOATING_POINT EXPORT=)
target_compile_options(speex PRIVATE -w)

# libopenmpt, with the same source list as its own Makefile. zlib comes with the system.
set(OPENMPT_DIR ${openmpt_SOURCE_DIR})
file(GLOB OPENMPT_SOURCES
    ${OPENMPT_DIR}/src/openmpt/all/*.cpp ${OPENMPT_DIR}/src/openmpt/base/*.cpp
    ${OPENMPT_DIR}/src/openmpt/logging/*.cpp ${OPENMPT_DIR}/src/openmpt/random/*.cpp
    ${OPENMPT_DIR}/common/*.cpp ${OPENMPT_DIR}/src/openmpt/fileformat_base/*.cpp
    ${OPENMPT_DIR}/src/openmpt/soundbase/*.cpp ${OPENMPT_DIR}/src/openmpt/soundfile_data/*.cpp
    ${OPENMPT_DIR}/soundlib/*.cpp ${OPENMPT_DIR}/soundlib/plugins/*.cpp
    ${OPENMPT_DIR}/soundlib/plugins/dmo/*.cpp ${OPENMPT_DIR}/sounddsp/*.cpp
    ${OPENMPT_DIR}/libopenmpt/*.cpp)
add_library(openmpt STATIC ${OPENMPT_SOURCES})
target_include_directories(openmpt PUBLIC ${OPENMPT_DIR} PRIVATE ${OPENMPT_DIR}/src ${OPENMPT_DIR}/common)
target_compile_definitions(openmpt PRIVATE LIBOPENMPT_BUILD MPT_WITH_ZLIB)
target_compile_features(openmpt PRIVATE cxx_std_20)
target_compile_options(openmpt PRIVATE -fexceptions -frtti -w)
target_link_libraries(openmpt PRIVATE z)

add_library(bapdecoders SHARED
    jni_bridge.cpp module_decoder.cpp flac_decoder.cpp speex_decoder.cpp)
target_compile_features(bapdecoders PRIVATE cxx_std_20)
target_compile_options(bapdecoders PRIVATE -Wall -Wextra -fvisibility=hidden)
target_link_libraries(bapdecoders PRIVATE openmpt FLAC ogg speex)
# Keep only what the decoders use, and export only the JNI functions.
target_link_options(bapdecoders PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
if(ANDROID)
    target_link_options(bapdecoders PRIVATE -Wl,-z,max-page-size=16384)
else()
    find_package(JNI REQUIRED)
    target_include_directories(bapdecoders PRIVATE ${JNI_INCLUDE_DIRS})
endif()
