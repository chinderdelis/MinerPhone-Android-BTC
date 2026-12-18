#include <chrono>
#include <cstdio>

#include "bitcoin_header.hpp"
#include "sha256_scan.hpp"

namespace {

bool check(const char* name, minerphone::ScanFunction scan, std::uint32_t width) {
    minerphone::BitcoinHeader header{};
    for (std::size_t i = 0; i < header.size(); ++i) {
        header[i] = static_cast<std::uint8_t>(i * 91U + 5U);
    }
    const minerphone::BitcoinHeaderHasher hasher(header);
    minerphone::ScanJob job = hasher.scanJob(0);

    for (std::uint32_t base = 0xfffffff0U, i = 0; i < 4000; ++i, base += 7919U) {
        const std::uint32_t step = 1U + i % 5U;
        const std::uint32_t lane = i % width;
        const auto digest = hasher.hash(base + lane * step);
        const auto top = static_cast<std::uint16_t>((digest[31] << 8) | digest[30]);
        job.prefilterTop = top;
        const bool kept = (scan(job, base, step) & (1U << lane)) != 0U;
        job.prefilterTop = static_cast<std::uint16_t>(top - 1U);
        const bool rejected =
            top == 0 || (scan(job, base, step) & (1U << lane)) == 0U;
        if (!kept || !rejected) {
            std::fprintf(stderr, "FAIL %s at %u\n", name, i);
            return false;
        }
    }

    constexpr std::uint32_t kHashes = 400000;
    std::uint32_t sink = 0;
    const auto start = std::chrono::steady_clock::now();
    for (std::uint32_t nonce = 0; nonce < kHashes; nonce += width) {
        sink ^= scan(job, nonce, 1);
    }
    const std::chrono::duration<double> seconds =
        std::chrono::steady_clock::now() - start;
    std::printf("%s ok %.2f MH/s (%u)\n", name, kHashes / seconds.count() / 1e6, sink);
    return true;
}

}  // namespace

int main() {
    bool ok = check("scalar", minerphone::scanScalar, 1);
    ok &= check("lanes4", minerphone::scanLanes4, 4);
#if defined(__arm__)
    if (minerphone::sha256Ce32Available()) {
        ok &= check("ce32", minerphone::scanCe32, 2);
    }
#endif
    std::printf("selected %s\n", minerphone::bestScanner().name);
    return ok ? 0 : 1;
}
