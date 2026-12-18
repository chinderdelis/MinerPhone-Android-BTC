#pragma once

#include <array>
#include <cstdint>

#include "bitcoin_header.hpp"
#include "sha256.hpp"

namespace minerphone {

struct GpuMineResult {
    bool found = false;
    std::uint32_t nonce = 0;
    std::uint64_t hashes = 0;
};

bool gpuAvailable();

bool gpuHash(
    const BitcoinHeader& header,
    std::uint32_t nonce,
    Digest256& digest
);

GpuMineResult gpuMineRange(
    const BitcoinHeader& header,
    std::uint32_t startNonce,
    std::uint32_t step,
    std::uint64_t iterations,
    const std::array<std::uint8_t, 32>& target
);

}  // namespace minerphone
