#pragma once

#include <array>
#include <cstdint>

namespace minerphone {

// Job constants shared by every nonce. `baked` holds the working variables after
// the first three rounds of the second header block.
struct ScanJob {
    std::array<std::uint32_t, 8> midstate;
    std::array<std::uint32_t, 8> baked;
    std::array<std::uint32_t, 3> tail;
    std::uint16_t prefilterTop;
};

// A scanner tests `width` nonces (nonce, nonce + step, ...) and returns one bit
// per nonce whose hash may meet the target. It never drops a winning nonce.
using ScanFunction = std::uint32_t (*)(
    const ScanJob& job,
    std::uint32_t nonce,
    std::uint32_t step
);

std::uint32_t scanScalar(const ScanJob& job, std::uint32_t nonce, std::uint32_t step);
std::uint32_t scanLanes4(const ScanJob& job, std::uint32_t nonce, std::uint32_t step);

#if defined(__arm__)
bool sha256Ce32Available();
std::uint32_t scanCe32(const ScanJob& job, std::uint32_t nonce, std::uint32_t step);
#endif

struct Scanner {
    ScanFunction scan;
    std::uint32_t width;
    const char* name;
};

// Picks the fastest scanner that reproduces the reference hash on this CPU.
const Scanner& bestScanner();

}  // namespace minerphone
