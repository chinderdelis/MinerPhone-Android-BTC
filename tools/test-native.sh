#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

cmake_bin="${CMAKE_BIN:-}"
if [[ -z "$cmake_bin" ]]; then
    if command -v cmake >/dev/null 2>&1; then
        cmake_bin="$(command -v cmake)"
    else
        sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"
        cmake_bin="$sdk/cmake/3.22.1/bin/cmake"
    fi
fi

ctest_bin="$(dirname "$cmake_bin")/ctest"
build_dir="$root/build/native-tests"

"$cmake_bin" -S "$root/native/src/test/cpp" -B "$build_dir" -DCMAKE_BUILD_TYPE=Release
"$cmake_bin" --build "$build_dir" --parallel
"$ctest_bin" --test-dir "$build_dir" --output-on-failure
