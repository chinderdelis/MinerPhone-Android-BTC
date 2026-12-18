cmake_minimum_required(VERSION 3.22.1)

project(minerphone_original LANGUAGES CXX)

add_library(minerphone_original SHARED
    bitcoin_header.cpp
    gpu_miner.cpp
    mining.cpp
    native.cpp
    sha256.cpp
    sha256_scan.cpp
)

target_link_libraries(minerphone_original PRIVATE log EGL GLESv3)

target_compile_features(minerphone_original PRIVATE cxx_std_17)
target_compile_options(minerphone_original PRIVATE -O3 -Wall -Wextra)

option(MINERPHONE_ENABLE_LTO "Enable link-time optimization" ON)
if(MINERPHONE_ENABLE_LTO)
    target_compile_options(minerphone_original PRIVATE -flto)
    target_link_options(minerphone_original PRIVATE -flto)
endif()

if(ANDROID_ABI STREQUAL "armeabi-v7a")
    target_sources(minerphone_original PRIVATE sha256_ce32.cpp)
    set_source_files_properties(sha256_ce32.cpp PROPERTIES COMPILE_OPTIONS
        "-march=armv8-a;-mfpu=crypto-neon-fp-armv8;-fno-lto")
endif()

if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_compile_options(minerphone_original PRIVATE -march=armv8-a+crypto)
endif()
