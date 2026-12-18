#include <jni.h>

#include <algorithm>
#include <array>
#include <cstddef>
#include <cstdint>
#include <vector>

#include "bitcoin_header.hpp"
#include "gpu_miner.hpp"
#include "mining.hpp"
#include "sha256.hpp"

namespace {

std::vector<std::uint8_t> readBytes(JNIEnv* env, jbyteArray input) {
    if (input == nullptr) {
        return {};
    }

    const jsize size = env->GetArrayLength(input);
    std::vector<std::uint8_t> bytes(static_cast<std::size_t>(size));
    if (size > 0) {
        env->GetByteArrayRegion(
            input,
            0,
            size,
            reinterpret_cast<jbyte*>(bytes.data())
        );
    }
    return bytes;
}

jbyteArray writeDigest(JNIEnv* env, const minerphone::Digest256& digest) {
    jbyteArray output = env->NewByteArray(static_cast<jsize>(digest.size()));
    if (output != nullptr) {
        env->SetByteArrayRegion(
            output,
            0,
            static_cast<jsize>(digest.size()),
            reinterpret_cast<const jbyte*>(digest.data())
        );
    }
    return output;
}

bool readHeader(
    JNIEnv* env,
    jbyteArray input,
    minerphone::BitcoinHeader& header
) {
    const std::vector<std::uint8_t> bytes = readBytes(env, input);
    if (bytes.size() != header.size()) {
        jclass exception = env->FindClass("java/lang/IllegalArgumentException");
        if (exception != nullptr) {
            env->ThrowNew(exception, "header must be 80 bytes");
        }
        return false;
    }

    std::copy(bytes.begin(), bytes.end(), header.begin());
    return true;
}

bool readTarget(
    JNIEnv* env,
    jbyteArray input,
    std::array<std::uint8_t, 32>& target
) {
    const std::vector<std::uint8_t> bytes = readBytes(env, input);
    if (bytes.size() != target.size()) {
        jclass exception = env->FindClass("java/lang/IllegalArgumentException");
        if (exception != nullptr) {
            env->ThrowNew(exception, "target must be 32 bytes");
        }
        return false;
    }

    std::copy(bytes.begin(), bytes.end(), target.begin());
    return true;
}

}  // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_minerphone_original_nativebridge_Native_version(JNIEnv* env, jobject) {
    return env->NewStringUTF("0.2.0-r2");
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_minerphone_original_nativebridge_Native_sha256Armv8Available(
    JNIEnv*,
    jobject
) {
    return minerphone::sha256Armv8Available() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_minerphone_original_nativebridge_Native_backend(JNIEnv* env, jobject) {
    return env->NewStringUTF(
        minerphone::sha256Armv8Available()
            ? "armv8-sha2-2way"
            : minerphone::bestScanner().name
    );
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_minerphone_original_nativebridge_Native_sha256d(
    JNIEnv* env,
    jobject,
    jbyteArray input
) {
    const std::vector<std::uint8_t> bytes = readBytes(env, input);
    const minerphone::Digest256 digest = minerphone::sha256d(bytes.data(), bytes.size());
    return writeDigest(env, digest);
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_com_minerphone_original_nativebridge_Native_mine(
    JNIEnv* env,
    jobject,
    jbyteArray headerBytes,
    jint startNonce,
    jint step,
    jint iterations,
    jbyteArray targetBytes
) {
    minerphone::BitcoinHeader header{};
    if (!readHeader(env, headerBytes, header)) {
        return nullptr;
    }

    std::array<std::uint8_t, 32> target{};
    if (!readTarget(env, targetBytes, target)) {
        return nullptr;
    }

    const minerphone::MineResult result = minerphone::mineRange(
        header,
        static_cast<std::uint32_t>(startNonce),
        static_cast<std::uint32_t>(step),
        static_cast<std::uint32_t>(iterations),
        target
    );

    jlongArray output = env->NewLongArray(2);
    if (output == nullptr) {
        return nullptr;
    }

    const jlong values[2] = {
        result.found ? static_cast<jlong>(result.nonce) : -1LL,
        static_cast<jlong>(result.hashes),
    };
    env->SetLongArrayRegion(output, 0, 2, values);
    return output;
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_com_minerphone_original_nativebridge_Native_mineTriple(
    JNIEnv* env,
    jobject,
    jbyteArray headerBytes,
    jint startNonce,
    jint step,
    jint iterations,
    jbyteArray targetBytes
) {
    minerphone::BitcoinHeader header{};
    if (!readHeader(env, headerBytes, header)) {
        return nullptr;
    }

    std::array<std::uint8_t, 32> target{};
    if (!readTarget(env, targetBytes, target)) {
        return nullptr;
    }

    const minerphone::MineResult result = minerphone::mineRange(
        header,
        static_cast<std::uint32_t>(startNonce),
        static_cast<std::uint32_t>(step),
        static_cast<std::uint32_t>(iterations),
        target,
        3
    );

    jlongArray output = env->NewLongArray(2);
    if (output == nullptr) {
        return nullptr;
    }

    const jlong values[2] = {
        result.found ? static_cast<jlong>(result.nonce) : -1LL,
        static_cast<jlong>(result.hashes),
    };
    env->SetLongArrayRegion(output, 0, 2, values);
    return output;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_minerphone_original_nativebridge_Native_sha256dHeader(
    JNIEnv* env,
    jobject,
    jbyteArray headerBytes,
    jint nonce
) {
    minerphone::BitcoinHeader header{};
    if (!readHeader(env, headerBytes, header)) {
        return nullptr;
    }

    const minerphone::BitcoinHeaderHasher hasher(header);
    const minerphone::Digest256 digest =
        hasher.hash(static_cast<std::uint32_t>(nonce));
    return writeDigest(env, digest);
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_minerphone_original_nativebridge_Native_sha256dHeaderTriple(
    JNIEnv* env,
    jobject,
    jbyteArray headerBytes,
    jint nonce0,
    jint nonce1,
    jint nonce2
) {
    minerphone::BitcoinHeader header{};
    if (!readHeader(env, headerBytes, header)) {
        return nullptr;
    }

    const minerphone::BitcoinHeaderHasher hasher(header);
    const std::array<minerphone::Digest256, 3> digests = hasher.hashTriple(
        static_cast<std::uint32_t>(nonce0),
        static_cast<std::uint32_t>(nonce1),
        static_cast<std::uint32_t>(nonce2)
    );

    jclass byteArrayClass = env->FindClass("[B");
    if (byteArrayClass == nullptr) {
        return nullptr;
    }

    jobjectArray output = env->NewObjectArray(3, byteArrayClass, nullptr);
    if (output == nullptr) {
        return nullptr;
    }

    for (std::size_t index = 0; index < digests.size(); ++index) {
        jbyteArray item = writeDigest(env, digests[index]);
        if (item != nullptr) {
            env->SetObjectArrayElement(
                output, static_cast<jsize>(index), item
            );
            env->DeleteLocalRef(item);
        }
    }

    return output;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_minerphone_original_nativebridge_Native_sha256dHeaderPair(
    JNIEnv* env,
    jobject,
    jbyteArray headerBytes,
    jint nonce0,
    jint nonce1
) {
    minerphone::BitcoinHeader header{};
    if (!readHeader(env, headerBytes, header)) {
        return nullptr;
    }

    const minerphone::BitcoinHeaderHasher hasher(header);
    const std::array<minerphone::Digest256, 2> digests = hasher.hashPair(
        static_cast<std::uint32_t>(nonce0),
        static_cast<std::uint32_t>(nonce1)
    );

    jclass byteArrayClass = env->FindClass("[B");
    if (byteArrayClass == nullptr) {
        return nullptr;
    }

    jobjectArray output = env->NewObjectArray(2, byteArrayClass, nullptr);
    if (output == nullptr) {
        return nullptr;
    }

    jbyteArray first = writeDigest(env, digests[0]);
    jbyteArray second = writeDigest(env, digests[1]);
    if (first != nullptr && second != nullptr) {
        env->SetObjectArrayElement(output, 0, first);
        env->SetObjectArrayElement(output, 1, second);
    }

    if (first != nullptr) {
        env->DeleteLocalRef(first);
    }
    if (second != nullptr) {
        env->DeleteLocalRef(second);
    }

    return output;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_minerphone_original_nativebridge_Native_gpuAvailable(
    JNIEnv*,
    jobject
) {
    return minerphone::gpuAvailable() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_com_minerphone_original_nativebridge_Native_mineGpu(
    JNIEnv* env,
    jobject,
    jbyteArray headerBytes,
    jint startNonce,
    jint step,
    jint iterations,
    jbyteArray targetBytes
) {
    minerphone::BitcoinHeader header{};
    if (!readHeader(env, headerBytes, header)) {
        return nullptr;
    }

    std::array<std::uint8_t, 32> target{};
    if (!readTarget(env, targetBytes, target)) {
        return nullptr;
    }

    const minerphone::GpuMineResult result = minerphone::gpuMineRange(
        header,
        static_cast<std::uint32_t>(startNonce),
        static_cast<std::uint32_t>(step),
        static_cast<std::uint64_t>(iterations),
        target
    );

    jlongArray output = env->NewLongArray(2);
    if (output == nullptr) {
        return nullptr;
    }

    const jlong values[2] = {
        result.found ? static_cast<jlong>(result.nonce) : -1LL,
        static_cast<jlong>(result.hashes),
    };
    env->SetLongArrayRegion(output, 0, 2, values);
    return output;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_minerphone_original_nativebridge_Native_sha256dHeaderGpu(
    JNIEnv* env,
    jobject,
    jbyteArray headerBytes,
    jint nonce
) {
    minerphone::BitcoinHeader header{};
    if (!readHeader(env, headerBytes, header)) {
        return nullptr;
    }

    minerphone::Digest256 digest{};
    if (!minerphone::gpuHash(
        header,
        static_cast<std::uint32_t>(nonce),
        digest
    )) {
        return nullptr;
    }
    return writeDigest(env, digest);
}
