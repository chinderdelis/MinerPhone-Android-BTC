cmake_minimum_required(VERSION 3.22.1)

project(minerphone_native_tests LANGUAGES CXX)

add_executable(sha256_test
    sha256_test.cpp
    ../../main/cpp/sha256.cpp
)

target_include_directories(sha256_test PRIVATE ../../main/cpp)
target_compile_features(sha256_test PRIVATE cxx_std_17)
target_compile_options(sha256_test PRIVATE -O2 -Wall -Wextra -Werror)

add_executable(bitcoin_header_test
    bitcoin_header_test.cpp
    ../../main/cpp/bitcoin_header.cpp
    ../../main/cpp/sha256.cpp
    ../../main/cpp/sha256_scan.cpp
)

target_include_directories(bitcoin_header_test PRIVATE ../../main/cpp)
target_compile_features(bitcoin_header_test PRIVATE cxx_std_17)
target_compile_options(bitcoin_header_test PRIVATE -O2 -Wall -Wextra -Werror)

add_executable(mining_test
    mining_test.cpp
    ../../main/cpp/bitcoin_header.cpp
    ../../main/cpp/mining.cpp
    ../../main/cpp/sha256.cpp
    ../../main/cpp/sha256_scan.cpp
)

target_include_directories(mining_test PRIVATE ../../main/cpp)
target_compile_features(mining_test PRIVATE cxx_std_17)
target_compile_options(mining_test PRIVATE -O2 -Wall -Wextra -Werror)

add_executable(scan_test
    scan_test.cpp
    ../../main/cpp/bitcoin_header.cpp
    ../../main/cpp/sha256.cpp
    ../../main/cpp/sha256_scan.cpp
)

target_include_directories(scan_test PRIVATE ../../main/cpp)
target_compile_features(scan_test PRIVATE cxx_std_17)
target_compile_options(scan_test PRIVATE -O2 -Wall -Wextra -Werror)

if(ANDROID AND ANDROID_ABI STREQUAL "armeabi-v7a")
    foreach(name scan_test mining_test bitcoin_header_test)
        target_sources(${name} PRIVATE ../../main/cpp/sha256_ce32.cpp)
        if(NOT name STREQUAL "scan_test" AND NOT name STREQUAL "mining_test")
            target_sources(${name} PRIVATE ../../main/cpp/sha256_scan.cpp)
        endif()
    endforeach()
    set_source_files_properties(../../main/cpp/sha256_ce32.cpp PROPERTIES
        COMPILE_OPTIONS "-march=armv8-a;-mfpu=crypto-neon-fp-armv8")
endif()

add_executable(winners_test
    winners_test.cpp
    ../../main/cpp/bitcoin_header.cpp
    ../../main/cpp/mining.cpp
    ../../main/cpp/sha256.cpp
    ../../main/cpp/sha256_scan.cpp
)

target_include_directories(winners_test PRIVATE ../../main/cpp)
target_compile_features(winners_test PRIVATE cxx_std_17)
target_compile_options(winners_test PRIVATE -O3 -Wall -Wextra -Werror)
if(ANDROID AND ANDROID_ABI STREQUAL "armeabi-v7a")
    target_sources(winners_test PRIVATE ../../main/cpp/sha256_ce32.cpp)
elseif(ANDROID AND ANDROID_ABI STREQUAL "arm64-v8a")
    foreach(name sha256_test bitcoin_header_test mining_test winners_test scan_test)
        target_compile_options(${name} PRIVATE -march=armv8-a+crypto)
    endforeach()
endif()

enable_testing()
add_test(NAME winner_set COMMAND winners_test)
add_test(NAME scan_vectors COMMAND scan_test)
add_test(NAME sha256_vectors COMMAND sha256_test)
add_test(NAME bitcoin_header_vectors COMMAND bitcoin_header_test)
add_test(NAME mining_vectors COMMAND mining_test)
