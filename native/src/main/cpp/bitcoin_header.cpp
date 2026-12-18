#include "bitcoin_header.hpp"

#include <algorithm>
#include <array>
#include <cstdint>

namespace minerphone {
namespace {

std::uint32_t readWordBE(const std::uint8_t* bytes) {
    return (static_cast<std::uint32_t>(bytes[0]) << 24U) |
           (static_cast<std::uint32_t>(bytes[1]) << 16U) |
           (static_cast<std::uint32_t>(bytes[2]) << 8U) |
           static_cast<std::uint32_t>(bytes[3]);
}

}  // namespace

BitcoinHeaderHasher::BitcoinHeaderHasher(const BitcoinHeader& header) {
    midstate_ = sha256Init();
    sha256Update(midstate_, header.data(), 64U);
    std::copy(header.begin() + 64, header.end(), tail_.begin());
    tailWords_ = {
        readWordBE(tail_.data()),
        readWordBE(tail_.data() + 4),
        readWordBE(tail_.data() + 8),
    };
    baked_ = sha256BakeFirst3(
        midstate_.words,
        tailWords_[0],
        tailWords_[1],
        tailWords_[2]
    );
}

Digest256 BitcoinHeaderHasher::hash(std::uint32_t nonce) const {
    std::array<std::uint8_t, 16> tail = tail_;
    tail[12] = static_cast<std::uint8_t>(nonce & 0xffU);
    tail[13] = static_cast<std::uint8_t>((nonce >> 8U) & 0xffU);
    tail[14] = static_cast<std::uint8_t>((nonce >> 16U) & 0xffU);
    tail[15] = static_cast<std::uint8_t>((nonce >> 24U) & 0xffU);

    Sha256State state = midstate_;
    sha256Update(state, tail.data(), tail.size());
    const Digest256 first = sha256Finish(state);
    return sha256(first.data(), first.size());
}

std::array<Digest256, 2> BitcoinHeaderHasher::hashPair(
    std::uint32_t nonce0,
    std::uint32_t nonce1
) const {
    return minePair(nonce0, nonce1, 0xffffU).digests;
}

HeaderPairResult BitcoinHeaderHasher::minePair(
    std::uint32_t nonce0,
    std::uint32_t nonce1,
    std::uint16_t prefilterTop
) const {
    HeaderPairResult result;
    result.mask = sha256MinePair(
        midstate_.words,
        baked_,
        tailWords_,
        nonce0,
        nonce1,
        prefilterTop,
        result.digests[0],
        result.digests[1]
    );
    return result;
}

HeaderTripleResult BitcoinHeaderHasher::mineTriple(
    std::uint32_t nonce0,
    std::uint32_t nonce1,
    std::uint32_t nonce2,
    std::uint16_t prefilterTop
) const {
    HeaderTripleResult result;
    result.mask = sha256MineTriple(
        midstate_.words,
        baked_,
        tailWords_,
        nonce0,
        nonce1,
        nonce2,
        prefilterTop,
        result.digests[0],
        result.digests[1],
        result.digests[2]
    );
    return result;
}

std::array<Digest256, 3> BitcoinHeaderHasher::hashTriple(
    std::uint32_t nonce0,
    std::uint32_t nonce1,
    std::uint32_t nonce2
) const {
    return mineTriple(nonce0, nonce1, nonce2, 0xffffU).digests;
}

void setHeaderNonce(BitcoinHeader& header, std::uint32_t nonce) {
    header[76] = static_cast<std::uint8_t>(nonce & 0xffU);
    header[77] = static_cast<std::uint8_t>((nonce >> 8U) & 0xffU);
    header[78] = static_cast<std::uint8_t>((nonce >> 16U) & 0xffU);
    header[79] = static_cast<std::uint8_t>((nonce >> 24U) & 0xffU);
}

std::uint32_t getHeaderNonce(const BitcoinHeader& header) {
    return static_cast<std::uint32_t>(header[76]) |
           (static_cast<std::uint32_t>(header[77]) << 8U) |
           (static_cast<std::uint32_t>(header[78]) << 16U) |
           (static_cast<std::uint32_t>(header[79]) << 24U);
}

}  // namespace minerphone
