#include <algorithm>
#include <array>
#include <cstdint>
#include <cstdio>
#include <string>
#include <vector>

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

std::vector<std::uint8_t> textBytes(const std::string& text) {
    return std::vector<std::uint8_t>(text.begin(), text.end());
}

bool expectDigest(
    const std::string& name,
    const minerphone::Digest256& actual,
    const std::string& expected
) {
    const std::string actualHex = toHex(actual);
    if (actualHex != expected) {
        std::fprintf(
            stderr,
            "FAIL %s\n  expected %s\n  actual   %s\n",
            name.c_str(),
            expected.c_str(),
            actualHex.c_str()
        );
        return false;
    }

    std::printf("PASS %s\n", name.c_str());
    return true;
}

bool expectSha256(
    const std::string& name,
    const std::vector<std::uint8_t>& input,
    const std::string& expected
) {
    return expectDigest(name, minerphone::sha256(input), expected);
}

bool expectSha256d(
    const std::string& name,
    const std::vector<std::uint8_t>& input,
    const std::string& expected
) {
    return expectDigest(name, minerphone::sha256d(input), expected);
}

bool expectCompressPairMatchesSingle() {
    const std::vector<std::vector<std::uint8_t>> blocks = {
        std::vector<std::uint8_t>(64U, 0U),
        std::vector<std::uint8_t>(64U, 0xffU),
        fromHex(
            "0100000000000000000000000000000000000000000000000000000000000000"
            "000000003ba3edfd7a7b12b27ac72c3e67768f617fc81bc3888a51323a9fb8aa"
        ),
        fromHex(
            "0000000000000000000000000000000000000000000000000000000000000000"
            "0000000000000000000000000000000000000000000000000000000000000000"
        ),
    };

    for (std::size_t i = 0; i < blocks.size(); ++i) {
        for (std::size_t j = 0; j < blocks.size(); ++j) {
            auto single0 = minerphone::sha256Init().words;
            auto single1 = minerphone::sha256Init().words;
            minerphone::sha256Compress(single0, blocks[i].data());
            minerphone::sha256Compress(single1, blocks[j].data());

            auto pair0 = minerphone::sha256Init().words;
            auto pair1 = minerphone::sha256Init().words;
            minerphone::sha256Compress2(
                pair0,
                pair1,
                blocks[i].data(),
                blocks[j].data()
            );

            if (single0 != pair0 || single1 != pair1) {
                std::fprintf(
                    stderr,
                    "FAIL sha256Compress2 differential at block pair %zu/%zu\n",
                    i,
                    j
                );
                return false;
            }
        }
    }

    std::printf("PASS sha256Compress2 differential\n");
    return true;
}

std::uint32_t readWordBE(const std::uint8_t* bytes) {
    return (static_cast<std::uint32_t>(bytes[0]) << 24U) |
           (static_cast<std::uint32_t>(bytes[1]) << 16U) |
           (static_cast<std::uint32_t>(bytes[2]) << 8U) |
           static_cast<std::uint32_t>(bytes[3]);
}

bool expectBakedRound3MatchesFull() {
    std::vector<std::vector<std::uint8_t>> blocks;
    for (const std::uint8_t fill : {0x00U, 0xffU, 0x55U, 0xaaU}) {
        std::vector<std::uint8_t> block(64U, fill);
        std::fill(block.begin(), block.begin() + 12, 0U);
        block[12] = static_cast<std::uint8_t>(fill ^ 0x3cU);
        block[13] = static_cast<std::uint8_t>(fill ^ 0xa5U);
        block[14] = static_cast<std::uint8_t>(fill ^ 0x5aU);
        block[15] = static_cast<std::uint8_t>(fill ^ 0xc3U);
        blocks.push_back(std::move(block));
    }

    const std::array<std::array<std::uint32_t, 8>, 3> midstates = {{
        minerphone::sha256Init().words,
        {0x12345678U, 0x9abcdef0U, 0x0badc0deU, 0xfeedfaceU,
         0x11223344U, 0x55667788U, 0x99aabbccU, 0xddeeff00U},
        {0xffffffffU, 0xffffffffU, 0xffffffffU, 0xffffffffU,
         0xffffffffU, 0xffffffffU, 0xffffffffU, 0xffffffffU},
    }};

    for (const auto& midstate : midstates) {
        for (std::size_t i = 0; i < blocks.size(); ++i) {
            for (std::size_t j = 0; j < blocks.size(); ++j) {
                auto full0 = midstate;
                auto full1 = midstate;
                minerphone::sha256Compress2(
                    full0,
                    full1,
                    blocks[i].data(),
                    blocks[j].data()
                );

                const auto baked = minerphone::sha256BakeFirst3(
                    midstate,
                    readWordBE(blocks[i].data()),
                    readWordBE(blocks[i].data() + 4),
                    readWordBE(blocks[i].data() + 8)
                );

                auto optimized0 = baked;
                auto optimized1 = baked;
                minerphone::sha256Compress2FromRound3(
                    optimized0,
                    optimized1,
                    midstate,
                    baked,
                    blocks[i].data(),
                    blocks[j].data()
                );

                if (full0 != optimized0 || full1 != optimized1) {
                    std::fprintf(
                        stderr,
                        "FAIL baked round-3 differential at block pair %zu/%zu\n",
                        i,
                        j
                    );
                    return false;
                }
            }
        }
    }

    std::printf("PASS baked round-3 differential\n");
    return true;
}

bool expectPrefilterMatchesFull() {
    const std::vector<std::vector<std::uint8_t>> blocks = {
        std::vector<std::uint8_t>(64U, 0U),
        std::vector<std::uint8_t>(64U, 0xffU),
        fromHex(
            "0100000000000000000000000000000000000000000000000000000000000000"
            "000000003ba3edfd7a7b12b27ac72c3e67768f617fc81bc3888a51323a9fb8aa"
        ),
        fromHex(
            "0000000000000000000000000000000000000000000000000000000000000000"
            "0000000000000000000000000000000000000000000000000000000000000000"
        ),
    };

    const std::array<std::uint16_t, 4> prefilterTops = {
        0x0000U,
        0x1234U,
        0x8000U,
        0xffffU,
    };

    for (std::size_t i = 0; i < blocks.size(); ++i) {
        for (std::size_t j = 0; j < blocks.size(); ++j) {
            auto full0 = minerphone::sha256Init().words;
            auto full1 = minerphone::sha256Init().words;
            minerphone::sha256Compress2(
                full0,
                full1,
                blocks[i].data(),
                blocks[j].data()
            );
            const minerphone::Digest256 fullDigest0 =
                minerphone::sha256DigestFromState(full0);
            const minerphone::Digest256 fullDigest1 =
                minerphone::sha256DigestFromState(full1);
            const std::uint16_t top0 = static_cast<std::uint16_t>(
                (static_cast<std::uint16_t>(fullDigest0[31]) << 8U) |
                fullDigest0[30]
            );
            const std::uint16_t top1 = static_cast<std::uint16_t>(
                (static_cast<std::uint16_t>(fullDigest1[31]) << 8U) |
                fullDigest1[30]
            );

            for (const std::uint16_t prefilterTop : prefilterTops) {
                auto state0 = minerphone::sha256Init().words;
                auto state1 = minerphone::sha256Init().words;
                minerphone::Digest256 digest0{};
                minerphone::Digest256 digest1{};
                const std::uint32_t mask =
                    minerphone::sha256Compress2Prefilter(
                        state0,
                        state1,
                        blocks[i].data(),
                        blocks[j].data(),
                        prefilterTop,
                        digest0,
                        digest1
                    );

                const std::uint32_t expectedMask =
                    (top0 <= prefilterTop ? 1U : 0U) |
                    (top1 <= prefilterTop ? 2U : 0U);
                if (mask != expectedMask) {
                    std::fprintf(
                        stderr,
                        "FAIL prefilter mask at block pair %zu/%zu top %04x\n",
                        i,
                        j,
                        prefilterTop
                    );
                    return false;
                }
                if ((mask & 1U) != 0U && digest0 != fullDigest0) {
                    std::fprintf(
                        stderr,
                        "FAIL prefilter digest 0 at block pair %zu/%zu\n",
                        i,
                        j
                    );
                    return false;
                }
                if ((mask & 2U) != 0U && digest1 != fullDigest1) {
                    std::fprintf(
                        stderr,
                        "FAIL prefilter digest 1 at block pair %zu/%zu\n",
                        i,
                        j
                    );
                    return false;
                }
            }
        }
    }

    std::printf("PASS prefilter differential\n");
    return true;
}

}  // namespace

int main() {
    bool ok = true;

    ok &= expectSha256(
        "sha256 empty",
        {},
        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    );
    ok &= expectSha256(
        "sha256 abc",
        textBytes("abc"),
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    );
    ok &= expectSha256(
        "sha256 56-byte block boundary",
        textBytes("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"),
        "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1"
    );
    ok &= expectSha256(
        "sha256 one million a",
        std::vector<std::uint8_t>(1000000U, static_cast<std::uint8_t>('a')),
        "cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0"
    );

    ok &= expectSha256d(
        "sha256d empty",
        {},
        "5df6e0e2761359d30a8275058e299fcc0381534545f55cf43e41983f5d4c9456"
    );
    ok &= expectSha256d(
        "sha256d abc",
        textBytes("abc"),
        "4f8b42c22dd3729b519ba6f68d2da7cc5b2d606d05daed5ad5128cc03e6c6358"
    );
    ok &= expectSha256d(
        "sha256d 56-byte block boundary",
        textBytes("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"),
        "0cffe17f68954dac3a84fb1458bd5ec99209449749b2b308b7cb55812f9563af"
    );
    ok &= expectSha256d(
        "sha256d one million a",
        std::vector<std::uint8_t>(1000000U, static_cast<std::uint8_t>('a')),
        "80d1189477563e1b5206b2749f1afe4807e5705e8bd77887a60187a712156688"
    );

    const std::vector<std::uint8_t> genesisHeader = fromHex(
        "0100000000000000000000000000000000000000000000000000000000000000"
        "000000003ba3edfd7a7b12b27ac72c3e67768f617fc81bc3888a51323a9fb8aa"
        "4b1e5e4a29ab5f49ffff001d1dac2b7c"
    );
    ok &= expectSha256d(
        "sha256d bitcoin genesis header",
        genesisHeader,
        "6fe28c0ab6f1b372c1a6a246ae63f74f931e8365e15a089c68d6190000000000"
    );

    ok &= expectCompressPairMatchesSingle();
    ok &= expectBakedRound3MatchesFull();
    ok &= expectPrefilterMatchesFull();

    if (!ok) {
        std::fprintf(stderr, "SHA-256d test vectors failed\n");
        return 1;
    }

    std::printf("All SHA-256d test vectors passed\n");
    return 0;
}
