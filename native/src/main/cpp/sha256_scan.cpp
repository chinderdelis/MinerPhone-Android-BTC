#include "sha256_scan.hpp"

#include <chrono>
#include <cstddef>

#include "bitcoin_header.hpp"
#include "sha256.hpp"

namespace minerphone {
namespace {

using Vec4 = std::uint32_t __attribute__((vector_size(16)));

constexpr std::uint32_t kK[64] = {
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

template <typename V>
inline V rotr(V x, unsigned n) {
    return (x >> n) | (x << (32U - n));
}

template <typename V>
inline V splat(std::uint32_t value) {
    return V{} + value;
}

template <typename V>
inline void rounds(V (&s)[8], V (&w)[16], unsigned from, unsigned to) {
    V a = s[0], b = s[1], c = s[2], d = s[3];
    V e = s[4], f = s[5], g = s[6], h = s[7];
    for (unsigned i = from; i < to; ++i) {
        if (i >= 16) {
            const V x = w[(i + 1) & 15];
            const V y = w[(i + 14) & 15];
            w[i & 15] += (rotr(x, 7) ^ rotr(x, 18) ^ (x >> 3)) + w[(i + 9) & 15] +
                         (rotr(y, 17) ^ rotr(y, 19) ^ (y >> 10));
        }
        const V t1 = h + (rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25)) +
                     (g ^ (e & (f ^ g))) + splat<V>(kK[i]) + w[i & 15];
        const V t2 = (rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22)) +
                     ((a & b) | (c & (a | b)));
        h = g;
        g = f;
        f = e;
        e = d + t1;
        d = c;
        c = b;
        b = a;
        a = t1 + t2;
    }
    s[0] = a, s[1] = b, s[2] = c, s[3] = d;
    s[4] = e, s[5] = f, s[6] = g, s[7] = h;
}

// Returns H7 of the double SHA-256, known after round 60 of the second hash.
template <typename V>
inline V lastWord(const ScanJob& job, V nonceWord) {
    V w[16] = {};
    w[0] = splat<V>(job.tail[0]);
    w[1] = splat<V>(job.tail[1]);
    w[2] = splat<V>(job.tail[2]);
    w[3] = nonceWord;
    w[4] = splat<V>(0x80000000U);
    w[15] = splat<V>(640U);

    V s[8];
    for (unsigned i = 0; i < 8; ++i) {
        s[i] = splat<V>(job.baked[i]);
    }
    rounds(s, w, 3, 64);

    for (unsigned i = 0; i < 8; ++i) {
        w[i] = s[i] + splat<V>(job.midstate[i]);
        s[i] = splat<V>(kInitial[i]);
    }
    w[8] = splat<V>(0x80000000U);
    for (unsigned i = 9; i < 15; ++i) {
        w[i] = V{};
    }
    w[15] = splat<V>(256U);
    rounds(s, w, 0, 61);
    return s[4] + splat<V>(kInitial[7]);
}

inline bool mayMeet(std::uint32_t h7, std::uint16_t prefilterTop) {
    const std::uint32_t top = ((h7 & 0xffU) << 8U) | ((h7 >> 8U) & 0xffU);
    return top <= prefilterTop;
}

bool matchesReference(const Scanner& scanner) {
    BitcoinHeader header{};
    for (std::size_t i = 0; i < header.size(); ++i) {
        header[i] = static_cast<std::uint8_t>(i * 37U + 11U);
    }
    const BitcoinHeaderHasher hasher(header);
    ScanJob job = hasher.scanJob(0);
    const std::uint32_t step = 3;
    for (std::uint32_t base = 1; base < 200; base += 17) {
        for (std::uint32_t lane = 0; lane < scanner.width; ++lane) {
            const Digest256 digest = hasher.hash(base + lane * step);
            const std::uint16_t top = static_cast<std::uint16_t>(
                (static_cast<std::uint16_t>(digest[31]) << 8U) | digest[30]);
            job.prefilterTop = top;
            if ((scanner.scan(job, base, step) & (1U << lane)) == 0U) {
                return false;
            }
            if (top == 0) {
                continue;
            }
            job.prefilterTop = static_cast<std::uint16_t>(top - 1U);
            if ((scanner.scan(job, base, step) & (1U << lane)) != 0U) {
                return false;
            }
        }
    }
    return true;
}

double nanosPerHash(const Scanner& scanner) {
    ScanJob job{};
    job.baked[0] = 1U;
    std::uint32_t sink = 0;
    const auto start = std::chrono::steady_clock::now();
    for (std::uint32_t nonce = 0; nonce < 20000; nonce += scanner.width) {
        sink ^= scanner.scan(job, nonce, 1);
    }
    const auto elapsed = std::chrono::steady_clock::now() - start;
    volatile std::uint32_t keep = sink;
    (void)keep;
    return std::chrono::duration<double, std::nano>(elapsed).count() / 20000.0;
}

Scanner choose() {
    const Scanner scalar{scanScalar, 1, "scalar"};
    Scanner best = scalar;
    double bestTime = 0.0;
#if defined(__arm__)
    const Scanner ce32{scanCe32, 2, "armv8-sha2-32"};
    if (sha256Ce32Available() && matchesReference(ce32)) {
        return ce32;
    }
#endif
    bestTime = nanosPerHash(scalar);
    const Scanner lanes{scanLanes4, 4, "neon-4way"};
    if (matchesReference(lanes) && nanosPerHash(lanes) < bestTime) {
        best = lanes;
    }
    return best;
}

}  // namespace

std::uint32_t scanScalar(const ScanJob& job, std::uint32_t nonce, std::uint32_t) {
    const std::uint32_t h7 =
        lastWord<std::uint32_t>(job, __builtin_bswap32(nonce));
    return mayMeet(h7, job.prefilterTop) ? 1U : 0U;
}

std::uint32_t scanLanes4(const ScanJob& job, std::uint32_t nonce, std::uint32_t step) {
    const Vec4 words = {
        __builtin_bswap32(nonce),
        __builtin_bswap32(nonce + step),
        __builtin_bswap32(nonce + 2U * step),
        __builtin_bswap32(nonce + 3U * step),
    };
    const Vec4 h7 = lastWord<Vec4>(job, words);
    std::uint32_t mask = 0;
    for (unsigned lane = 0; lane < 4; ++lane) {
        if (mayMeet(h7[lane], job.prefilterTop)) {
            mask |= 1U << lane;
        }
    }
    return mask;
}

const Scanner& bestScanner() {
    static const Scanner scanner = choose();
    return scanner;
}

}  // namespace minerphone
