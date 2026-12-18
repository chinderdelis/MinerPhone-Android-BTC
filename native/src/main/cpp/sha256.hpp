#pragma once

#include <array>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace minerphone {

using Digest256 = std::array<std::uint8_t, 32>;

struct Sha256State {
    std::array<std::uint32_t, 8> words{};
    alignas(16) std::array<std::uint8_t, 64> buffer{};
    std::size_t buffered = 0;
    std::uint64_t totalBytes = 0;
};

Sha256State sha256Init();
void sha256Update(Sha256State& state, const std::uint8_t* data, std::size_t size);
Digest256 sha256Finish(Sha256State state);
Digest256 sha256DigestFromState(const std::array<std::uint32_t, 8>& state);

void sha256Compress(
    std::array<std::uint32_t, 8>& state,
    const std::uint8_t* block
);

void sha256Compress2(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::uint8_t* block0,
    const std::uint8_t* block1
);

std::array<std::uint32_t, 8> sha256BakeFirst3(
    const std::array<std::uint32_t, 8>& midstate,
    std::uint32_t word0,
    std::uint32_t word1,
    std::uint32_t word2
);

void sha256Compress2FromRound3(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::array<std::uint32_t, 8>& midstate,
    const std::array<std::uint32_t, 8>& baked,
    const std::uint8_t* block0,
    const std::uint8_t* block1
);

void sha256Compress2FromRound3Words(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::array<std::uint32_t, 8>& midstate,
    const std::array<std::uint32_t, 8>& baked,
    const std::uint32_t* words0,
    const std::uint32_t* words1
);

void sha256Compress2FromRound3SharedWords(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::array<std::uint32_t, 8>& midstate,
    const std::array<std::uint32_t, 8>& baked,
    const std::uint32_t* words0,
    std::uint32_t nonce1
);

std::uint32_t sha256Compress2Prefilter(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::uint8_t* block0,
    const std::uint8_t* block1,
    std::uint16_t prefilterTop,
    Digest256& digest0,
    Digest256& digest1
);

std::uint32_t sha256Compress2PrefilterWords(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::uint32_t* words0,
    const std::uint32_t* words1,
    std::uint16_t prefilterTop,
    Digest256& digest0,
    Digest256& digest1
);

std::uint32_t sha256Compress2PrefilterSharedWords(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::uint32_t* words0,
    const std::uint32_t* words1,
    std::uint16_t prefilterTop,
    Digest256& digest0,
    Digest256& digest1
);

std::uint32_t sha256MinePair(
    const std::array<std::uint32_t, 8>& midstate,
    const std::array<std::uint32_t, 8>& baked,
    const std::array<std::uint32_t, 3>& tailWords,
    std::uint32_t nonce0,
    std::uint32_t nonce1,
    std::uint16_t prefilterTop,
    Digest256& digest0,
    Digest256& digest1
);

std::uint32_t sha256MineTriple(
    const std::array<std::uint32_t, 8>& midstate,
    const std::array<std::uint32_t, 8>& baked,
    const std::array<std::uint32_t, 3>& tailWords,
    std::uint32_t nonce0,
    std::uint32_t nonce1,
    std::uint32_t nonce2,
    std::uint16_t prefilterTop,
    Digest256& digest0,
    Digest256& digest1,
    Digest256& digest2
);

bool sha256Armv8Available();

Digest256 sha256(const std::uint8_t* data, std::size_t size);
Digest256 sha256d(const std::uint8_t* data, std::size_t size);

inline Digest256 sha256(const std::vector<std::uint8_t>& data) {
    return sha256(data.data(), data.size());
}

inline Digest256 sha256d(const std::vector<std::uint8_t>& data) {
    return sha256d(data.data(), data.size());
}

}  // namespace minerphone
