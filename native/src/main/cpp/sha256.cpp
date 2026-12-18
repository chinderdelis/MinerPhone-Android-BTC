#include "sha256.hpp"

#include <array>
#include <cstddef>
#include <cstdint>
#include <cstring>

#if defined(__aarch64__) && defined(__ARM_FEATURE_SHA2)
#define MINERPHONE_ARM_SHA2 1
#include <arm_neon.h>
#include <asm/hwcap.h>
#include <sys/auxv.h>
#else
#define MINERPHONE_ARM_SHA2 0
#endif

namespace minerphone {
namespace {

constexpr std::array<std::uint32_t, 64> kRoundConstants = {
    0x428a2f98U, 0x71374491U, 0xb5c0fbcfU, 0xe9b5dba5U,
    0x3956c25bU, 0x59f111f1U, 0x923f82a4U, 0xab1c5ed5U,
    0xd807aa98U, 0x12835b01U, 0x243185beU, 0x550c7dc3U,
    0x72be5d74U, 0x80deb1feU, 0x9bdc06a7U, 0xc19bf174U,
    0xe49b69c1U, 0xefbe4786U, 0x0fc19dc6U, 0x240ca1ccU,
    0x2de92c6fU, 0x4a7484aaU, 0x5cb0a9dcU, 0x76f988daU,
    0x983e5152U, 0xa831c66dU, 0xb00327c8U, 0xbf597fc7U,
    0xc6e00bf3U, 0xd5a79147U, 0x06ca6351U, 0x14292967U,
    0x27b70a85U, 0x2e1b2138U, 0x4d2c6dfcU, 0x53380d13U,
    0x650a7354U, 0x766a0abbU, 0x81c2c92eU, 0x92722c85U,
    0xa2bfe8a1U, 0xa81a664bU, 0xc24b8b70U, 0xc76c51a3U,
    0xd192e819U, 0xd6990624U, 0xf40e3585U, 0x106aa070U,
    0x19a4c116U, 0x1e376c08U, 0x2748774cU, 0x34b0bcb5U,
    0x391c0cb3U, 0x4ed8aa4aU, 0x5b9cca4fU, 0x682e6ff3U,
    0x748f82eeU, 0x78a5636fU, 0x84c87814U, 0x8cc70208U,
    0x90befffaU, 0xa4506cebU, 0xbef9a3f7U, 0xc67178f2U,
};

constexpr std::array<std::uint32_t, 8> kInitialState = {
    0x6a09e667U, 0xbb67ae85U, 0x3c6ef372U, 0xa54ff53aU,
    0x510e527fU, 0x9b05688cU, 0x1f83d9abU, 0x5be0cd19U,
};

inline std::uint32_t rotateRight(std::uint32_t value, unsigned bits) {
    return (value >> bits) | (value << (32U - bits));
}

inline std::uint32_t swapBytes(std::uint32_t value) {
    return (value >> 24U) |
           ((value >> 8U) & 0x0000ff00U) |
           ((value << 8U) & 0x00ff0000U) |
           (value << 24U);
}

inline void roundScalar(
    std::uint32_t& a,
    std::uint32_t& b,
    std::uint32_t& c,
    std::uint32_t& d,
    std::uint32_t& e,
    std::uint32_t& f,
    std::uint32_t& g,
    std::uint32_t& h,
    std::uint32_t wordPlusK
) {
    const std::uint32_t sum1 = rotateRight(e, 6) ^
                               rotateRight(e, 11) ^
                               rotateRight(e, 25);
    const std::uint32_t choose = (e & f) ^ (~e & g);
    const std::uint32_t temp1 = h + sum1 + choose + wordPlusK;
    const std::uint32_t sum0 = rotateRight(a, 2) ^
                               rotateRight(a, 13) ^
                               rotateRight(a, 22);
    const std::uint32_t majority = (a & b) ^ (a & c) ^ (b & c);
    const std::uint32_t temp2 = sum0 + majority;

    h = g;
    g = f;
    f = e;
    e = d + temp1;
    d = c;
    c = b;
    b = a;
    a = temp1 + temp2;
}

inline void storeDigest(
    const std::array<std::uint32_t, 8>& state,
    Digest256& digest
) {
    for (std::size_t i = 0; i < state.size(); ++i) {
        digest[i * 4] = static_cast<std::uint8_t>((state[i] >> 24U) & 0xffU);
        digest[i * 4 + 1] = static_cast<std::uint8_t>((state[i] >> 16U) & 0xffU);
        digest[i * 4 + 2] = static_cast<std::uint8_t>((state[i] >> 8U) & 0xffU);
        digest[i * 4 + 3] = static_cast<std::uint8_t>(state[i] & 0xffU);
    }
}

std::uint32_t prefilterMask(
    const Digest256& digest0,
    const Digest256& digest1,
    std::uint16_t prefilterTop
) {
    const std::uint16_t top0 = static_cast<std::uint16_t>(
        (static_cast<std::uint16_t>(digest0[31]) << 8U) | digest0[30]
    );
    const std::uint16_t top1 = static_cast<std::uint16_t>(
        (static_cast<std::uint16_t>(digest1[31]) << 8U) | digest1[30]
    );

    std::uint32_t mask = 0;
    if (top0 <= prefilterTop) {
        mask |= 1U;
    }
    if (top1 <= prefilterTop) {
        mask |= 2U;
    }
    return mask;
}

void loadBlockWords(const std::uint8_t* block, std::uint32_t* words) {
    for (std::size_t i = 0; i < 16; ++i) {
        const std::size_t offset = i * 4;
        words[i] = (static_cast<std::uint32_t>(block[offset]) << 24U) |
                   (static_cast<std::uint32_t>(block[offset + 1]) << 16U) |
                   (static_cast<std::uint32_t>(block[offset + 2]) << 8U) |
                   static_cast<std::uint32_t>(block[offset + 3]);
    }
}

void compressPortableWords(
    std::array<std::uint32_t, 8>& state,
    const std::uint32_t* words
) {
    std::uint32_t schedule[64]{};
    for (std::size_t i = 0; i < 16; ++i) {
        schedule[i] = words[i];
    }
    for (std::size_t i = 16; i < 64; ++i) {
        const std::uint32_t s0 = rotateRight(schedule[i - 15], 7) ^
                                 rotateRight(schedule[i - 15], 18) ^
                                 (schedule[i - 15] >> 3U);
        const std::uint32_t s1 = rotateRight(schedule[i - 2], 17) ^
                                 rotateRight(schedule[i - 2], 19) ^
                                 (schedule[i - 2] >> 10U);
        schedule[i] = schedule[i - 16] + s0 + schedule[i - 7] + s1;
    }
    for (std::size_t i = 0; i < 64; ++i) {
        schedule[i] += kRoundConstants[i];
    }

    std::uint32_t a = state[0];
    std::uint32_t b = state[1];
    std::uint32_t c = state[2];
    std::uint32_t d = state[3];
    std::uint32_t e = state[4];
    std::uint32_t f = state[5];
    std::uint32_t g = state[6];
    std::uint32_t h = state[7];

    for (std::size_t i = 0; i < 64; ++i) {
        const std::uint32_t sum1 = rotateRight(e, 6) ^
                                   rotateRight(e, 11) ^
                                   rotateRight(e, 25);
        const std::uint32_t choose = (e & f) ^ (~e & g);
        const std::uint32_t temp1 = h + sum1 + choose + schedule[i];
        const std::uint32_t sum0 = rotateRight(a, 2) ^
                                   rotateRight(a, 13) ^
                                   rotateRight(a, 22);
        const std::uint32_t majority = (a & b) ^ (a & c) ^ (b & c);
        const std::uint32_t temp2 = sum0 + majority;

        h = g;
        g = f;
        f = e;
        e = d + temp1;
        d = c;
        c = b;
        b = a;
        a = temp1 + temp2;
    }

    state[0] += a;
    state[1] += b;
    state[2] += c;
    state[3] += d;
    state[4] += e;
    state[5] += f;
    state[6] += g;
    state[7] += h;
}

void compressPortable(
    std::array<std::uint32_t, 8>& state,
    const std::uint8_t* block
) {
    std::uint32_t words[16]{};
    loadBlockWords(block, words);
    compressPortableWords(state, words);
}

#if MINERPHONE_ARM_SHA2
inline uint32x4_t loadBigEndianWords(const std::uint8_t* block) {
    return vreinterpretq_u32_u8(vrev32q_u8(vld1q_u8(block)));
}

inline uint32x4_t nextSchedule(
    uint32x4_t& w0,
    uint32x4_t& w1,
    uint32x4_t& w2,
    uint32x4_t& w3
) {
    const uint32x4_t next = vsha256su1q_u32(
        vsha256su0q_u32(w0, w1),
        w2,
        w3
    );
    w0 = w1;
    w1 = w2;
    w2 = w3;
    w3 = next;
    return next;
}

inline void shiftSchedule(
    uint32x4_t& w0,
    uint32x4_t& w1,
    uint32x4_t& w2,
    uint32x4_t& w3
) {
    w0 = w1;
    w1 = w2;
    w2 = w3;
}

void compressArmv8(std::array<std::uint32_t, 8>& state, const std::uint8_t* block) {
    uint32x4_t w0 = loadBigEndianWords(block);
    uint32x4_t w1 = loadBigEndianWords(block + 16);
    uint32x4_t w2 = loadBigEndianWords(block + 32);
    uint32x4_t w3 = loadBigEndianWords(block + 48);

    uint32x4_t abcd = vld1q_u32(state.data());
    uint32x4_t efgh = vld1q_u32(state.data() + 4);
    const uint32x4_t savedAbcd = abcd;
    const uint32x4_t savedEfgh = efgh;

    for (std::size_t i = 0; i < 64; i += 4) {
        const uint32x4_t round = vaddq_u32(
            w0,
            vld1q_u32(kRoundConstants.data() + i)
        );
        const uint32x4_t previousAbcd = abcd;
        const uint32x4_t nextAbcd = vsha256hq_u32(abcd, efgh, round);
        efgh = vsha256h2q_u32(efgh, previousAbcd, round);
        abcd = nextAbcd;

        if (i <= 44) {
            nextSchedule(w0, w1, w2, w3);
        } else if (i < 60) {
            shiftSchedule(w0, w1, w2, w3);
        }
    }

    vst1q_u32(state.data(), vaddq_u32(abcd, savedAbcd));
    vst1q_u32(state.data() + 4, vaddq_u32(efgh, savedEfgh));
}

void compress2Armv8(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::uint8_t* block0,
    const std::uint8_t* block1
) {
    uint32x4_t w00 = loadBigEndianWords(block0);
    uint32x4_t w01 = loadBigEndianWords(block0 + 16);
    uint32x4_t w02 = loadBigEndianWords(block0 + 32);
    uint32x4_t w03 = loadBigEndianWords(block0 + 48);
    uint32x4_t w10 = loadBigEndianWords(block1);
    uint32x4_t w11 = loadBigEndianWords(block1 + 16);
    uint32x4_t w12 = loadBigEndianWords(block1 + 32);
    uint32x4_t w13 = loadBigEndianWords(block1 + 48);

    uint32x4_t abcd0 = vld1q_u32(state0.data());
    uint32x4_t efgh0 = vld1q_u32(state0.data() + 4);
    uint32x4_t abcd1 = vld1q_u32(state1.data());
    uint32x4_t efgh1 = vld1q_u32(state1.data() + 4);
    const uint32x4_t savedAbcd0 = abcd0;
    const uint32x4_t savedEfgh0 = efgh0;
    const uint32x4_t savedAbcd1 = abcd1;
    const uint32x4_t savedEfgh1 = efgh1;

    for (std::size_t i = 0; i < 64; i += 4) {
        const uint32x4_t k = vld1q_u32(kRoundConstants.data() + i);
        const uint32x4_t round0 = vaddq_u32(w00, k);
        const uint32x4_t round1 = vaddq_u32(w10, k);
        const uint32x4_t previousAbcd0 = abcd0;
        const uint32x4_t previousAbcd1 = abcd1;
        const uint32x4_t nextAbcd0 = vsha256hq_u32(abcd0, efgh0, round0);
        const uint32x4_t nextAbcd1 = vsha256hq_u32(abcd1, efgh1, round1);
        efgh0 = vsha256h2q_u32(efgh0, previousAbcd0, round0);
        efgh1 = vsha256h2q_u32(efgh1, previousAbcd1, round1);
        abcd0 = nextAbcd0;
        abcd1 = nextAbcd1;

        if (i <= 44) {
            const uint32x4_t scheduleNext0 = vsha256su1q_u32(
                vsha256su0q_u32(w00, w01), w02, w03);
            const uint32x4_t scheduleNext1 = vsha256su1q_u32(
                vsha256su0q_u32(w10, w11), w12, w13);
            w00 = w01;
            w01 = w02;
            w02 = w03;
            w03 = scheduleNext0;
            w10 = w11;
            w11 = w12;
            w12 = w13;
            w13 = scheduleNext1;
        } else if (i < 60) {
            shiftSchedule(w00, w01, w02, w03);
            shiftSchedule(w10, w11, w12, w13);
        }
    }

    vst1q_u32(state0.data(), vaddq_u32(abcd0, savedAbcd0));
    vst1q_u32(state0.data() + 4, vaddq_u32(efgh0, savedEfgh0));
    vst1q_u32(state1.data(), vaddq_u32(abcd1, savedAbcd1));
    vst1q_u32(state1.data() + 4, vaddq_u32(efgh1, savedEfgh1));
}

void compress2FromRound3Armv8Vectors(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::array<std::uint32_t, 8>& midstate,
    const std::array<std::uint32_t, 8>& baked,
    uint32x4_t w00,
    uint32x4_t w01,
    uint32x4_t w02,
    uint32x4_t w03,
    uint32x4_t w10,
    uint32x4_t w11,
    uint32x4_t w12,
    uint32x4_t w13
) {
    std::uint32_t a0 = baked[0];
    std::uint32_t b0 = baked[1];
    std::uint32_t c0 = baked[2];
    std::uint32_t d0 = baked[3];
    std::uint32_t e0 = baked[4];
    std::uint32_t f0 = baked[5];
    std::uint32_t g0 = baked[6];
    std::uint32_t h0 = baked[7];
    std::uint32_t a1 = baked[0];
    std::uint32_t b1 = baked[1];
    std::uint32_t c1 = baked[2];
    std::uint32_t d1 = baked[3];
    std::uint32_t e1 = baked[4];
    std::uint32_t f1 = baked[5];
    std::uint32_t g1 = baked[6];
    std::uint32_t h1 = baked[7];

    roundScalar(
        a0, b0, c0, d0, e0, f0, g0, h0,
        vgetq_lane_u32(w00, 3) + kRoundConstants[3]
    );
    roundScalar(
        a1, b1, c1, d1, e1, f1, g1, h1,
        vgetq_lane_u32(w10, 3) + kRoundConstants[3]
    );

    const uint32x4_t next0 = vsha256su1q_u32(
        vsha256su0q_u32(w00, w01), w02, w03);
    const uint32x4_t next1 = vsha256su1q_u32(
        vsha256su0q_u32(w10, w11), w12, w13);
    w00 = w01;
    w01 = w02;
    w02 = w03;
    w03 = next0;
    w10 = w11;
    w11 = w12;
    w12 = w13;
    w13 = next1;

    alignas(16) const std::array<std::uint32_t, 4> ab0{a0, b0, c0, d0};
    alignas(16) const std::array<std::uint32_t, 4> ef0{e0, f0, g0, h0};
    alignas(16) const std::array<std::uint32_t, 4> ab1{a1, b1, c1, d1};
    alignas(16) const std::array<std::uint32_t, 4> ef1{e1, f1, g1, h1};
    uint32x4_t abcd0 = vld1q_u32(ab0.data());
    uint32x4_t efgh0 = vld1q_u32(ef0.data());
    uint32x4_t abcd1 = vld1q_u32(ab1.data());
    uint32x4_t efgh1 = vld1q_u32(ef1.data());

    const uint32x4_t savedAbcd = vld1q_u32(midstate.data());
    const uint32x4_t savedEfgh = vld1q_u32(midstate.data() + 4);

    for (std::size_t i = 4; i < 64; i += 4) {
        const uint32x4_t k = vld1q_u32(kRoundConstants.data() + i);
        const uint32x4_t round0 = vaddq_u32(w00, k);
        const uint32x4_t round1 = vaddq_u32(w10, k);
        const uint32x4_t previousAbcd0 = abcd0;
        const uint32x4_t previousAbcd1 = abcd1;
        const uint32x4_t nextAbcd0 = vsha256hq_u32(abcd0, efgh0, round0);
        const uint32x4_t nextAbcd1 = vsha256hq_u32(abcd1, efgh1, round1);
        efgh0 = vsha256h2q_u32(efgh0, previousAbcd0, round0);
        efgh1 = vsha256h2q_u32(efgh1, previousAbcd1, round1);
        abcd0 = nextAbcd0;
        abcd1 = nextAbcd1;

        if (i <= 44) {
            const uint32x4_t scheduleNext0 = vsha256su1q_u32(
                vsha256su0q_u32(w00, w01), w02, w03);
            const uint32x4_t scheduleNext1 = vsha256su1q_u32(
                vsha256su0q_u32(w10, w11), w12, w13);
            w00 = w01;
            w01 = w02;
            w02 = w03;
            w03 = scheduleNext0;
            w10 = w11;
            w11 = w12;
            w12 = w13;
            w13 = scheduleNext1;
        } else if (i < 60) {
            shiftSchedule(w00, w01, w02, w03);
            shiftSchedule(w10, w11, w12, w13);
        }
    }

    vst1q_u32(state0.data(), vaddq_u32(abcd0, savedAbcd));
    vst1q_u32(state0.data() + 4, vaddq_u32(efgh0, savedEfgh));
    vst1q_u32(state1.data(), vaddq_u32(abcd1, savedAbcd));
    vst1q_u32(state1.data() + 4, vaddq_u32(efgh1, savedEfgh));
}

void compress2FromRound3Armv8(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::array<std::uint32_t, 8>& midstate,
    const std::array<std::uint32_t, 8>& baked,
    const std::uint8_t* block0,
    const std::uint8_t* block1
) {
    compress2FromRound3Armv8Vectors(
        state0,
        state1,
        midstate,
        baked,
        loadBigEndianWords(block0),
        loadBigEndianWords(block0 + 16),
        loadBigEndianWords(block0 + 32),
        loadBigEndianWords(block0 + 48),
        loadBigEndianWords(block1),
        loadBigEndianWords(block1 + 16),
        loadBigEndianWords(block1 + 32),
        loadBigEndianWords(block1 + 48)
    );
}

void compress2FromRound3Armv8Words(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::array<std::uint32_t, 8>& midstate,
    const std::array<std::uint32_t, 8>& baked,
    const std::uint32_t* words0,
    const std::uint32_t* words1
) {
    compress2FromRound3Armv8Vectors(
        state0,
        state1,
        midstate,
        baked,
        vld1q_u32(words0),
        vld1q_u32(words0 + 4),
        vld1q_u32(words0 + 8),
        vld1q_u32(words0 + 12),
        vld1q_u32(words1),
        vld1q_u32(words1 + 4),
        vld1q_u32(words1 + 8),
        vld1q_u32(words1 + 12)
    );
}

void compress2FromRound3Armv8Shared(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::array<std::uint32_t, 8>& midstate,
    const std::array<std::uint32_t, 8>& baked,
    const std::uint32_t* words0,
    std::uint32_t nonce1
) {
    const uint32x4_t w00 = vld1q_u32(words0);
    const uint32x4_t w01 = vld1q_u32(words0 + 4);
    const uint32x4_t w02 = vld1q_u32(words0 + 8);
    const uint32x4_t w03 = vld1q_u32(words0 + 12);
    const uint32x4_t w10 = vsetq_lane_u32(swapBytes(nonce1), w00, 3);

    compress2FromRound3Armv8Vectors(
        state0,
        state1,
        midstate,
        baked,
        w00,
        w01,
        w02,
        w03,
        w10,
        w01,
        w02,
        w03
    );
}

std::uint32_t compress2PrefilterArmv8Vectors(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    uint32x4_t w00,
    uint32x4_t w01,
    uint32x4_t w02,
    uint32x4_t w03,
    uint32x4_t w10,
    uint32x4_t w11,
    uint32x4_t w12,
    uint32x4_t w13,
    std::uint16_t prefilterTop,
    Digest256& digest0,
    Digest256& digest1
) {
    uint32x4_t abcd0 = vld1q_u32(state0.data());
    uint32x4_t efgh0 = vld1q_u32(state0.data() + 4);
    uint32x4_t abcd1 = vld1q_u32(state1.data());
    uint32x4_t efgh1 = vld1q_u32(state1.data() + 4);

    for (std::size_t i = 0; i < 60; i += 4) {
        const uint32x4_t k = vld1q_u32(kRoundConstants.data() + i);
        const uint32x4_t round0 = vaddq_u32(w00, k);
        const uint32x4_t round1 = vaddq_u32(w10, k);
        const uint32x4_t previousAbcd0 = abcd0;
        const uint32x4_t previousAbcd1 = abcd1;
        const uint32x4_t nextAbcd0 = vsha256hq_u32(abcd0, efgh0, round0);
        const uint32x4_t nextAbcd1 = vsha256hq_u32(abcd1, efgh1, round1);
        efgh0 = vsha256h2q_u32(efgh0, previousAbcd0, round0);
        efgh1 = vsha256h2q_u32(efgh1, previousAbcd1, round1);
        abcd0 = nextAbcd0;
        abcd1 = nextAbcd1;
        if (i <= 44) {
            const uint32x4_t scheduleNext0 = vsha256su1q_u32(
                vsha256su0q_u32(w00, w01), w02, w03);
            const uint32x4_t scheduleNext1 = vsha256su1q_u32(
                vsha256su0q_u32(w10, w11), w12, w13);
            w00 = w01;
            w01 = w02;
            w02 = w03;
            w03 = scheduleNext0;
            w10 = w11;
            w11 = w12;
            w12 = w13;
            w13 = scheduleNext1;
        } else {
            shiftSchedule(w00, w01, w02, w03);
            shiftSchedule(w10, w11, w12, w13);
        }
    }

    alignas(16) std::array<std::uint32_t, 4> ab0{};
    alignas(16) std::array<std::uint32_t, 4> ef0{};
    alignas(16) std::array<std::uint32_t, 4> ab1{};
    alignas(16) std::array<std::uint32_t, 4> ef1{};
    vst1q_u32(ab0.data(), abcd0);
    vst1q_u32(ef0.data(), efgh0);
    vst1q_u32(ab1.data(), abcd1);
    vst1q_u32(ef1.data(), efgh1);

    std::uint32_t a0 = ab0[0];
    std::uint32_t b0 = ab0[1];
    std::uint32_t c0 = ab0[2];
    std::uint32_t d0 = ab0[3];
    std::uint32_t e0 = ef0[0];
    std::uint32_t f0 = ef0[1];
    std::uint32_t g0 = ef0[2];
    std::uint32_t h0 = ef0[3];
    std::uint32_t a1 = ab1[0];
    std::uint32_t b1 = ab1[1];
    std::uint32_t c1 = ab1[2];
    std::uint32_t d1 = ab1[3];
    std::uint32_t e1 = ef1[0];
    std::uint32_t f1 = ef1[1];
    std::uint32_t g1 = ef1[2];
    std::uint32_t h1 = ef1[3];

    const std::uint32_t w600 = vgetq_lane_u32(w00, 0);
    const std::uint32_t w610 = vgetq_lane_u32(w00, 1);
    const std::uint32_t w620 = vgetq_lane_u32(w00, 2);
    const std::uint32_t w630 = vgetq_lane_u32(w00, 3);
    const std::uint32_t w601 = vgetq_lane_u32(w10, 0);
    const std::uint32_t w611 = vgetq_lane_u32(w10, 1);
    const std::uint32_t w621 = vgetq_lane_u32(w10, 2);
    const std::uint32_t w631 = vgetq_lane_u32(w10, 3);

    roundScalar(a0, b0, c0, d0, e0, f0, g0, h0, w600 + kRoundConstants[60]);
    roundScalar(a1, b1, c1, d1, e1, f1, g1, h1, w601 + kRoundConstants[60]);

    const std::uint32_t h70 = e0 + state0[7];
    const std::uint32_t h71 = e1 + state1[7];
    const std::uint16_t top0 = static_cast<std::uint16_t>(
        ((h70 & 0xffU) << 8U) | ((h70 >> 8U) & 0xffU)
    );
    const std::uint16_t top1 = static_cast<std::uint16_t>(
        ((h71 & 0xffU) << 8U) | ((h71 >> 8U) & 0xffU)
    );

    std::uint32_t mask = 0;
    if (top0 <= prefilterTop) {
        mask |= 1U;
    }
    if (top1 <= prefilterTop) {
        mask |= 2U;
    }
    if (mask == 0) {
        return 0;
    }

    if ((mask & 1U) != 0) {
        roundScalar(a0, b0, c0, d0, e0, f0, g0, h0, w610 + kRoundConstants[61]);
        roundScalar(a0, b0, c0, d0, e0, f0, g0, h0, w620 + kRoundConstants[62]);
        roundScalar(a0, b0, c0, d0, e0, f0, g0, h0, w630 + kRoundConstants[63]);
        state0[0] += a0;
        state0[1] += b0;
        state0[2] += c0;
        state0[3] += d0;
        state0[4] += e0;
        state0[5] += f0;
        state0[6] += g0;
        state0[7] += h0;
        storeDigest(state0, digest0);
    }

    if ((mask & 2U) != 0) {
        roundScalar(a1, b1, c1, d1, e1, f1, g1, h1, w611 + kRoundConstants[61]);
        roundScalar(a1, b1, c1, d1, e1, f1, g1, h1, w621 + kRoundConstants[62]);
        roundScalar(a1, b1, c1, d1, e1, f1, g1, h1, w631 + kRoundConstants[63]);
        state1[0] += a1;
        state1[1] += b1;
        state1[2] += c1;
        state1[3] += d1;
        state1[4] += e1;
        state1[5] += f1;
        state1[6] += g1;
        state1[7] += h1;
        storeDigest(state1, digest1);
    }

    return mask;
}

std::uint32_t compress2PrefilterArmv8(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::uint8_t* block0,
    const std::uint8_t* block1,
    std::uint16_t prefilterTop,
    Digest256& digest0,
    Digest256& digest1
) {
    return compress2PrefilterArmv8Vectors(
        state0,
        state1,
        loadBigEndianWords(block0),
        loadBigEndianWords(block0 + 16),
        loadBigEndianWords(block0 + 32),
        loadBigEndianWords(block0 + 48),
        loadBigEndianWords(block1),
        loadBigEndianWords(block1 + 16),
        loadBigEndianWords(block1 + 32),
        loadBigEndianWords(block1 + 48),
        prefilterTop,
        digest0,
        digest1
    );
}

std::uint32_t compress2PrefilterArmv8Words(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::uint32_t* words0,
    const std::uint32_t* words1,
    std::uint16_t prefilterTop,
    Digest256& digest0,
    Digest256& digest1
) {
    return compress2PrefilterArmv8Vectors(
        state0,
        state1,
        vld1q_u32(words0),
        vld1q_u32(words0 + 4),
        vld1q_u32(words0 + 8),
        vld1q_u32(words0 + 12),
        vld1q_u32(words1),
        vld1q_u32(words1 + 4),
        vld1q_u32(words1 + 8),
        vld1q_u32(words1 + 12),
        prefilterTop,
        digest0,
        digest1
    );
}

std::uint32_t compress2PrefilterArmv8Shared(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::uint32_t* words0,
    const std::uint32_t* words1,
    std::uint16_t prefilterTop,
    Digest256& digest0,
    Digest256& digest1
) {
    uint32x4_t w01 = vdupq_n_u32(0);
    w01 = vsetq_lane_u32(0x80000000U, w01, 0);
    const uint32x4_t w02 = vdupq_n_u32(0);
    uint32x4_t w03 = vdupq_n_u32(0);
    w03 = vsetq_lane_u32(256U, w03, 3);

    return compress2PrefilterArmv8Vectors(
        state0,
        state1,
        vld1q_u32(words0),
        w01,
        w02,
        w03,
        vld1q_u32(words1),
        w01,
        w02,
        w03,
        prefilterTop,
        digest0,
        digest1
    );
}

std::uint32_t minePairArmv8(
    const std::array<std::uint32_t, 8>& midstate,
    const std::array<std::uint32_t, 8>& baked,
    std::uint32_t tail0,
    std::uint32_t tail1,
    std::uint32_t tail2,
    std::uint32_t nonce0,
    std::uint32_t nonce1,
    std::uint16_t prefilterTop,
    Digest256& digest0,
    Digest256& digest1
) {
    const std::uint32_t word0 = swapBytes(nonce0);
    const std::uint32_t word1 = swapBytes(nonce1);

    std::uint32_t a0 = baked[0];
    std::uint32_t b0 = baked[1];
    std::uint32_t c0 = baked[2];
    std::uint32_t d0 = baked[3];
    std::uint32_t e0 = baked[4];
    std::uint32_t f0 = baked[5];
    std::uint32_t g0 = baked[6];
    std::uint32_t h0 = baked[7];
    std::uint32_t a1 = baked[0];
    std::uint32_t b1 = baked[1];
    std::uint32_t c1 = baked[2];
    std::uint32_t d1 = baked[3];
    std::uint32_t e1 = baked[4];
    std::uint32_t f1 = baked[5];
    std::uint32_t g1 = baked[6];
    std::uint32_t h1 = baked[7];

    roundScalar(a0, b0, c0, d0, e0, f0, g0, h0,
                word0 + kRoundConstants[3]);
    roundScalar(a1, b1, c1, d1, e1, f1, g1, h1,
                word1 + kRoundConstants[3]);

    alignas(16) const std::uint32_t ab0[4] = {a0, b0, c0, d0};
    alignas(16) const std::uint32_t ef0[4] = {e0, f0, g0, h0};
    alignas(16) const std::uint32_t ab1[4] = {a1, b1, c1, d1};
    alignas(16) const std::uint32_t ef1[4] = {e1, f1, g1, h1};
    alignas(16) const std::uint32_t head0[4] = {tail0, tail1, tail2, word0};
    alignas(16) const std::uint32_t head1[4] = {tail0, tail1, tail2, word1};

    uint32x4_t abcd0 = vld1q_u32(ab0);
    uint32x4_t efgh0 = vld1q_u32(ef0);
    uint32x4_t abcd1 = vld1q_u32(ab1);
    uint32x4_t efgh1 = vld1q_u32(ef1);

    uint32x4_t w00 = vld1q_u32(head0);
    uint32x4_t w01 = vdupq_n_u32(0);
    w01 = vsetq_lane_u32(0x80000000U, w01, 0);
    uint32x4_t w02 = vdupq_n_u32(0);
    uint32x4_t w03 = vdupq_n_u32(0);
    w03 = vsetq_lane_u32(640U, w03, 3);
    uint32x4_t w10 = vld1q_u32(head1);
    uint32x4_t w11 = w01;
    uint32x4_t w12 = w02;
    uint32x4_t w13 = w03;

    {
        const uint32x4_t next0 = vsha256su1q_u32(
            vsha256su0q_u32(w00, w01), w02, w03);
        const uint32x4_t next1 = vsha256su1q_u32(
            vsha256su0q_u32(w10, w11), w12, w13);
        w00 = w01;
        w01 = w02;
        w02 = w03;
        w03 = next0;
        w10 = w11;
        w11 = w12;
        w12 = w13;
        w13 = next1;
    }

    for (int i = 0; i < 15; ++i) {
        const uint32x4_t k = vld1q_u32(kRoundConstants.data() + 4 + 4 * i);
        const uint32x4_t round0 = vaddq_u32(w00, k);
        const uint32x4_t round1 = vaddq_u32(w10, k);
        const uint32x4_t previousAbcd0 = abcd0;
        const uint32x4_t previousAbcd1 = abcd1;
        const uint32x4_t nextAbcd0 = vsha256hq_u32(abcd0, efgh0, round0);
        const uint32x4_t nextAbcd1 = vsha256hq_u32(abcd1, efgh1, round1);
        efgh0 = vsha256h2q_u32(efgh0, previousAbcd0, round0);
        efgh1 = vsha256h2q_u32(efgh1, previousAbcd1, round1);
        abcd0 = nextAbcd0;
        abcd1 = nextAbcd1;

        if (i < 11) {
            const uint32x4_t scheduleNext0 = vsha256su1q_u32(
                vsha256su0q_u32(w00, w01), w02, w03);
            const uint32x4_t scheduleNext1 = vsha256su1q_u32(
                vsha256su0q_u32(w10, w11), w12, w13);
            w00 = w01;
            w01 = w02;
            w02 = w03;
            w03 = scheduleNext0;
            w10 = w11;
            w11 = w12;
            w12 = w13;
            w13 = scheduleNext1;
        } else {
            w00 = w01;
            w01 = w02;
            w02 = w03;
            w10 = w11;
            w11 = w12;
            w12 = w13;
        }
    }

    const uint32x4_t midAbcd = vld1q_u32(midstate.data());
    const uint32x4_t midEfgh = vld1q_u32(midstate.data() + 4);
    const uint32x4_t firstAbcd0 = vaddq_u32(abcd0, midAbcd);
    const uint32x4_t firstEfgh0 = vaddq_u32(efgh0, midEfgh);
    const uint32x4_t firstAbcd1 = vaddq_u32(abcd1, midAbcd);
    const uint32x4_t firstEfgh1 = vaddq_u32(efgh1, midEfgh);

    uint32x4_t sabcd0 = vld1q_u32(kInitialState.data());
    uint32x4_t sefgh0 = vld1q_u32(kInitialState.data() + 4);
    uint32x4_t sabcd1 = sabcd0;
    uint32x4_t sefgh1 = sefgh0;

    uint32x4_t s00 = firstAbcd0;
    uint32x4_t s01 = firstEfgh0;
    uint32x4_t s02 = vdupq_n_u32(0);
    s02 = vsetq_lane_u32(0x80000000U, s02, 0);
    uint32x4_t s03 = vdupq_n_u32(0);
    s03 = vsetq_lane_u32(256U, s03, 3);
    uint32x4_t s10 = firstAbcd1;
    uint32x4_t s11 = firstEfgh1;
    uint32x4_t s12 = s02;
    uint32x4_t s13 = s03;

    for (int i = 0; i < 15; ++i) {
        const uint32x4_t k = vld1q_u32(kRoundConstants.data() + 4 * i);
        const uint32x4_t round0 = vaddq_u32(s00, k);
        const uint32x4_t round1 = vaddq_u32(s10, k);
        const uint32x4_t previousAbcd0 = sabcd0;
        const uint32x4_t previousAbcd1 = sabcd1;
        const uint32x4_t nextAbcd0 = vsha256hq_u32(sabcd0, sefgh0, round0);
        const uint32x4_t nextAbcd1 = vsha256hq_u32(sabcd1, sefgh1, round1);
        sefgh0 = vsha256h2q_u32(sefgh0, previousAbcd0, round0);
        sefgh1 = vsha256h2q_u32(sefgh1, previousAbcd1, round1);
        sabcd0 = nextAbcd0;
        sabcd1 = nextAbcd1;

        if (i < 12) {
            const uint32x4_t scheduleNext0 = vsha256su1q_u32(
                vsha256su0q_u32(s00, s01), s02, s03);
            const uint32x4_t scheduleNext1 = vsha256su1q_u32(
                vsha256su0q_u32(s10, s11), s12, s13);
            s00 = s01;
            s01 = s02;
            s02 = s03;
            s03 = scheduleNext0;
            s10 = s11;
            s11 = s12;
            s12 = s13;
            s13 = scheduleNext1;
        } else {
            s00 = s01;
            s01 = s02;
            s02 = s03;
            s10 = s11;
            s11 = s12;
            s12 = s13;
        }
    }

    alignas(16) std::uint32_t last0[4]{};
    alignas(16) std::uint32_t last1[4]{};
    alignas(16) std::uint32_t abOut0[4]{};
    alignas(16) std::uint32_t efOut0[4]{};
    alignas(16) std::uint32_t abOut1[4]{};
    alignas(16) std::uint32_t efOut1[4]{};
    vst1q_u32(last0, s00);
    vst1q_u32(last1, s10);
    vst1q_u32(abOut0, sabcd0);
    vst1q_u32(efOut0, sefgh0);
    vst1q_u32(abOut1, sabcd1);
    vst1q_u32(efOut1, sefgh1);

    a0 = abOut0[0];
    b0 = abOut0[1];
    c0 = abOut0[2];
    d0 = abOut0[3];
    e0 = efOut0[0];
    f0 = efOut0[1];
    g0 = efOut0[2];
    h0 = efOut0[3];
    a1 = abOut1[0];
    b1 = abOut1[1];
    c1 = abOut1[2];
    d1 = abOut1[3];
    e1 = efOut1[0];
    f1 = efOut1[1];
    g1 = efOut1[2];
    h1 = efOut1[3];

    roundScalar(a0, b0, c0, d0, e0, f0, g0, h0,
                last0[0] + kRoundConstants[60]);
    roundScalar(a1, b1, c1, d1, e1, f1, g1, h1,
                last1[0] + kRoundConstants[60]);

    const std::uint32_t h70 = e0 + kInitialState[7];
    const std::uint32_t h71 = e1 + kInitialState[7];
    const std::uint16_t top0 = static_cast<std::uint16_t>(
        ((h70 & 0xffU) << 8U) | ((h70 >> 8U) & 0xffU)
    );
    const std::uint16_t top1 = static_cast<std::uint16_t>(
        ((h71 & 0xffU) << 8U) | ((h71 >> 8U) & 0xffU)
    );

    std::uint32_t mask = 0;
    if (top0 <= prefilterTop) {
        mask |= 1U;
    }
    if (top1 <= prefilterTop) {
        mask |= 2U;
    }
    if (mask == 0) {
        return 0;
    }

    if ((mask & 1U) != 0U) {
        roundScalar(a0, b0, c0, d0, e0, f0, g0, h0,
                    last0[1] + kRoundConstants[61]);
        roundScalar(a0, b0, c0, d0, e0, f0, g0, h0,
                    last0[2] + kRoundConstants[62]);
        roundScalar(a0, b0, c0, d0, e0, f0, g0, h0,
                    last0[3] + kRoundConstants[63]);
        const std::array<std::uint32_t, 8> state{
            kInitialState[0] + a0,
            kInitialState[1] + b0,
            kInitialState[2] + c0,
            kInitialState[3] + d0,
            kInitialState[4] + e0,
            kInitialState[5] + f0,
            kInitialState[6] + g0,
            kInitialState[7] + h0,
        };
        storeDigest(state, digest0);
    }

    if ((mask & 2U) != 0U) {
        roundScalar(a1, b1, c1, d1, e1, f1, g1, h1,
                    last1[1] + kRoundConstants[61]);
        roundScalar(a1, b1, c1, d1, e1, f1, g1, h1,
                    last1[2] + kRoundConstants[62]);
        roundScalar(a1, b1, c1, d1, e1, f1, g1, h1,
                    last1[3] + kRoundConstants[63]);
        const std::array<std::uint32_t, 8> state{
            kInitialState[0] + a1,
            kInitialState[1] + b1,
            kInitialState[2] + c1,
            kInitialState[3] + d1,
            kInitialState[4] + e1,
            kInitialState[5] + f1,
            kInitialState[6] + g1,
            kInitialState[7] + h1,
        };
        storeDigest(state, digest1);
    }

    return mask;
}

std::uint32_t mineTripleArmv8(
    const std::array<std::uint32_t, 8>& midstate,
    const std::array<std::uint32_t, 8>& baked,
    std::uint32_t tail0,
    std::uint32_t tail1,
    std::uint32_t tail2,
    std::uint32_t nonce0,
    std::uint32_t nonce1,
    std::uint32_t nonce2,
    std::uint16_t prefilterTop,
    Digest256& digest0,
    Digest256& digest1,
    Digest256& digest2
) {
    const std::uint32_t word0 = swapBytes(nonce0);
    const std::uint32_t word1 = swapBytes(nonce1);
    const std::uint32_t word2 = swapBytes(nonce2);

    std::uint32_t a0 = baked[0];
    std::uint32_t b0 = baked[1];
    std::uint32_t c0 = baked[2];
    std::uint32_t d0 = baked[3];
    std::uint32_t e0 = baked[4];
    std::uint32_t f0 = baked[5];
    std::uint32_t g0 = baked[6];
    std::uint32_t h0 = baked[7];
    std::uint32_t a1 = baked[0];
    std::uint32_t b1 = baked[1];
    std::uint32_t c1 = baked[2];
    std::uint32_t d1 = baked[3];
    std::uint32_t e1 = baked[4];
    std::uint32_t f1 = baked[5];
    std::uint32_t g1 = baked[6];
    std::uint32_t h1 = baked[7];
    std::uint32_t a2 = baked[0];
    std::uint32_t b2 = baked[1];
    std::uint32_t c2 = baked[2];
    std::uint32_t d2 = baked[3];
    std::uint32_t e2 = baked[4];
    std::uint32_t f2 = baked[5];
    std::uint32_t g2 = baked[6];
    std::uint32_t h2 = baked[7];

    roundScalar(a0, b0, c0, d0, e0, f0, g0, h0,
                word0 + kRoundConstants[3]);
    roundScalar(a1, b1, c1, d1, e1, f1, g1, h1,
                word1 + kRoundConstants[3]);
    roundScalar(a2, b2, c2, d2, e2, f2, g2, h2,
                word2 + kRoundConstants[3]);

    alignas(16) const std::uint32_t ab0[4] = {a0, b0, c0, d0};
    alignas(16) const std::uint32_t ef0[4] = {e0, f0, g0, h0};
    alignas(16) const std::uint32_t ab1[4] = {a1, b1, c1, d1};
    alignas(16) const std::uint32_t ef1[4] = {e1, f1, g1, h1};
    alignas(16) const std::uint32_t ab2[4] = {a2, b2, c2, d2};
    alignas(16) const std::uint32_t ef2[4] = {e2, f2, g2, h2};
    alignas(16) const std::uint32_t head0[4] = {tail0, tail1, tail2, word0};
    alignas(16) const std::uint32_t head1[4] = {tail0, tail1, tail2, word1};
    alignas(16) const std::uint32_t head2[4] = {tail0, tail1, tail2, word2};

    uint32x4_t abcd0 = vld1q_u32(ab0);
    uint32x4_t efgh0 = vld1q_u32(ef0);
    uint32x4_t abcd1 = vld1q_u32(ab1);
    uint32x4_t efgh1 = vld1q_u32(ef1);
    uint32x4_t abcd2 = vld1q_u32(ab2);
    uint32x4_t efgh2 = vld1q_u32(ef2);

    uint32x4_t w00 = vld1q_u32(head0);
    uint32x4_t w01 = vdupq_n_u32(0);
    w01 = vsetq_lane_u32(0x80000000U, w01, 0);
    uint32x4_t w02 = vdupq_n_u32(0);
    uint32x4_t w03 = vdupq_n_u32(0);
    w03 = vsetq_lane_u32(640U, w03, 3);
    uint32x4_t w10 = vld1q_u32(head1);
    uint32x4_t w11 = w01;
    uint32x4_t w12 = w02;
    uint32x4_t w13 = w03;
    uint32x4_t w20 = vld1q_u32(head2);
    uint32x4_t w21 = w01;
    uint32x4_t w22 = w02;
    uint32x4_t w23 = w03;

    {
        const uint32x4_t next0 = vsha256su1q_u32(
            vsha256su0q_u32(w00, w01), w02, w03);
        const uint32x4_t next1 = vsha256su1q_u32(
            vsha256su0q_u32(w10, w11), w12, w13);
        const uint32x4_t next2 = vsha256su1q_u32(
            vsha256su0q_u32(w20, w21), w22, w23);
        w00 = w01;
        w01 = w02;
        w02 = w03;
        w03 = next0;
        w10 = w11;
        w11 = w12;
        w12 = w13;
        w13 = next1;
        w20 = w21;
        w21 = w22;
        w22 = w23;
        w23 = next2;
    }

    for (int i = 0; i < 15; ++i) {
        const uint32x4_t k = vld1q_u32(kRoundConstants.data() + 4 + 4 * i);
        const uint32x4_t round0 = vaddq_u32(w00, k);
        const uint32x4_t round1 = vaddq_u32(w10, k);
        const uint32x4_t round2 = vaddq_u32(w20, k);
        const uint32x4_t previousAbcd0 = abcd0;
        const uint32x4_t previousAbcd1 = abcd1;
        const uint32x4_t previousAbcd2 = abcd2;
        const uint32x4_t nextAbcd0 = vsha256hq_u32(abcd0, efgh0, round0);
        const uint32x4_t nextAbcd1 = vsha256hq_u32(abcd1, efgh1, round1);
        const uint32x4_t nextAbcd2 = vsha256hq_u32(abcd2, efgh2, round2);
        efgh0 = vsha256h2q_u32(efgh0, previousAbcd0, round0);
        efgh1 = vsha256h2q_u32(efgh1, previousAbcd1, round1);
        efgh2 = vsha256h2q_u32(efgh2, previousAbcd2, round2);
        abcd0 = nextAbcd0;
        abcd1 = nextAbcd1;
        abcd2 = nextAbcd2;

        if (i < 11) {
            const uint32x4_t scheduleNext0 = vsha256su1q_u32(
                vsha256su0q_u32(w00, w01), w02, w03);
            const uint32x4_t scheduleNext1 = vsha256su1q_u32(
                vsha256su0q_u32(w10, w11), w12, w13);
            const uint32x4_t scheduleNext2 = vsha256su1q_u32(
                vsha256su0q_u32(w20, w21), w22, w23);
            w00 = w01;
            w01 = w02;
            w02 = w03;
            w03 = scheduleNext0;
            w10 = w11;
            w11 = w12;
            w12 = w13;
            w13 = scheduleNext1;
            w20 = w21;
            w21 = w22;
            w22 = w23;
            w23 = scheduleNext2;
        } else {
            w00 = w01;
            w01 = w02;
            w02 = w03;
            w10 = w11;
            w11 = w12;
            w12 = w13;
            w20 = w21;
            w21 = w22;
            w22 = w23;
        }
    }

    const uint32x4_t midAbcd = vld1q_u32(midstate.data());
    const uint32x4_t midEfgh = vld1q_u32(midstate.data() + 4);
    const uint32x4_t firstAbcd0 = vaddq_u32(abcd0, midAbcd);
    const uint32x4_t firstEfgh0 = vaddq_u32(efgh0, midEfgh);
    const uint32x4_t firstAbcd1 = vaddq_u32(abcd1, midAbcd);
    const uint32x4_t firstEfgh1 = vaddq_u32(efgh1, midEfgh);
    const uint32x4_t firstAbcd2 = vaddq_u32(abcd2, midAbcd);
    const uint32x4_t firstEfgh2 = vaddq_u32(efgh2, midEfgh);

    uint32x4_t sabcd0 = vld1q_u32(kInitialState.data());
    uint32x4_t sefgh0 = vld1q_u32(kInitialState.data() + 4);
    uint32x4_t sabcd1 = sabcd0;
    uint32x4_t sefgh1 = sefgh0;
    uint32x4_t sabcd2 = sabcd0;
    uint32x4_t sefgh2 = sefgh0;

    uint32x4_t s00 = firstAbcd0;
    uint32x4_t s01 = firstEfgh0;
    uint32x4_t s02 = vdupq_n_u32(0);
    s02 = vsetq_lane_u32(0x80000000U, s02, 0);
    uint32x4_t s03 = vdupq_n_u32(0);
    s03 = vsetq_lane_u32(256U, s03, 3);
    uint32x4_t s10 = firstAbcd1;
    uint32x4_t s11 = firstEfgh1;
    uint32x4_t s12 = s02;
    uint32x4_t s13 = s03;
    uint32x4_t s20 = firstAbcd2;
    uint32x4_t s21 = firstEfgh2;
    uint32x4_t s22 = s02;
    uint32x4_t s23 = s03;

    for (int i = 0; i < 15; ++i) {
        const uint32x4_t k = vld1q_u32(kRoundConstants.data() + 4 * i);
        const uint32x4_t round0 = vaddq_u32(s00, k);
        const uint32x4_t round1 = vaddq_u32(s10, k);
        const uint32x4_t round2 = vaddq_u32(s20, k);
        const uint32x4_t previousAbcd0 = sabcd0;
        const uint32x4_t previousAbcd1 = sabcd1;
        const uint32x4_t previousAbcd2 = sabcd2;
        const uint32x4_t nextAbcd0 = vsha256hq_u32(sabcd0, sefgh0, round0);
        const uint32x4_t nextAbcd1 = vsha256hq_u32(sabcd1, sefgh1, round1);
        const uint32x4_t nextAbcd2 = vsha256hq_u32(sabcd2, sefgh2, round2);
        sefgh0 = vsha256h2q_u32(sefgh0, previousAbcd0, round0);
        sefgh1 = vsha256h2q_u32(sefgh1, previousAbcd1, round1);
        sefgh2 = vsha256h2q_u32(sefgh2, previousAbcd2, round2);
        sabcd0 = nextAbcd0;
        sabcd1 = nextAbcd1;
        sabcd2 = nextAbcd2;

        if (i < 12) {
            const uint32x4_t scheduleNext0 = vsha256su1q_u32(
                vsha256su0q_u32(s00, s01), s02, s03);
            const uint32x4_t scheduleNext1 = vsha256su1q_u32(
                vsha256su0q_u32(s10, s11), s12, s13);
            const uint32x4_t scheduleNext2 = vsha256su1q_u32(
                vsha256su0q_u32(s20, s21), s22, s23);
            s00 = s01;
            s01 = s02;
            s02 = s03;
            s03 = scheduleNext0;
            s10 = s11;
            s11 = s12;
            s12 = s13;
            s13 = scheduleNext1;
            s20 = s21;
            s21 = s22;
            s22 = s23;
            s23 = scheduleNext2;
        } else {
            s00 = s01;
            s01 = s02;
            s02 = s03;
            s10 = s11;
            s11 = s12;
            s12 = s13;
            s20 = s21;
            s21 = s22;
            s22 = s23;
        }
    }

    alignas(16) std::uint32_t last0[4]{};
    alignas(16) std::uint32_t last1[4]{};
    alignas(16) std::uint32_t last2[4]{};
    alignas(16) std::uint32_t abOut0[4]{};
    alignas(16) std::uint32_t efOut0[4]{};
    alignas(16) std::uint32_t abOut1[4]{};
    alignas(16) std::uint32_t efOut1[4]{};
    alignas(16) std::uint32_t abOut2[4]{};
    alignas(16) std::uint32_t efOut2[4]{};
    vst1q_u32(last0, s00);
    vst1q_u32(last1, s10);
    vst1q_u32(last2, s20);
    vst1q_u32(abOut0, sabcd0);
    vst1q_u32(efOut0, sefgh0);
    vst1q_u32(abOut1, sabcd1);
    vst1q_u32(efOut1, sefgh1);
    vst1q_u32(abOut2, sabcd2);
    vst1q_u32(efOut2, sefgh2);

    a0 = abOut0[0];
    b0 = abOut0[1];
    c0 = abOut0[2];
    d0 = abOut0[3];
    e0 = efOut0[0];
    f0 = efOut0[1];
    g0 = efOut0[2];
    h0 = efOut0[3];
    a1 = abOut1[0];
    b1 = abOut1[1];
    c1 = abOut1[2];
    d1 = abOut1[3];
    e1 = efOut1[0];
    f1 = efOut1[1];
    g1 = efOut1[2];
    h1 = efOut1[3];
    a2 = abOut2[0];
    b2 = abOut2[1];
    c2 = abOut2[2];
    d2 = abOut2[3];
    e2 = efOut2[0];
    f2 = efOut2[1];
    g2 = efOut2[2];
    h2 = efOut2[3];

    roundScalar(a0, b0, c0, d0, e0, f0, g0, h0,
                last0[0] + kRoundConstants[60]);
    roundScalar(a1, b1, c1, d1, e1, f1, g1, h1,
                last1[0] + kRoundConstants[60]);
    roundScalar(a2, b2, c2, d2, e2, f2, g2, h2,
                last2[0] + kRoundConstants[60]);

    const std::uint32_t h70 = e0 + kInitialState[7];
    const std::uint32_t h71 = e1 + kInitialState[7];
    const std::uint32_t h72 = e2 + kInitialState[7];
    const std::uint16_t top0 = static_cast<std::uint16_t>(
        ((h70 & 0xffU) << 8U) | ((h70 >> 8U) & 0xffU)
    );
    const std::uint16_t top1 = static_cast<std::uint16_t>(
        ((h71 & 0xffU) << 8U) | ((h71 >> 8U) & 0xffU)
    );
    const std::uint16_t top2 = static_cast<std::uint16_t>(
        ((h72 & 0xffU) << 8U) | ((h72 >> 8U) & 0xffU)
    );

    std::uint32_t mask = 0;
    if (top0 <= prefilterTop) {
        mask |= 1U;
    }
    if (top1 <= prefilterTop) {
        mask |= 2U;
    }
    if (top2 <= prefilterTop) {
        mask |= 4U;
    }
    if (mask == 0) {
        return 0;
    }

    if ((mask & 1U) != 0U) {
        roundScalar(a0, b0, c0, d0, e0, f0, g0, h0,
                    last0[1] + kRoundConstants[61]);
        roundScalar(a0, b0, c0, d0, e0, f0, g0, h0,
                    last0[2] + kRoundConstants[62]);
        roundScalar(a0, b0, c0, d0, e0, f0, g0, h0,
                    last0[3] + kRoundConstants[63]);
        const std::array<std::uint32_t, 8> state{
            kInitialState[0] + a0,
            kInitialState[1] + b0,
            kInitialState[2] + c0,
            kInitialState[3] + d0,
            kInitialState[4] + e0,
            kInitialState[5] + f0,
            kInitialState[6] + g0,
            kInitialState[7] + h0,
        };
        storeDigest(state, digest0);
    }

    if ((mask & 2U) != 0U) {
        roundScalar(a1, b1, c1, d1, e1, f1, g1, h1,
                    last1[1] + kRoundConstants[61]);
        roundScalar(a1, b1, c1, d1, e1, f1, g1, h1,
                    last1[2] + kRoundConstants[62]);
        roundScalar(a1, b1, c1, d1, e1, f1, g1, h1,
                    last1[3] + kRoundConstants[63]);
        const std::array<std::uint32_t, 8> state{
            kInitialState[0] + a1,
            kInitialState[1] + b1,
            kInitialState[2] + c1,
            kInitialState[3] + d1,
            kInitialState[4] + e1,
            kInitialState[5] + f1,
            kInitialState[6] + g1,
            kInitialState[7] + h1,
        };
        storeDigest(state, digest1);
    }

    if ((mask & 4U) != 0U) {
        roundScalar(a2, b2, c2, d2, e2, f2, g2, h2,
                    last2[1] + kRoundConstants[61]);
        roundScalar(a2, b2, c2, d2, e2, f2, g2, h2,
                    last2[2] + kRoundConstants[62]);
        roundScalar(a2, b2, c2, d2, e2, f2, g2, h2,
                    last2[3] + kRoundConstants[63]);
        const std::array<std::uint32_t, 8> state{
            kInitialState[0] + a2,
            kInitialState[1] + b2,
            kInitialState[2] + c2,
            kInitialState[3] + d2,
            kInitialState[4] + e2,
            kInitialState[5] + f2,
            kInitialState[6] + g2,
            kInitialState[7] + h2,
        };
        storeDigest(state, digest2);
    }

    return mask;
}

#endif

}  // namespace

Sha256State sha256Init() {
    Sha256State state;
    state.words = kInitialState;
    return state;
}

void sha256Update(Sha256State& state, const std::uint8_t* data, std::size_t size) {
    state.totalBytes += size;

    if (state.buffered != 0) {
        const std::size_t available = 64U - state.buffered;
        const std::size_t take = size < available ? size : available;
        if (take != 0) {
            std::memcpy(state.buffer.data() + state.buffered, data, take);
        }
        state.buffered += take;
        data += take;
        size -= take;

        if (state.buffered == 64U) {
            sha256Compress(state.words, state.buffer.data());
            state.buffered = 0;
        }
    }

    while (size >= 64U) {
        sha256Compress(state.words, data);
        data += 64U;
        size -= 64U;
    }

    if (size != 0) {
        std::memcpy(state.buffer.data(), data, size);
        state.buffered = size;
    }
}

Digest256 sha256Finish(Sha256State state) {
    const std::uint64_t bitLength = state.totalBytes * 8U;

    state.buffer[state.buffered++] = 0x80U;

    if (state.buffered > 56U) {
        while (state.buffered < 64U) {
            state.buffer[state.buffered++] = 0U;
        }
        sha256Compress(state.words, state.buffer.data());
        state.buffered = 0;
    }

    while (state.buffered < 56U) {
        state.buffer[state.buffered++] = 0U;
    }

    for (int shift = 56; shift >= 0; shift -= 8) {
        state.buffer[state.buffered++] =
            static_cast<std::uint8_t>((bitLength >> shift) & 0xffU);
    }

    sha256Compress(state.words, state.buffer.data());
    return sha256DigestFromState(state.words);
}

Digest256 sha256DigestFromState(const std::array<std::uint32_t, 8>& state) {
    Digest256 digest{};
    for (std::size_t i = 0; i < state.size(); ++i) {
        digest[i * 4] = static_cast<std::uint8_t>((state[i] >> 24U) & 0xffU);
        digest[i * 4 + 1] = static_cast<std::uint8_t>((state[i] >> 16U) & 0xffU);
        digest[i * 4 + 2] = static_cast<std::uint8_t>((state[i] >> 8U) & 0xffU);
        digest[i * 4 + 3] = static_cast<std::uint8_t>(state[i] & 0xffU);
    }
    return digest;
}

bool sha256Armv8Available() {
#if MINERPHONE_ARM_SHA2
    static const bool available = (getauxval(AT_HWCAP) & HWCAP_SHA2) != 0;
    return available;
#else
    return false;
#endif
}

void sha256Compress(
    std::array<std::uint32_t, 8>& state,
    const std::uint8_t* block
) {
#if MINERPHONE_ARM_SHA2
    if (sha256Armv8Available()) {
        compressArmv8(state, block);
        return;
    }
#endif
    compressPortable(state, block);
}

void sha256Compress2(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::uint8_t* block0,
    const std::uint8_t* block1
) {
#if MINERPHONE_ARM_SHA2
    if (sha256Armv8Available()) {
        compress2Armv8(state0, state1, block0, block1);
        return;
    }
#endif
    compressPortable(state0, block0);
    compressPortable(state1, block1);
}

std::array<std::uint32_t, 8> sha256BakeFirst3(
    const std::array<std::uint32_t, 8>& midstate,
    std::uint32_t word0,
    std::uint32_t word1,
    std::uint32_t word2
) {
    std::uint32_t a = midstate[0];
    std::uint32_t b = midstate[1];
    std::uint32_t c = midstate[2];
    std::uint32_t d = midstate[3];
    std::uint32_t e = midstate[4];
    std::uint32_t f = midstate[5];
    std::uint32_t g = midstate[6];
    std::uint32_t h = midstate[7];

    roundScalar(a, b, c, d, e, f, g, h, word0 + kRoundConstants[0]);
    roundScalar(a, b, c, d, e, f, g, h, word1 + kRoundConstants[1]);
    roundScalar(a, b, c, d, e, f, g, h, word2 + kRoundConstants[2]);

    return {a, b, c, d, e, f, g, h};
}

void sha256Compress2FromRound3(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::array<std::uint32_t, 8>& midstate,
    const std::array<std::uint32_t, 8>& baked,
    const std::uint8_t* block0,
    const std::uint8_t* block1
) {
#if MINERPHONE_ARM_SHA2
    if (sha256Armv8Available()) {
        compress2FromRound3Armv8(state0, state1, midstate, baked, block0, block1);
        return;
    }
#endif
    (void)baked;
    state0 = midstate;
    state1 = midstate;
    compressPortable(state0, block0);
    compressPortable(state1, block1);
}

void sha256Compress2FromRound3Words(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::array<std::uint32_t, 8>& midstate,
    const std::array<std::uint32_t, 8>& baked,
    const std::uint32_t* words0,
    const std::uint32_t* words1
) {
#if MINERPHONE_ARM_SHA2
    if (sha256Armv8Available()) {
        compress2FromRound3Armv8Words(
            state0,
            state1,
            midstate,
            baked,
            words0,
            words1
        );
        return;
    }
#endif
    (void)baked;
    state0 = midstate;
    state1 = midstate;
    compressPortableWords(state0, words0);
    compressPortableWords(state1, words1);
}

void sha256Compress2FromRound3SharedWords(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::array<std::uint32_t, 8>& midstate,
    const std::array<std::uint32_t, 8>& baked,
    const std::uint32_t* words0,
    std::uint32_t nonce1
) {
#if MINERPHONE_ARM_SHA2
    if (sha256Armv8Available()) {
        compress2FromRound3Armv8Shared(
            state0,
            state1,
            midstate,
            baked,
            words0,
            nonce1
        );
        return;
    }
#endif
    std::array<std::uint32_t, 16> words1{};
    std::copy(words0, words0 + 16, words1.begin());
    words1[3] = swapBytes(nonce1);
    (void)baked;
    state0 = midstate;
    state1 = midstate;
    compressPortableWords(state0, words0);
    compressPortableWords(state1, words1.data());
}

std::uint32_t sha256Compress2Prefilter(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::uint8_t* block0,
    const std::uint8_t* block1,
    std::uint16_t prefilterTop,
    Digest256& digest0,
    Digest256& digest1
) {
#if MINERPHONE_ARM_SHA2
    if (sha256Armv8Available()) {
        return compress2PrefilterArmv8(
            state0,
            state1,
            block0,
            block1,
            prefilterTop,
            digest0,
            digest1
        );
    }
#endif
    sha256Compress2(state0, state1, block0, block1);
    storeDigest(state0, digest0);
    storeDigest(state1, digest1);
    return prefilterMask(digest0, digest1, prefilterTop);
}

std::uint32_t sha256Compress2PrefilterWords(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::uint32_t* words0,
    const std::uint32_t* words1,
    std::uint16_t prefilterTop,
    Digest256& digest0,
    Digest256& digest1
) {
#if MINERPHONE_ARM_SHA2
    if (sha256Armv8Available()) {
        return compress2PrefilterArmv8Words(
            state0,
            state1,
            words0,
            words1,
            prefilterTop,
            digest0,
            digest1
        );
    }
#endif
    compressPortableWords(state0, words0);
    compressPortableWords(state1, words1);
    storeDigest(state0, digest0);
    storeDigest(state1, digest1);
    return prefilterMask(digest0, digest1, prefilterTop);
}

std::uint32_t sha256Compress2PrefilterSharedWords(
    std::array<std::uint32_t, 8>& state0,
    std::array<std::uint32_t, 8>& state1,
    const std::uint32_t* words0,
    const std::uint32_t* words1,
    std::uint16_t prefilterTop,
    Digest256& digest0,
    Digest256& digest1
) {
#if MINERPHONE_ARM_SHA2
    if (sha256Armv8Available()) {
        return compress2PrefilterArmv8Shared(
            state0,
            state1,
            words0,
            words1,
            prefilterTop,
            digest0,
            digest1
        );
    }
#endif
    std::array<std::uint32_t, 16> block0{};
    std::array<std::uint32_t, 16> block1{};
    std::copy(words0, words0 + 8, block0.begin());
    std::copy(words1, words1 + 8, block1.begin());
    block0[8] = block1[8] = 0x80000000U;
    block0[15] = block1[15] = 256U;
    compressPortableWords(state0, block0.data());
    compressPortableWords(state1, block1.data());
    storeDigest(state0, digest0);
    storeDigest(state1, digest1);
    return prefilterMask(digest0, digest1, prefilterTop);
}

std::uint32_t sha256MinePair(
    const std::array<std::uint32_t, 8>& midstate,
    const std::array<std::uint32_t, 8>& baked,
    const std::array<std::uint32_t, 3>& tailWords,
    std::uint32_t nonce0,
    std::uint32_t nonce1,
    std::uint16_t prefilterTop,
    Digest256& digest0,
    Digest256& digest1
) {
#if MINERPHONE_ARM_SHA2
    if (sha256Armv8Available()) {
        return minePairArmv8(
            midstate,
            baked,
            tailWords[0],
            tailWords[1],
            tailWords[2],
            nonce0,
            nonce1,
            prefilterTop,
            digest0,
            digest1
        );
    }
#endif
    std::array<std::uint32_t, 16> block0{};
    block0[0] = tailWords[0];
    block0[1] = tailWords[1];
    block0[2] = tailWords[2];
    block0[3] = swapBytes(nonce0);
    block0[4] = 0x80000000U;
    block0[15] = 640U;

    std::array<std::uint32_t, 8> first0 = baked;
    std::array<std::uint32_t, 8> first1 = baked;
    sha256Compress2FromRound3SharedWords(
        first0,
        first1,
        midstate,
        baked,
        block0.data(),
        nonce1
    );

    std::array<std::uint32_t, 8> second0 = kInitialState;
    std::array<std::uint32_t, 8> second1 = kInitialState;
    return sha256Compress2PrefilterSharedWords(
        second0,
        second1,
        first0.data(),
        first1.data(),
        prefilterTop,
        digest0,
        digest1
    );
}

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
) {
#if MINERPHONE_ARM_SHA2
    if (sha256Armv8Available()) {
        return mineTripleArmv8(
            midstate,
            baked,
            tailWords[0],
            tailWords[1],
            tailWords[2],
            nonce0,
            nonce1,
            nonce2,
            prefilterTop,
            digest0,
            digest1,
            digest2
        );
    }
#endif
    (void)baked;
    std::uint32_t mask = 0;
    const std::uint32_t nonces[3] = {nonce0, nonce1, nonce2};
    Digest256* digests[3] = {&digest0, &digest1, &digest2};
    for (std::size_t lane = 0; lane < 3; ++lane) {
        std::array<std::uint32_t, 16> block{};
        block[0] = tailWords[0];
        block[1] = tailWords[1];
        block[2] = tailWords[2];
        block[3] = swapBytes(nonces[lane]);
        block[4] = 0x80000000U;
        block[15] = 640U;

        std::array<std::uint32_t, 8> first = midstate;
        compressPortableWords(first, block.data());

        std::array<std::uint32_t, 16> secondBlock{};
        for (std::size_t index = 0; index < 8; ++index) {
            secondBlock[index] = first[index];
        }
        secondBlock[8] = 0x80000000U;
        secondBlock[15] = 256U;

        std::array<std::uint32_t, 8> second = kInitialState;
        compressPortableWords(second, secondBlock.data());
        storeDigest(second, *digests[lane]);

        const std::uint16_t top = static_cast<std::uint16_t>(
            (static_cast<std::uint16_t>((*digests[lane])[31]) << 8U) |
            (*digests[lane])[30]
        );
        if (top <= prefilterTop) {
            mask |= (1U << lane);
        }
    }
    return mask;
}

Digest256 sha256(const std::uint8_t* data, std::size_t size) {
    Sha256State state = sha256Init();
    sha256Update(state, data, size);
    return sha256Finish(state);
}

Digest256 sha256d(const std::uint8_t* data, std::size_t size) {
    const Digest256 first = sha256(data, size);
    return sha256(first.data(), first.size());
}

}  // namespace minerphone
