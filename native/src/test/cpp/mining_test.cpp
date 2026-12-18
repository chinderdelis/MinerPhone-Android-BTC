#include <array>
#include <cstdint>
#include <cstdio>

#include "bitcoin_header.hpp"
#include "mining.hpp"

namespace {

minerphone::BitcoinHeader makeHeader() {
    minerphone::BitcoinHeader header{};
    for (std::size_t i = 0; i < header.size(); ++i) {
        header[i] = static_cast<std::uint8_t>((i * 53U + 7U) & 0xffU);
    }
    return header;
}

std::array<std::uint8_t, 32> targetForNonce(
    const minerphone::BitcoinHeader& header,
    std::uint32_t nonce
) {
    const minerphone::Digest256 digest =
        minerphone::BitcoinHeaderHasher(header).hash(nonce);
    std::array<std::uint8_t, 32> target{};

    for (std::size_t i = 0; i < target.size(); ++i) {
        target[i] = digest[target.size() - 1 - i];
    }

    return target;
}

bool expect(bool condition, const char* message) {
    if (!condition) {
        std::fprintf(stderr, "FAIL %s\n", message);
        return false;
    }
    return true;
}

}  // namespace

int main() {
    bool ok = true;
    const minerphone::BitcoinHeader header = makeHeader();

    const auto target5 = targetForNonce(header, 5);
    const auto found5 = minerphone::mineRange(header, 5, 1, 1, target5);
    ok &= expect(found5.found, "expected nonce 5 to be found");
    ok &= expect(found5.nonce == 5, "expected nonce 5");
    ok &= expect(found5.hashes == 1, "expected one hash for nonce 5");

    std::uint32_t pairStart = 0;
    std::array<std::uint8_t, 32> pairTarget{};
    bool pairReady = false;
    const minerphone::BitcoinHeaderHasher pairHasher(header);
    for (std::uint32_t candidate = 0; candidate < 100; candidate += 2) {
        const auto target = targetForNonce(header, candidate + 1);
        if (!minerphone::digestMeetsTarget(pairHasher.hash(candidate), target)) {
            pairStart = candidate;
            pairTarget = target;
            pairReady = true;
            break;
        }
    }
    ok &= expect(pairReady, "could not find a second-lane pair");
    const auto foundLane1 = minerphone::mineRange(
        header,
        pairStart,
        1,
        2,
        pairTarget
    );
    ok &= expect(foundLane1.found, "expected second lane match");
    ok &= expect(foundLane1.nonce == pairStart + 1, "expected second lane nonce");
    ok &= expect(foundLane1.hashes == 2, "expected two hashes for second lane");

    std::array<std::uint8_t, 32> zeroTarget{};
    const auto skipped = minerphone::mineRange(header, 0, 2, 10, zeroTarget);
    ok &= expect(!skipped.found, "zero target must not match");
    ok &= expect(skipped.hashes == 10, "expected ten skipped hashes");

    const auto target1 = targetForNonce(header, 1);
    const auto found1 = minerphone::mineRange(header, 1, 2, 10, target1);
    ok &= expect(found1.found, "odd residue class must find nonce 1");
    ok &= expect(found1.nonce == 1, "expected nonce 1");
    ok &= expect(found1.hashes == 1, "hash count stops at nonce 1");

    std::array<std::uint8_t, 32> maxTarget{};
    maxTarget.fill(0xffU);
    const auto first = minerphone::mineRange(header, 100, 7, 4, maxTarget);
    ok &= expect(first.found, "max target must match");
    ok &= expect(first.nonce == 100, "max target must match first nonce");
    ok &= expect(first.hashes == 1, "hash count stops at the winner");

    const auto missing = minerphone::mineRange(header, 1, 1, 10, zeroTarget);
    ok &= expect(!missing.found, "range without matching nonce must fail");
    ok &= expect(missing.hashes == 10, "expected ten hashes for missing range");

    minerphone::Digest256 zeroDigest{};
    std::array<std::uint8_t, 32> equalTarget{};
    ok &= expect(
        minerphone::digestMeetsTarget(zeroDigest, equalTarget),
        "equal digest and target must match"
    );

    equalTarget[31] = 1;
    ok &= expect(
        minerphone::digestMeetsTarget(zeroDigest, equalTarget),
        "lower digest must match higher target"
    );

    minerphone::Digest256 oneDigest{};
    oneDigest[0] = 1;
    std::array<std::uint8_t, 32> zeroTarget2{};
    ok &= expect(
        !minerphone::digestMeetsTarget(oneDigest, zeroTarget2),
        "higher digest must not match lower target"
    );

    const minerphone::BitcoinHeaderHasher tripleHasher(header);
    const auto triple = tripleHasher.mineTriple(11, 22, 33, 0xffffU);
    ok &= expect(triple.mask == 7U, "expected all triple lanes to pass prefilter");
    ok &= expect(
        triple.digests[0] == tripleHasher.hash(11),
        "triple lane 0 digest must match single hash"
    );
    ok &= expect(
        triple.digests[1] == tripleHasher.hash(22),
        "triple lane 1 digest must match single hash"
    );
    ok &= expect(
        triple.digests[2] == tripleHasher.hash(33),
        "triple lane 2 digest must match single hash"
    );

    const auto tripleFirst = minerphone::mineRange(
        header, 100, 7, 4, maxTarget, 3
    );
    ok &= expect(tripleFirst.found, "triple max target must match");
    ok &= expect(tripleFirst.nonce == 100, "triple must match first nonce");
    ok &= expect(tripleFirst.hashes == 1, "triple count stops at the winner");

    for (std::uint32_t laneNonce = 40; laneNonce <= 42; ++laneNonce) {
        const auto laneTarget = targetForNonce(header, laneNonce);
        const auto laneFound = minerphone::mineRange(
            header, laneNonce, 1, 3, laneTarget, 3
        );
        ok &= expect(laneFound.found, "triple exact target must match");
        ok &= expect(
            laneFound.nonce == laneNonce,
            "triple exact target must match its own nonce"
        );
        ok &= expect(laneFound.hashes == 1, "triple count stops at the winner");
    }

    const auto tripleSkipped = minerphone::mineRange(
        header, 0, 2, 10, zeroTarget, 3
    );
    ok &= expect(!tripleSkipped.found, "triple zero target must not match");
    ok &= expect(tripleSkipped.hashes == 10, "expected ten triple-skipped hashes");

    if (!ok) {
        std::fprintf(stderr, "Mining tests failed\n");
        return 1;
    }

    std::printf("All mining tests passed\n");
    return 0;
}
