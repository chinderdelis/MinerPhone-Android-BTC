#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <string>
#include <vector>

#include "bitcoin_header.hpp"
#include "sha256.hpp"

namespace {

std::string toHex(const minerphone::Digest256& digest) {
    static constexpr char kHex[] = "0123456789abcdef";
    std::string output;
    output.reserve(digest.size() * 2U);

    for (const std::uint8_t byte : digest) {
        output.push_back(kHex[byte >> 4U]);
        output.push_back(kHex[byte & 0x0fU]);
    }

    return output;
}

std::vector<std::uint8_t> fromHex(const std::string& hex) {
    std::vector<std::uint8_t> output;
    output.reserve(hex.size() / 2U);

    for (std::size_t i = 0; i < hex.size(); i += 2U) {
        const auto high = static_cast<std::uint8_t>(
            std::stoul(hex.substr(i, 1), nullptr, 16)
        );
        const auto low = static_cast<std::uint8_t>(
            std::stoul(hex.substr(i + 1, 1), nullptr, 16)
        );
        output.push_back(static_cast<std::uint8_t>((high << 4U) | low));
    }

    return output;
}

minerphone::Digest256 digestFromHex(const std::string& hex) {
    const std::vector<std::uint8_t> bytes = fromHex(hex);
    minerphone::Digest256 digest{};
    std::copy(bytes.begin(), bytes.end(), digest.begin());
    return digest;
}

minerphone::Digest256 hashHeader(const minerphone::BitcoinHeader& header) {
    return minerphone::sha256d(header.data(), header.size());
}

minerphone::BitcoinHeader makeHeader() {
    minerphone::BitcoinHeader header{};
    for (std::size_t i = 0; i < header.size(); ++i) {
        header[i] = static_cast<std::uint8_t>((i * 37U + 11U) & 0xffU);
    }
    return header;
}

minerphone::BitcoinHeader headerWithNonce(
    const minerphone::BitcoinHeader& header,
    std::uint32_t nonce
) {
    minerphone::BitcoinHeader result = header;
    minerphone::setHeaderNonce(result, nonce);
    return result;
}

bool expectDigest(
    const std::string& name,
    const minerphone::Digest256& actual,
    const minerphone::Digest256& expected
) {
    if (actual != expected) {
        std::fprintf(
            stderr,
            "FAIL %s\n  expected %s\n  actual   %s\n",
            name.c_str(),
            toHex(expected).c_str(),
            toHex(actual).c_str()
        );
        return false;
    }

    return true;
}

}  // namespace

int main() {
    bool ok = true;

    const std::vector<std::uint8_t> genesisBytes = fromHex(
        "0100000000000000000000000000000000000000000000000000000000000000"
        "000000003ba3edfd7a7b12b27ac72c3e67768f617fc81bc3888a51323a9fb8aa"
        "4b1e5e4a29ab5f49ffff001d1dac2b7c"
    );

    minerphone::BitcoinHeader genesis{};
    std::copy(genesisBytes.begin(), genesisBytes.end(), genesis.begin());

    const minerphone::BitcoinHeaderHasher genesisHasher(genesis);
    const minerphone::Digest256 expectedGenesis = digestFromHex(
        "6fe28c0ab6f1b372c1a6a246ae63f74f931e8365e15a089c68d6190000000000"
    );
    ok &= expectDigest(
        "genesis header midstate hash",
        genesisHasher.hash(2083236893U),
        expectedGenesis
    );

    const auto genesisPair = genesisHasher.hashPair(2083236893U, 2083236893U);
    ok &= expectDigest("genesis pair lane 0", genesisPair[0], expectedGenesis);
    ok &= expectDigest("genesis pair lane 1", genesisPair[1], expectedGenesis);

    const minerphone::BitcoinHeader base = makeHeader();
    const minerphone::BitcoinHeaderHasher hasher(base);

    for (std::uint32_t nonce = 0; nonce < 2048U; ++nonce) {
        const minerphone::Digest256 expected0 =
            hashHeader(headerWithNonce(base, nonce));
        const minerphone::Digest256 expected1 =
            hashHeader(headerWithNonce(base, nonce + 1U));
        const auto pair = hasher.hashPair(nonce, nonce + 1U);

        if (pair[0] != expected0 || pair[1] != expected1) {
            std::fprintf(stderr, "FAIL hashPair differential at nonce %u\n", nonce);
            ok = false;
            break;
        }

        if (hasher.hash(nonce) != expected0) {
            std::fprintf(stderr, "FAIL midstate differential at nonce %u\n", nonce);
            ok = false;
            break;
        }
    }

    const auto wrapPair = hasher.hashPair(0U, 0xffffffffU);
    ok &= expectDigest(
        "nonce 0",
        wrapPair[0],
        hashHeader(headerWithNonce(base, 0U))
    );
    ok &= expectDigest(
        "nonce 0xffffffff",
        wrapPair[1],
        hashHeader(headerWithNonce(base, 0xffffffffU))
    );

    minerphone::BitcoinHeader nonceHeader{};
    minerphone::setHeaderNonce(nonceHeader, 0x89abcdefU);
    if (minerphone::getHeaderNonce(nonceHeader) != 0x89abcdefU) {
        std::fprintf(stderr, "FAIL nonce round trip\n");
        ok = false;
    }

    if (!ok) {
        std::fprintf(stderr, "Bitcoin header tests failed\n");
        return 1;
    }

    std::printf("All Bitcoin header tests passed\n");
    return 0;
}
