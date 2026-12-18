#pragma once

#include <array>
#include <cstdint>

#include "sha256.hpp"
#include "sha256_scan.hpp"

namespace minerphone {

using BitcoinHeader = std::array<std::uint8_t, 80>;

struct HeaderPairResult {
    std::uint32_t mask = 0;
    std::array<Digest256, 2> digests{};
};

struct HeaderTripleResult {
    std::uint32_t mask = 0;
    std::array<Digest256, 3> digests{};
};

class BitcoinHeaderHasher {
public:
    explicit BitcoinHeaderHasher(const BitcoinHeader& header);

    Digest256 hash(std::uint32_t nonce) const;
    std::array<Digest256, 2> hashPair(
        std::uint32_t nonce0,
        std::uint32_t nonce1
    ) const;
    ScanJob scanJob(std::uint16_t prefilterTop) const {
        return {midstate_.words, baked_, tailWords_, prefilterTop};
    }

    HeaderPairResult minePair(
        std::uint32_t nonce0,
        std::uint32_t nonce1,
        std::uint16_t prefilterTop
    ) const;
    HeaderTripleResult mineTriple(
        std::uint32_t nonce0,
        std::uint32_t nonce1,
        std::uint32_t nonce2,
        std::uint16_t prefilterTop
    ) const;
    std::array<Digest256, 3> hashTriple(
        std::uint32_t nonce0,
        std::uint32_t nonce1,
        std::uint32_t nonce2
    ) const;

private:
    Sha256State midstate_;
    std::array<std::uint8_t, 16> tail_{};
    std::array<std::uint32_t, 3> tailWords_{};
    alignas(16) std::array<std::uint32_t, 8> baked_{};
};

void setHeaderNonce(BitcoinHeader& header, std::uint32_t nonce);
std::uint32_t getHeaderNonce(const BitcoinHeader& header);

}  // namespace minerphone
