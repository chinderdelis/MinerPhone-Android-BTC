// mineRange must report exactly the nonces the reference hash says are winners.
#include <cstdio>
#include <vector>

#include "bitcoin_header.hpp"
#include "mining.hpp"

int main() {
    constexpr std::uint32_t kNonces = 1U << 20;
    std::uint32_t total = 0;
    for (std::uint32_t round = 0; round < 4; ++round) {
        minerphone::BitcoinHeader header{};
        for (std::size_t i = 0; i < header.size(); ++i) {
            header[i] = static_cast<std::uint8_t>(i * 29U + round * 101U + 3U);
        }
        std::array<std::uint8_t, 32> target{};
        target.fill(0xffU);
        target[0] = target[1] = 0;

        const minerphone::BitcoinHeaderHasher hasher(header);
        std::vector<std::uint32_t> expected;
        for (std::uint32_t nonce = 0; nonce < kNonces; ++nonce) {
            if (minerphone::digestMeetsTarget(hasher.hash(nonce), target)) {
                expected.push_back(nonce);
            }
        }

        std::vector<std::uint32_t> found;
        std::uint64_t next = 0;
        while (next < kNonces) {
            const auto result = minerphone::mineRange(
                header, static_cast<std::uint32_t>(next), 1, kNonces - next, target);
            next += result.hashes;
            if (result.found) {
                found.push_back(result.nonce);
            }
        }
        if (found != expected) {
            std::fprintf(stderr, "FAIL round %u: %zu found, %zu expected\n",
                         round, found.size(), expected.size());
            return 1;
        }
        total += static_cast<std::uint32_t>(found.size());
    }
    std::printf("winners ok: %u of %u nonces\n", total, 4U * kNonces);
    return 0;
}
