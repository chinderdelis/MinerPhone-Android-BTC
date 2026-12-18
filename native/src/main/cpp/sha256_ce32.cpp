// ARMv8 SHA-2 instructions from 32-bit code. Built with crypto flags, so it must
// only be called after sha256Ce32Available().
#include <arm_neon.h>
#include <sys/auxv.h>

#include "sha256_scan.hpp"

namespace minerphone {
namespace {

alignas(16) constexpr std::uint32_t kK[64] = {
    0x428a2f98U, 0x71374491U, 0xb5c0fbcfU, 0xe9b5dba5U, 0x3956c25bU, 0x59f111f1U,
    0x923f82a4U, 0xab1c5ed5U, 0xd807aa98U, 0x12835b01U, 0x243185beU, 0x550c7dc3U,
    0x72be5d74U, 0x80deb1feU, 0x9bdc06a7U, 0xc19bf174U, 0xe49b69c1U, 0xefbe4786U,
    0x0fc19dc6U, 0x240ca1ccU, 0x2de92c6fU, 0x4a7484aaU, 0x5cb0a9dcU, 0x76f988daU,
    0x983e5152U, 0xa831c66dU, 0xb00327c8U, 0xbf597fc7U, 0xc6e00bf3U, 0xd5a79147U,
    0x06ca6351U, 0x14292967U, 0x27b70a85U, 0x2e1b2138U, 0x4d2c6dfcU, 0x53380d13U,
    0x650a7354U, 0x766a0abbU, 0x81c2c92eU, 0x92722c85U, 0xa2bfe8a1U, 0xa81a664bU,
    0xc24b8b70U, 0xc76c51a3U, 0xd192e819U, 0xd6990624U, 0xf40e3585U, 0x106aa070U,
    0x19a4c116U, 0x1e376c08U, 0x2748774cU, 0x34b0bcb5U, 0x391c0cb3U, 0x4ed8aa4aU,
    0x5b9cca4fU, 0x682e6ff3U, 0x748f82eeU, 0x78a5636fU, 0x84c87814U, 0x8cc70208U,
    0x90befffaU, 0xa4506cebU, 0xbef9a3f7U, 0xc67178f2U,
};

constexpr std::uint32_t kInitial[8] = {
    0x6a09e667U, 0xbb67ae85U, 0x3c6ef372U, 0xa54ff53aU,
    0x510e527fU, 0x9b05688cU, 0x1f83d9abU, 0x5be0cd19U,
};

struct Lane {
    uint32x4_t abcd;
    uint32x4_t efgh;
    uint32x4_t w[4];
};

// Two independent chains interleaved to hide the latency of the SHA unit.
inline void compressPair(Lane& x, Lane& y) {
    const uint32x4_t xa = x.abcd, xe = x.efgh, ya = y.abcd, ye = y.efgh;
    for (unsigned i = 0; i < 16; ++i) {
        const uint32x4_t k = vld1q_u32(kK + 4 * i);
        const uint32x4_t xr = vaddq_u32(x.w[i & 3], k);
        const uint32x4_t yr = vaddq_u32(y.w[i & 3], k);
        const uint32x4_t xp = x.abcd;
        const uint32x4_t yp = y.abcd;
        x.abcd = vsha256hq_u32(x.abcd, x.efgh, xr);
        y.abcd = vsha256hq_u32(y.abcd, y.efgh, yr);
        x.efgh = vsha256h2q_u32(x.efgh, xp, xr);
        y.efgh = vsha256h2q_u32(y.efgh, yp, yr);
        if (i < 12) {
            x.w[i & 3] = vsha256su1q_u32(
                vsha256su0q_u32(x.w[i & 3], x.w[(i + 1) & 3]),
                x.w[(i + 2) & 3], x.w[(i + 3) & 3]);
            y.w[i & 3] = vsha256su1q_u32(
                vsha256su0q_u32(y.w[i & 3], y.w[(i + 1) & 3]),
                y.w[(i + 2) & 3], y.w[(i + 3) & 3]);
        }
    }
    x.abcd = vaddq_u32(x.abcd, xa);
    x.efgh = vaddq_u32(x.efgh, xe);
    y.abcd = vaddq_u32(y.abcd, ya);
    y.efgh = vaddq_u32(y.efgh, ye);
}

inline void loadTail(Lane& lane, const ScanJob& job, std::uint32_t nonce) {
    const std::uint32_t head[4] = {
        job.tail[0], job.tail[1], job.tail[2], __builtin_bswap32(nonce)};
    const std::uint32_t pad[4] = {0x80000000U, 0, 0, 0};
    const std::uint32_t length[4] = {0, 0, 0, 640U};
    lane.abcd = vld1q_u32(job.midstate.data());
    lane.efgh = vld1q_u32(job.midstate.data() + 4);
    lane.w[0] = vld1q_u32(head);
    lane.w[1] = vld1q_u32(pad);
    lane.w[2] = vdupq_n_u32(0);
    lane.w[3] = vld1q_u32(length);
}

inline void loadDigest(Lane& lane) {
    const std::uint32_t pad[4] = {0x80000000U, 0, 0, 0};
    const std::uint32_t length[4] = {0, 0, 0, 256U};
    lane.w[0] = lane.abcd;
    lane.w[1] = lane.efgh;
    lane.w[2] = vld1q_u32(pad);
    lane.w[3] = vld1q_u32(length);
    lane.abcd = vld1q_u32(kInitial);
    lane.efgh = vld1q_u32(kInitial + 4);
}

}  // namespace

bool sha256Ce32Available() {
    constexpr unsigned long kSha2 = 1UL << 3;  // HWCAP2_SHA2 on 32-bit ARM
    return (getauxval(AT_HWCAP2) & kSha2) != 0;
}

std::uint32_t scanCe32(const ScanJob& job, std::uint32_t nonce, std::uint32_t step) {
    Lane x, y;
    loadTail(x, job, nonce);
    loadTail(y, job, nonce + step);
    compressPair(x, y);
    loadDigest(x);
    loadDigest(y);
    compressPair(x, y);

    std::uint32_t mask = 0;
    const std::uint32_t h7[2] = {
        vgetq_lane_u32(x.efgh, 3), vgetq_lane_u32(y.efgh, 3)};
    for (unsigned lane = 0; lane < 2; ++lane) {
        const std::uint32_t top =
            ((h7[lane] & 0xffU) << 8U) | ((h7[lane] >> 8U) & 0xffU);
        if (top <= job.prefilterTop) {
            mask |= 1U << lane;
        }
    }
    return mask;
}

}  // namespace minerphone
