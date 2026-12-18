#include "mining.hpp"

#include <array>
#include <cstdint>

namespace minerphone {

bool digestMeetsTarget(
    const Digest256& digest,
    const std::array<std::uint8_t, 32>& target
) {
    for (std::size_t i = 0; i < 32; ++i) {
        const std::uint8_t digestByte = digest[31 - i];
        const std::uint8_t targetByte = target[i];

        if (digestByte < targetByte) {
            return true;
        }
        if (digestByte > targetByte) {
            return false;
        }
    }

    return true;
}

MineResult mineRange(
    const BitcoinHeader& header,
    std::uint32_t startNonce,
    std::uint32_t step,
    std::uint64_t iterations,
    const std::array<std::uint8_t, 32>& target,
    int lanes
) {
    BitcoinHeaderHasher hasher(header);
    const std::uint16_t prefilterTop = static_cast<std::uint16_t>(
        (static_cast<std::uint16_t>(target[0]) << 8U) | target[1]
    );
    std::uint64_t hashes = 0;
    std::uint32_t nonce = startNonce;

    const bool pairKernel = sha256Armv8Available();
    const Scanner* scanner = pairKernel ? nullptr : &bestScanner();
    const std::uint32_t width = pairKernel ? 2U : scanner->width;
    const ScanJob job = hasher.scanJob(prefilterTop);

    // `hashes` stops at the winning nonce so that the caller resumes after it.
    while (hashes < iterations) {
        if (lanes >= 3 && pairKernel && hashes + 3 <= iterations) {
            const HeaderTripleResult triple = hasher.mineTriple(
                nonce, nonce + step, nonce + step * 2U, prefilterTop);
            for (std::uint32_t lane = 0; lane < 3; ++lane) {
                if ((triple.mask & (1U << lane)) != 0U &&
                    digestMeetsTarget(triple.digests[lane], target)) {
                    return {true, nonce + lane * step, hashes + lane + 1};
                }
            }
            hashes += 3;
            nonce += step * 3U;
        } else if (hashes + width <= iterations && pairKernel) {
            const HeaderPairResult pair =
                hasher.minePair(nonce, nonce + step, prefilterTop);
            for (std::uint32_t lane = 0; lane < 2; ++lane) {
                if ((pair.mask & (1U << lane)) != 0U &&
                    digestMeetsTarget(pair.digests[lane], target)) {
                    return {true, nonce + lane * step, hashes + lane + 1};
                }
            }
            hashes += 2;
            nonce += step * 2;
        } else if (hashes + width <= iterations) {
            const std::uint32_t mask = scanner->scan(job, nonce, step);
            for (std::uint32_t lane = 0; mask != 0U && lane < width; ++lane) {
                const std::uint32_t candidate = nonce + lane * step;
                if ((mask & (1U << lane)) != 0U &&
                    digestMeetsTarget(hasher.hash(candidate), target)) {
                    return {true, candidate, hashes + lane + 1};
                }
            }
            hashes += width;
            nonce += step * width;
        } else {
            const Digest256 digest = hasher.hash(nonce);
            hashes += 1;

            if (digestMeetsTarget(digest, target)) {
                return {true, nonce, hashes};
            }

            nonce += step;
        }
    }

    return {false, 0, hashes};
}

}  // namespace minerphone
