#include "gpu_miner.hpp"

#include <EGL/egl.h>
#include <GLES3/gl31.h>
#include <android/log.h>
#include <dlfcn.h>
#include <sys/system_properties.h>

#include <array>
#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <mutex>

namespace minerphone {
namespace {

constexpr const char* kLogTag = "MinerPhoneGPU";

// Minimal OpenCL declarations. The Android NDK does not ship OpenCL headers,
// and devices expose the driver as a runtime library, so only the handle
// types, constants and entry points used here are declared and resolved
// with dlsym. Handles are only passed back to the same functions.
using cl_platform_id = void*;
using cl_device_id = void*;
using cl_context = void*;
using cl_command_queue = void*;
using cl_mem = void*;
using cl_program = void*;
using cl_kernel = void*;
using cl_int = std::int32_t;
using cl_uint = std::uint32_t;
using cl_ulong = std::uint64_t;
using cl_bool = cl_uint;
using cl_device_type = cl_ulong;
using cl_mem_flags = cl_ulong;
using cl_queue_properties = std::intptr_t;
using cl_platform_info = cl_uint;
using cl_device_info = cl_uint;
using cl_program_info = cl_uint;

constexpr cl_int kClSuccess = 0;
constexpr cl_device_type kClDeviceTypeGpu = (1ULL << 2);
constexpr cl_mem_flags kClMemReadOnly = (1ULL << 1);
constexpr cl_mem_flags kClMemWriteOnly = (1ULL << 0);
constexpr cl_bool kClTrue = 1;
constexpr cl_bool kClFalse = 0;
constexpr cl_device_info kClDeviceName = 0x102B;
constexpr cl_device_info kClDeviceMaxComputeUnits = 0x1002;
constexpr cl_program_info kClProgramBuildLog = 0x1183;

using FnGetPlatformIDs = cl_int (*)(cl_uint, cl_platform_id*, cl_uint*);
using FnGetDeviceIDs = cl_int (*)(
    cl_platform_id, cl_device_type, cl_uint, cl_device_id*, cl_uint*);
using FnGetDeviceInfo = cl_int (*)(
    cl_device_id, cl_device_info, std::size_t, void*, std::size_t*);
using FnCreateContext = cl_context (*)(
    const std::intptr_t*, cl_uint, const cl_device_id*, void*, void*, cl_int*);
using FnCreateQueueWithProperties = cl_command_queue (*)(
    cl_context, cl_device_id, const cl_queue_properties*, cl_int*);
using FnCreateQueue = cl_command_queue (*)(
    cl_context, cl_device_id, cl_ulong, cl_int*);
using FnCreateBuffer = cl_mem (*)(
    cl_context, cl_mem_flags, std::size_t, void*, cl_int*);
using FnCreateProgramWithSource = cl_program (*)(
    cl_context, cl_uint, const char**, const std::size_t*, cl_int*);
using FnBuildProgram = cl_int (*)(
    cl_program, cl_uint, const cl_device_id*, const char*, void*, void*);
using FnGetProgramBuildInfo = cl_int (*)(
    cl_program, cl_device_id, cl_program_info, std::size_t, void*, std::size_t*);
using FnCreateKernel = cl_kernel (*)(cl_program, const char*, cl_int*);
using FnSetKernelArg = cl_int (*)(cl_kernel, cl_uint, std::size_t, const void*);
using FnEnqueueNDRangeKernel = cl_int (*)(
    cl_command_queue, cl_kernel, cl_uint, const std::size_t*,
    const std::size_t*, const std::size_t*, cl_uint, const void*, void*);
using FnEnqueueWriteBuffer = cl_int (*)(
    cl_command_queue, cl_mem, cl_bool, std::size_t, std::size_t,
    const void*, cl_uint, const void*, void*);
using FnEnqueueReadBuffer = cl_int (*)(
    cl_command_queue, cl_mem, cl_bool, std::size_t, std::size_t,
    void*, cl_uint, const void*, void*);
using FnFinish = cl_int (*)(cl_command_queue);
using FnReleaseMemObject = cl_int (*)(cl_mem);
using FnReleaseKernel = cl_int (*)(cl_kernel);
using FnReleaseProgram = cl_int (*)(cl_program);
using FnReleaseCommandQueue = cl_int (*)(cl_command_queue);
using FnReleaseContext = cl_int (*)(cl_context);

struct OpenClApi {
    FnGetPlatformIDs getPlatformIds = nullptr;
    FnGetDeviceIDs getDeviceIds = nullptr;
    FnGetDeviceInfo getDeviceInfo = nullptr;
    FnCreateContext createContext = nullptr;
    FnCreateQueueWithProperties createQueueWithProperties = nullptr;
    FnCreateQueue createQueue = nullptr;
    FnCreateBuffer createBuffer = nullptr;
    FnCreateProgramWithSource createProgramWithSource = nullptr;
    FnBuildProgram buildProgram = nullptr;
    FnGetProgramBuildInfo getProgramBuildInfo = nullptr;
    FnCreateKernel createKernel = nullptr;
    FnSetKernelArg setKernelArg = nullptr;
    FnEnqueueNDRangeKernel enqueueNdRangeKernel = nullptr;
    FnEnqueueWriteBuffer enqueueWriteBuffer = nullptr;
    FnEnqueueReadBuffer enqueueReadBuffer = nullptr;
    FnFinish finish = nullptr;
    FnReleaseMemObject releaseMemObject = nullptr;
    FnReleaseKernel releaseKernel = nullptr;
    FnReleaseProgram releaseProgram = nullptr;
    FnReleaseCommandQueue releaseCommandQueue = nullptr;
    FnReleaseContext releaseContext = nullptr;
};

const char* kKernelSource = R"CLC(
__constant uint K[64] = {
    0x428a2f98u, 0x71374491u, 0xb5c0fbcfu, 0xe9b5dba5u,
    0x3956c25bu, 0x59f111f1u, 0x923f82a4u, 0xab1c5ed5u,
    0xd807aa98u, 0x12835b01u, 0x243185beu, 0x550c7dc3u,
    0x72be5d74u, 0x80deb1feu, 0x9bdc06a7u, 0xc19bf174u,
    0xe49b69c1u, 0xefbe4786u, 0x0fc19dc6u, 0x240ca1ccu,
    0x2de92c6fu, 0x4a7484aau, 0x5cb0a9dcu, 0x76f988dau,
    0x983e5152u, 0xa831c66du, 0xb00327c8u, 0xbf597fc7u,
    0xc6e00bf3u, 0xd5a79147u, 0x06ca6351u, 0x14292967u,
    0x27b70a85u, 0x2e1b2138u, 0x4d2c6dfcU, 0x53380d13u,
    0x650a7354u, 0x766a0abbu, 0x81c2c92eu, 0x92722c85u,
    0xa2bfe8a1u, 0xa81a664bu, 0xc24b8b70u, 0xc76c51a3u,
    0xd192e819u, 0xd6990624u, 0xf40e3585u, 0x106aa070u,
    0x19a4c116u, 0x1e376c08u, 0x2748774cu, 0x34b0bcb5u,
    0x391c0cb3u, 0x4ed8aa4au, 0x5b9cca4fu, 0x682e6ff3u,
    0x748f82eeu, 0x78a5636fu, 0x84c87814u, 0x8cc70208u,
    0x90befffau, 0xa4506cebu, 0xbef9a3f7u, 0xc67178f2u
};

typedef struct { uint s[8]; } State;
typedef struct { uint w[16]; } Block;

inline uint rotr32(uint x, uint n) {
    return (x >> n) | (x << (32u - n));
}

State compress(State st, Block blk) {
    uint w[16];
#pragma unroll
    for (int i = 0; i < 16; ++i) {
        w[i] = blk.w[i];
    }
    uint a = st.s[0];
    uint b = st.s[1];
    uint c = st.s[2];
    uint d = st.s[3];
    uint e = st.s[4];
    uint f = st.s[5];
    uint g = st.s[6];
    uint h = st.s[7];
#pragma unroll
    for (int t = 0; t < 64; ++t) {
        uint wt;
        if (t < 16) {
            wt = w[t];
        } else {
            uint x15 = w[(t - 15) & 15];
            uint s0 = rotr32(x15, 7) ^ rotr32(x15, 18) ^ (x15 >> 3);
            uint x2 = w[(t - 2) & 15];
            uint s1 = rotr32(x2, 17) ^ rotr32(x2, 19) ^ (x2 >> 10);
            wt = w[t & 15] + s0 + w[(t - 7) & 15] + s1;
            w[t & 15] = wt;
        }
        uint s1sum = rotr32(e, 6) ^ rotr32(e, 11) ^ rotr32(e, 25);
        uint ch = (e & f) ^ (~e & g);
        uint t1 = h + s1sum + ch + K[t] + wt;
        uint s0sum = rotr32(a, 2) ^ rotr32(a, 13) ^ rotr32(a, 22);
        uint maj = (a & b) ^ (a & c) ^ (b & c);
        uint t2 = s0sum + maj;
        h = g;
        g = f;
        f = e;
        e = d + t1;
        d = c;
        c = b;
        b = a;
        a = t1 + t2;
    }
    st.s[0] += a;
    st.s[1] += b;
    st.s[2] += c;
    st.s[3] += d;
    st.s[4] += e;
    st.s[5] += f;
    st.s[6] += g;
    st.s[7] += h;
    return st;
}

__kernel void sha256d_mine(
    __global const uint* input,
    __global const uint* target,
    uint startNonce,
    uint step,
    uint count,
    int modeHash,
    __global int* outFound,
    __global uint* outDigest
) {
    uint gid = (uint)get_global_id(0);
    if (gid >= count) {
        return;
    }
    uint nonce = startNonce + gid * step;
    uint swapped =
        (nonce << 24) | ((nonce >> 8) & 0xff00u) |
        ((nonce << 8) & 0xff0000u) | (nonce >> 24);

    State state;
#pragma unroll
    for (int i = 0; i < 8; ++i) {
        state.s[i] = input[i];
    }
    Block block;
    block.w[0] = input[8];
    block.w[1] = input[9];
    block.w[2] = input[10];
    block.w[3] = swapped;
    block.w[4] = 0x80000000u;
#pragma unroll
    for (int i = 5; i < 15; ++i) {
        block.w[i] = 0;
    }
    block.w[15] = 640;
    state = compress(state, block);

    Block second;
#pragma unroll
    for (int i = 0; i < 8; ++i) {
        second.w[i] = state.s[i];
    }
    second.w[8] = 0x80000000u;
#pragma unroll
    for (int i = 9; i < 15; ++i) {
        second.w[i] = 0;
    }
    second.w[15] = 256;
    State out;
    out.s[0] = 0x6a09e667u;
    out.s[1] = 0xbb67ae85u;
    out.s[2] = 0x3c6ef372u;
    out.s[3] = 0xa54ff53au;
    out.s[4] = 0x510e527fu;
    out.s[5] = 0x9b05688cu;
    out.s[6] = 0x1f83d9abu;
    out.s[7] = 0x5be0cd19u;
    out = compress(out, second);

    if (modeHash != 0) {
        if (gid == 0) {
#pragma unroll
            for (int i = 0; i < 8; ++i) {
                outDigest[i] = out.s[i];
            }
        }
        return;
    }

    int meets = 1;
#pragma unroll
    for (int i = 0; i < 8; ++i) {
        const uint word = out.s[7 - i];
        const uint wordBe = (word >> 24) | ((word >> 8) & 0x0000ff00u) |
            ((word << 8) & 0x00ff0000u) | (word << 24);
        if (wordBe < target[i]) {
            break;
        }
        if (wordBe > target[i]) {
            meets = 0;
            break;
        }
    }
    if (meets != 0) {
        atomic_min(outFound, (int)gid);
    }
}
)CLC";

// OpenGL ES 3.1 compute fallback, used when libOpenCL.so is not loadable
// from the app namespace (common on Android 15 vendor-partition devices).
const char* kGlesKernelSource = R"GLSL(
#version 310 es
precision highp int;
precision highp uint;
layout(local_size_x = 256) in;
layout(std430, binding = 0) buffer InputBuf { uint words[11]; } inp;
layout(std430, binding = 1) buffer TargetBuf { uint words[8]; } tgt;
layout(std430, binding = 2) buffer FoundBuf { int value; } found;
layout(std430, binding = 3) buffer DigestBuf { uint words[8]; } dig;
uniform uint uStart;
uniform uint uStep;
uniform uint uCount;
uniform int uMode;
struct State { uint s[8]; };
struct Block { uint w[16]; };
uint rotr32(uint x, uint n) {
    return (x >> n) | (x << (32u - n));
}
void compress(inout State st, Block blk) {
    const uint K[64] = uint[](
        0x428a2f98u, 0x71374491u, 0xb5c0fbcfu, 0xe9b5dba5u,
        0x3956c25bu, 0x59f111f1u, 0x923f82a4u, 0xab1c5ed5u,
        0xd807aa98u, 0x12835b01u, 0x243185beu, 0x550c7dc3u,
        0x72be5d74u, 0x80deb1feu, 0x9bdc06a7u, 0xc19bf174u,
        0xe49b69c1u, 0xefbe4786u, 0x0fc19dc6u, 0x240ca1ccu,
        0x2de92c6fu, 0x4a7484aau, 0x5cb0a9dcu, 0x76f988dau,
        0x983e5152u, 0xa831c66du, 0xb00327c8u, 0xbf597fc7u,
        0xc6e00bf3u, 0xd5a79147u, 0x06ca6351u, 0x14292967u,
        0x27b70a85u, 0x2e1b2138u, 0x4d2c6dfcU, 0x53380d13u,
        0x650a7354u, 0x766a0abbu, 0x81c2c92eu, 0x92722c85u,
        0xa2bfe8a1u, 0xa81a664bu, 0xc24b8b70u, 0xc76c51a3u,
        0xd192e819u, 0xd6990624u, 0xf40e3585u, 0x106aa070u,
        0x19a4c116u, 0x1e376c08u, 0x2748774cu, 0x34b0bcb5u,
        0x391c0cb3u, 0x4ed8aa4au, 0x5b9cca4fu, 0x682e6ff3u,
        0x748f82eeu, 0x78a5636fu, 0x84c87814u, 0x8cc70208u,
        0x90befffau, 0xa4506cebu, 0xbef9a3f7u, 0xc67178f2u
    );
    uint w[16];
    for (int i = 0; i < 16; ++i) {
        w[i] = blk.w[i];
    }
    uint a = st.s[0];
    uint b = st.s[1];
    uint c = st.s[2];
    uint d = st.s[3];
    uint e = st.s[4];
    uint f = st.s[5];
    uint g = st.s[6];
    uint h = st.s[7];
    for (int t = 0; t < 64; ++t) {
        uint wt;
        if (t < 16) {
            wt = w[t];
        } else {
            uint x15 = w[(t - 15) & 15];
            uint s0 = rotr32(x15, 7u) ^ rotr32(x15, 18u) ^ (x15 >> 3);
            uint x2 = w[(t - 2) & 15];
            uint s1 = rotr32(x2, 17u) ^ rotr32(x2, 19u) ^ (x2 >> 10);
            wt = w[t & 15] + s0 + w[(t - 7) & 15] + s1;
            w[t & 15] = wt;
        }
        uint s1sum = rotr32(e, 6u) ^ rotr32(e, 11u) ^ rotr32(e, 25u);
        uint ch = (e & f) ^ (~e & g);
        uint t1 = h + s1sum + ch + K[t] + wt;
        uint s0sum = rotr32(a, 2u) ^ rotr32(a, 13u) ^ rotr32(a, 22u);
        uint maj = (a & b) ^ (a & c) ^ (b & c);
        uint t2 = s0sum + maj;
        h = g;
        g = f;
        f = e;
        e = d + t1;
        d = c;
        c = b;
        b = a;
        a = t1 + t2;
    }
    st.s[0] += a;
    st.s[1] += b;
    st.s[2] += c;
    st.s[3] += d;
    st.s[4] += e;
    st.s[5] += f;
    st.s[6] += g;
    st.s[7] += h;
}
void main() {
    uint gid = gl_GlobalInvocationID.x;
    if (gid >= uCount) {
        return;
    }
    uint nonce = uStart + gid * uStep;
    uint swapped =
        (nonce << 24) | ((nonce >> 8) & 0xff00u) |
        ((nonce << 8) & 0xff0000u) | (nonce >> 24);
    State state;
    for (int i = 0; i < 8; ++i) {
        state.s[i] = inp.words[i];
    }
    Block block;
    block.w[0] = inp.words[8];
    block.w[1] = inp.words[9];
    block.w[2] = inp.words[10];
    block.w[3] = swapped;
    block.w[4] = 0x80000000u;
    for (int i = 5; i < 15; ++i) {
        block.w[i] = 0u;
    }
    block.w[15] = 640u;
    compress(state, block);
    Block second;
    for (int i = 0; i < 8; ++i) {
        second.w[i] = state.s[i];
    }
    second.w[8] = 0x80000000u;
    for (int i = 9; i < 15; ++i) {
        second.w[i] = 0u;
    }
    second.w[15] = 256u;
    State result;
    result.s[0] = 0x6a09e667u;
    result.s[1] = 0xbb67ae85u;
    result.s[2] = 0x3c6ef372u;
    result.s[3] = 0xa54ff53au;
    result.s[4] = 0x510e527fu;
    result.s[5] = 0x9b05688cu;
    result.s[6] = 0x1f83d9abu;
    result.s[7] = 0x5be0cd19u;
    compress(result, second);
    if (uMode != 0) {
        if (gid == 0u) {
            for (int i = 0; i < 8; ++i) {
                dig.words[i] = result.s[i];
            }
        }
        return;
    }
    int meets = 1;
    for (int i = 0; i < 8; ++i) {
        uint word = result.s[7 - i];
        uint wordBe = (word >> 24u) | ((word >> 8u) & 0x0000ff00u) |
            ((word << 8u) & 0x00ff0000u) | (word << 24u);
        if (wordBe < tgt.words[i]) {
            break;
        }
        if (wordBe > tgt.words[i]) {
            meets = 0;
            break;
        }
    }
    if (meets != 0) {
        atomicMin(found.value, int(gid));
    }
}
)GLSL";

enum class GpuBackend { None, OpenCl, GLES };

struct GpuState {
    OpenClApi api;
    cl_platform_id platform = nullptr;
    cl_device_id device = nullptr;
    cl_context context = nullptr;
    cl_command_queue queue = nullptr;
    cl_program program = nullptr;
    cl_kernel kernel = nullptr;
    cl_mem stateBuffer = nullptr;
    cl_mem targetBuffer = nullptr;
    cl_mem foundBuffer = nullptr;
    cl_mem digestBuffer = nullptr;
    GpuBackend backend = GpuBackend::None;
    EGLDisplay eglDisplay = EGL_NO_DISPLAY;
    EGLContext eglContext = EGL_NO_CONTEXT;
    EGLSurface eglSurface = EGL_NO_SURFACE;
    GLuint glProgram = 0;
    GLuint glBuffers[4]{};
    GLint glUniformStart = -1;
    GLint glUniformStep = -1;
    GLint glUniformCount = -1;
    GLint glUniformMode = -1;
    bool ready = false;
};

GpuState& gpuState() {
    static GpuState state;
    return state;
}

std::mutex& gpuMutex() {
    static std::mutex mutex;
    return mutex;
}

void logInfo(const char* message) {
    __android_log_print(ANDROID_LOG_INFO, kLogTag, "%s", message);
}

void logError(const char* what, cl_int error) {
    __android_log_print(
        ANDROID_LOG_ERROR, kLogTag, "%s failed: %d", what, error);
}

template <typename T>
bool loadSymbol(void* library, const char* name, T& out) {
    out = reinterpret_cast<T>(dlsym(library, name));
    if (out == nullptr) {
        __android_log_print(
            ANDROID_LOG_ERROR, kLogTag, "missing OpenCL symbol: %s", name);
        return false;
    }
    return true;
}

bool loadApi(OpenClApi& api) {
    void* library = dlopen("libOpenCL.so", RTLD_NOW);
    if (library == nullptr) {
        __android_log_print(
            ANDROID_LOG_ERROR, kLogTag, "dlopen libOpenCL.so: %s", dlerror());
        dlerror();
        library = dlopen("/vendor/lib64/libOpenCL.so", RTLD_NOW);
    }
    if (library == nullptr) {
        __android_log_print(
            ANDROID_LOG_ERROR,
            kLogTag,
            "dlopen vendor libOpenCL.so: %s",
            dlerror());
        dlerror();
        library = dlopen("/system/lib64/libOpenCL.so", RTLD_NOW);
    }
    if (library == nullptr) {
        __android_log_print(
            ANDROID_LOG_ERROR,
            kLogTag,
            "dlopen system libOpenCL.so: %s",
            dlerror());
        dlerror();
        logInfo("libOpenCL.so not loadable");
        return false;
    }
    bool ok = true;
    ok &= loadSymbol(library, "clGetPlatformIDs", api.getPlatformIds);
    ok &= loadSymbol(library, "clGetDeviceIDs", api.getDeviceIds);
    ok &= loadSymbol(library, "clGetDeviceInfo", api.getDeviceInfo);
    ok &= loadSymbol(library, "clCreateContext", api.createContext);
    api.createQueueWithProperties = reinterpret_cast<FnCreateQueueWithProperties>(
        dlsym(library, "clCreateCommandQueueWithProperties"));
    api.createQueue = reinterpret_cast<FnCreateQueue>(
        dlsym(library, "clCreateCommandQueue"));
    if (api.createQueueWithProperties == nullptr &&
        api.createQueue == nullptr) {
        logError("queue creation symbol", -1);
        ok = false;
    }
    ok &= loadSymbol(library, "clCreateBuffer", api.createBuffer);
    ok &= loadSymbol(
        library, "clCreateProgramWithSource", api.createProgramWithSource);
    ok &= loadSymbol(library, "clBuildProgram", api.buildProgram);
    ok &= loadSymbol(
        library, "clGetProgramBuildInfo", api.getProgramBuildInfo);
    ok &= loadSymbol(library, "clCreateKernel", api.createKernel);
    ok &= loadSymbol(library, "clSetKernelArg", api.setKernelArg);
    ok &= loadSymbol(
        library, "clEnqueueNDRangeKernel", api.enqueueNdRangeKernel);
    ok &= loadSymbol(library, "clEnqueueWriteBuffer", api.enqueueWriteBuffer);
    ok &= loadSymbol(library, "clEnqueueReadBuffer", api.enqueueReadBuffer);
    ok &= loadSymbol(library, "clFinish", api.finish);
    ok &= loadSymbol(library, "clReleaseMemObject", api.releaseMemObject);
    ok &= loadSymbol(library, "clReleaseKernel", api.releaseKernel);
    ok &= loadSymbol(library, "clReleaseProgram", api.releaseProgram);
    ok &= loadSymbol(
        library, "clReleaseCommandQueue", api.releaseCommandQueue);
    ok &= loadSymbol(library, "clReleaseContext", api.releaseContext);
    return ok;
}

bool createBuffer(
    GpuState& state,
    std::size_t bytes,
    cl_mem_flags flags,
    cl_mem& out
) {
    cl_int error = kClSuccess;
    out = state.api.createBuffer(state.context, flags, bytes, nullptr, &error);
    if (error != kClSuccess || out == nullptr) {
        logError("clCreateBuffer", error);
        return false;
    }
    return true;
}

bool tryOpenCl() {
    GpuState& state = gpuState();
    if (!loadApi(state.api)) {
        return false;
    }
    const OpenClApi& api = state.api;

    cl_uint platformCount = 0;
    cl_int error = api.getPlatformIds(0, nullptr, &platformCount);
    if (error != kClSuccess || platformCount == 0) {
        logError("clGetPlatformIDs", error);
        return false;
    }
    std::array<cl_platform_id, 8> platforms{};
    const cl_uint platformSlots =
        platformCount < platforms.size() ? platformCount : platforms.size();
    error = api.getPlatformIds(platformSlots, platforms.data(), nullptr);
    if (error != kClSuccess) {
        logError("clGetPlatformIDs(list)", error);
        return false;
    }
    for (cl_uint i = 0; i < platformSlots && state.device == nullptr; ++i) {
        cl_uint deviceCount = 0;
        error = api.getDeviceIds(
            platforms[i], kClDeviceTypeGpu, 0, nullptr, &deviceCount);
        if (error == kClSuccess && deviceCount > 0) {
            state.platform = platforms[i];
            error = api.getDeviceIds(
                state.platform, kClDeviceTypeGpu, 1, &state.device, nullptr);
            if (error != kClSuccess) {
                logError("clGetDeviceIDs(gpu)", error);
                return false;
            }
        }
    }
    if (state.device == nullptr) {
        logInfo("no OpenCL GPU device");
        return false;
    }

    char name[128]{};
    std::size_t nameSize = 0;
    api.getDeviceInfo(
        state.device, kClDeviceName, sizeof(name), name, &nameSize);
    cl_uint computeUnits = 0;
    api.getDeviceInfo(
        state.device,
        kClDeviceMaxComputeUnits,
        sizeof(computeUnits),
        &computeUnits,
        nullptr);
    __android_log_print(
        ANDROID_LOG_INFO,
        kLogTag,
        "device=%s computeUnits=%u",
        name,
        computeUnits);

    error = kClSuccess;
    state.context = api.createContext(
        nullptr, 1, &state.device, nullptr, nullptr, &error);
    if (error != kClSuccess || state.context == nullptr) {
        logError("clCreateContext", error);
        return false;
    }

    error = kClSuccess;
    if (api.createQueueWithProperties != nullptr) {
        const cl_queue_properties properties[2] = {0, 0};
        state.queue = api.createQueueWithProperties(
            state.context, state.device, properties, &error);
    } else {
        state.queue = api.createQueue(state.context, state.device, 0, &error);
    }
    if (error != kClSuccess || state.queue == nullptr) {
        logError("clCreateCommandQueue", error);
        return false;
    }

    const std::size_t sourceLength = std::strlen(kKernelSource);
    const char* source = kKernelSource;
    error = kClSuccess;
    state.program = api.createProgramWithSource(
        state.context, 1, &source, &sourceLength, &error);
    if (error != kClSuccess || state.program == nullptr) {
        logError("clCreateProgramWithSource", error);
        return false;
    }
    error = api.buildProgram(state.program, 1, &state.device, nullptr, nullptr, nullptr);
    if (error != kClSuccess) {
        std::array<char, 4096> log{};
        std::size_t logSize = 0;
        api.getProgramBuildInfo(
            state.program,
            state.device,
            kClProgramBuildLog,
            log.size(),
            log.data(),
            &logSize);
        __android_log_print(
            ANDROID_LOG_ERROR, kLogTag, "kernel build failed: %s", log.data());
        logError("clBuildProgram", error);
        return false;
    }
    error = kClSuccess;
    state.kernel = api.createKernel(state.program, "sha256d_mine", &error);
    if (error != kClSuccess || state.kernel == nullptr) {
        logError("clCreateKernel", error);
        return false;
    }

    bool ok = true;
    ok &= createBuffer(state, 11 * sizeof(cl_uint), kClMemReadOnly, state.stateBuffer);
    ok &= createBuffer(state, 8 * sizeof(cl_uint), kClMemReadOnly, state.targetBuffer);
    ok &= createBuffer(state, sizeof(cl_int), kClMemWriteOnly, state.foundBuffer);
    ok &= createBuffer(state, 8 * sizeof(cl_uint), kClMemWriteOnly, state.digestBuffer);
    if (!ok) {
        return false;
    }
    state.backend = GpuBackend::OpenCl;
    state.ready = true;
    logInfo("OpenCL GPU ready");
    return true;
}

bool drainGlErrors() {
    bool ok = true;
    while (true) {
        const GLenum error = glGetError();
        if (error == GL_NO_ERROR) {
            break;
        }
        ok = false;
        __android_log_print(
            ANDROID_LOG_ERROR, kLogTag, "gl error 0x%x", error);
    }
    return ok;
}

bool makeGlesCurrent(GpuState& state) {
    if (eglMakeCurrent(
        state.eglDisplay,
        state.eglSurface,
        state.eglSurface,
        state.eglContext) != EGL_TRUE) {
        __android_log_print(
            ANDROID_LOG_ERROR,
            kLogTag,
            "eglMakeCurrent failed: 0x%x",
            eglGetError());
        return false;
    }
    return true;
}

void unbindGlesContext(GpuState& state) {
    eglMakeCurrent(
        state.eglDisplay,
        EGL_NO_SURFACE,
        EGL_NO_SURFACE,
        EGL_NO_CONTEXT);
}

bool tryGles() {
    char sdkText[16]{};
    __system_property_get("ro.build.version.sdk", sdkText);
    const int sdk = std::atoi(sdkText);
    if (sdk < 21) {
        __android_log_print(
            ANDROID_LOG_INFO,
            kLogTag,
            "GLES compute needs API 21+, device is %d",
            sdk);
        return false;
    }
    GpuState& state = gpuState();
    state.eglDisplay = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (state.eglDisplay == EGL_NO_DISPLAY) {
        __android_log_print(
            ANDROID_LOG_ERROR,
            kLogTag,
            "eglGetDisplay failed: 0x%x",
            eglGetError());
        return false;
    }
    if (eglInitialize(state.eglDisplay, nullptr, nullptr) != EGL_TRUE) {
        __android_log_print(
            ANDROID_LOG_ERROR,
            kLogTag,
            "eglInitialize failed: 0x%x",
            eglGetError());
        return false;
    }
    if (eglBindAPI(EGL_OPENGL_ES_API) != EGL_TRUE) {
        __android_log_print(
            ANDROID_LOG_ERROR,
            kLogTag,
            "eglBindAPI failed: 0x%x",
            eglGetError());
        return false;
    }
    const EGLint configAttribs[] = {
        EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL_RED_SIZE, 8,
        EGL_GREEN_SIZE, 8,
        EGL_BLUE_SIZE, 8,
        EGL_ALPHA_SIZE, 8,
        EGL_DEPTH_SIZE, 0,
        EGL_STENCIL_SIZE, 0,
        EGL_NONE,
    };
    EGLConfig config = nullptr;
    EGLint configCount = 0;
    if (eglChooseConfig(
        state.eglDisplay,
        configAttribs,
        &config,
        1,
        &configCount) != EGL_TRUE || configCount < 1) {
        __android_log_print(
            ANDROID_LOG_ERROR,
            kLogTag,
            "eglChooseConfig failed: 0x%x",
            eglGetError());
        return false;
    }
    // 0x30FB is EGL_CONTEXT_MINOR_VERSION.
    const EGLint contextAttribs[] = {
        EGL_CONTEXT_CLIENT_VERSION, 3,
        0x30FB, 1,
        EGL_NONE,
    };
    state.eglContext = eglCreateContext(
        state.eglDisplay, config, EGL_NO_CONTEXT, contextAttribs);
    if (state.eglContext == EGL_NO_CONTEXT) {
        __android_log_print(
            ANDROID_LOG_ERROR,
            kLogTag,
            "eglCreateContext(ES3.1) failed: 0x%x",
            eglGetError());
        return false;
    }
    const EGLint surfaceAttribs[] = {
        EGL_WIDTH, 1,
        EGL_HEIGHT, 1,
        EGL_NONE,
    };
    state.eglSurface = eglCreatePbufferSurface(
        state.eglDisplay, config, surfaceAttribs);
    if (state.eglSurface == EGL_NO_SURFACE) {
        __android_log_print(
            ANDROID_LOG_ERROR,
            kLogTag,
            "eglCreatePbufferSurface failed: 0x%x",
            eglGetError());
        return false;
    }
    if (!makeGlesCurrent(state)) {
        return false;
    }
    const char* version = reinterpret_cast<const char*>(
        glGetString(GL_VERSION));
    const char* renderer = reinterpret_cast<const char*>(
        glGetString(GL_RENDERER));
    __android_log_print(
        ANDROID_LOG_INFO,
        kLogTag,
        "GLES version=%s renderer=%s",
        version != nullptr ? version : "?",
        renderer != nullptr ? renderer : "?");

    GLuint shader = glCreateShader(GL_COMPUTE_SHADER);
    glShaderSource(shader, 1, &kGlesKernelSource, nullptr);
    glCompileShader(shader);
    GLint compiled = GL_FALSE;
    glGetShaderiv(shader, GL_COMPILE_STATUS, &compiled);
    if (compiled != GL_TRUE) {
        std::array<char, 4096> shaderLog{};
        GLsizei logSize = 0;
        glGetShaderInfoLog(
            shader, sizeof(shaderLog), &logSize, shaderLog.data());
        __android_log_print(
            ANDROID_LOG_ERROR,
            kLogTag,
            "GLES shader compile failed: %s",
            shaderLog.data());
        unbindGlesContext(state);
        return false;
    }
    state.glProgram = glCreateProgram();
    glAttachShader(state.glProgram, shader);
    glLinkProgram(state.glProgram);
    glDetachShader(state.glProgram, shader);
    glDeleteShader(shader);
    GLint linked = GL_FALSE;
    glGetProgramiv(state.glProgram, GL_LINK_STATUS, &linked);
    if (linked != GL_TRUE) {
        std::array<char, 4096> programLog{};
        GLsizei logSize = 0;
        glGetProgramInfoLog(
            state.glProgram, sizeof(programLog), &logSize, programLog.data());
        __android_log_print(
            ANDROID_LOG_ERROR,
            kLogTag,
            "GLES program link failed: %s",
            programLog.data());
        unbindGlesContext(state);
        return false;
    }
    glUseProgram(state.glProgram);
    state.glUniformStart = glGetUniformLocation(state.glProgram, "uStart");
    state.glUniformStep = glGetUniformLocation(state.glProgram, "uStep");
    state.glUniformCount = glGetUniformLocation(state.glProgram, "uCount");
    state.glUniformMode = glGetUniformLocation(state.glProgram, "uMode");
    const std::size_t bufferSizes[4] = {
        11 * sizeof(cl_uint),
        8 * sizeof(cl_uint),
        sizeof(cl_int),
        8 * sizeof(cl_uint),
    };
    glGenBuffers(4, state.glBuffers);
    for (cl_uint i = 0; i < 4; ++i) {
        glBindBuffer(GL_SHADER_STORAGE_BUFFER, state.glBuffers[i]);
        glBufferData(
            GL_SHADER_STORAGE_BUFFER,
            bufferSizes[i],
            nullptr,
            GL_DYNAMIC_DRAW);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, i, state.glBuffers[i]);
    }
    glBindBuffer(GL_SHADER_STORAGE_BUFFER, 0);
    const bool ok = drainGlErrors();
    unbindGlesContext(state);
    if (!ok) {
        return false;
    }
    state.backend = GpuBackend::GLES;
    state.ready = true;
    logInfo("GLES compute GPU ready");
    return true;
}

bool ensureInitialized() {
    GpuState& state = gpuState();
    if (state.ready) {
        return true;
    }
    if (tryOpenCl()) {
        return true;
    }
    if (tryGles()) {
        return true;
    }
    logInfo("no usable GPU backend (OpenCL and GLES compute on this device)");
    return false;
}

std::array<std::uint32_t, 11> inputWords(const BitcoinHeader& header) {
    Sha256State mid = sha256Init();
    sha256Update(mid, header.data(), 64);
    std::array<std::uint32_t, 11> words{};
    for (std::size_t i = 0; i < 8; ++i) {
        words[i] = mid.words[i];
    }
    for (std::size_t i = 0; i < 3; ++i) {
        const std::uint8_t* tail = header.data() + 64 + i * 4;
        words[8 + i] = (static_cast<std::uint32_t>(tail[0]) << 24U) |
                       (static_cast<std::uint32_t>(tail[1]) << 16U) |
                       (static_cast<std::uint32_t>(tail[2]) << 8U) |
                       static_cast<std::uint32_t>(tail[3]);
    }
    return words;
}

std::array<std::uint32_t, 8> targetWords(
    const std::array<std::uint8_t, 32>& target
) {
    std::array<std::uint32_t, 8> words{};
    for (std::size_t i = 0; i < 8; ++i) {
        const std::uint8_t* word = target.data() + i * 4;
        words[i] = (static_cast<std::uint32_t>(word[0]) << 24U) |
                   (static_cast<std::uint32_t>(word[1]) << 16U) |
                   (static_cast<std::uint32_t>(word[2]) << 8U) |
                   static_cast<std::uint32_t>(word[3]);
    }
    return words;
}

constexpr int kBufState = 0;
constexpr int kBufTarget = 1;
constexpr int kBufFound = 2;
constexpr int kBufDigest = 3;

bool enqueueWrite(
    GpuState& state,
    int bufferIndex,
    std::size_t bytes,
    const void* host) {
    if (state.backend == GpuBackend::GLES) {
        if (!makeGlesCurrent(state)) {
            return false;
        }
        glBindBuffer(
            GL_SHADER_STORAGE_BUFFER, state.glBuffers[bufferIndex]);
        glBufferSubData(GL_SHADER_STORAGE_BUFFER, 0, bytes, host);
        glBindBuffer(GL_SHADER_STORAGE_BUFFER, 0);
        const bool ok = drainGlErrors();
        unbindGlesContext(state);
        return ok;
    }
    const cl_mem buffers[4] = {
        state.stateBuffer,
        state.targetBuffer,
        state.foundBuffer,
        state.digestBuffer,
    };
    const cl_int error = state.api.enqueueWriteBuffer(
        state.queue, buffers[bufferIndex], kClTrue, 0, bytes, host,
        0, nullptr, nullptr);
    if (error != kClSuccess) {
        logError("clEnqueueWriteBuffer", error);
        return false;
    }
    return true;
}

bool enqueueRead(
    GpuState& state,
    int bufferIndex,
    std::size_t bytes,
    void* host) {
    if (state.backend == GpuBackend::GLES) {
        if (!makeGlesCurrent(state)) {
            return false;
        }
        glBindBuffer(
            GL_SHADER_STORAGE_BUFFER, state.glBuffers[bufferIndex]);
        glFinish();
        void* mapped = glMapBufferRange(
            GL_SHADER_STORAGE_BUFFER,
            0,
            static_cast<GLintptr>(bytes),
            GL_MAP_READ_BIT);
        if (mapped != nullptr) {
            std::memcpy(host, mapped, bytes);
            glUnmapBuffer(GL_SHADER_STORAGE_BUFFER);
        } else {
            __android_log_print(
                ANDROID_LOG_ERROR, kLogTag, "glMapBufferRange failed");
            glBindBuffer(GL_SHADER_STORAGE_BUFFER, 0);
            drainGlErrors();
            unbindGlesContext(state);
            return false;
        }
        glBindBuffer(GL_SHADER_STORAGE_BUFFER, 0);
        const bool ok = drainGlErrors();
        unbindGlesContext(state);
        return ok;
    }
    const cl_mem buffers[4] = {
        state.stateBuffer,
        state.targetBuffer,
        state.foundBuffer,
        state.digestBuffer,
    };
    const cl_int error = state.api.enqueueReadBuffer(
        state.queue, buffers[bufferIndex], kClTrue, 0, bytes, host,
        0, nullptr, nullptr);
    if (error != kClSuccess) {
        logError("clEnqueueReadBuffer", error);
        return false;
    }
    return true;
}

bool dispatch(
    GpuState& state,
    std::uint32_t startNonce,
    std::uint32_t step,
    std::uint32_t count,
    cl_int modeHash) {
    if (state.backend == GpuBackend::GLES) {
        if (!makeGlesCurrent(state)) {
            return false;
        }
        if (state.glUniformStart < 0 || state.glUniformStep < 0 ||
            state.glUniformCount < 0 || state.glUniformMode < 0) {
            __android_log_print(
                ANDROID_LOG_ERROR, kLogTag, "GLES kernel uniforms missing");
            unbindGlesContext(state);
            return false;
        }
        glUseProgram(state.glProgram);
        glUniform1ui(state.glUniformStart, startNonce);
        glUniform1ui(state.glUniformStep, step);
        glUniform1ui(state.glUniformCount, count);
        glUniform1i(state.glUniformMode, modeHash);
        const GLuint workgroups = (count + 255U) / 256U;
        glDispatchCompute(workgroups, 1, 1);
        glMemoryBarrier(
            GL_SHADER_STORAGE_BARRIER_BIT | GL_BUFFER_UPDATE_BARRIER_BIT);
        glFinish();
        const bool ok = drainGlErrors();
        unbindGlesContext(state);
        return ok;
    }
    const OpenClApi& api = state.api;
    cl_int error = kClSuccess;
    error |= api.setKernelArg(state.kernel, 0, sizeof(cl_mem), &state.stateBuffer);
    error |= api.setKernelArg(state.kernel, 1, sizeof(cl_mem), &state.targetBuffer);
    error |= api.setKernelArg(state.kernel, 2, sizeof(startNonce), &startNonce);
    error |= api.setKernelArg(state.kernel, 3, sizeof(step), &step);
    error |= api.setKernelArg(state.kernel, 4, sizeof(count), &count);
    error |= api.setKernelArg(state.kernel, 5, sizeof(modeHash), &modeHash);
    error |= api.setKernelArg(state.kernel, 6, sizeof(cl_mem), &state.foundBuffer);
    error |= api.setKernelArg(state.kernel, 7, sizeof(cl_mem), &state.digestBuffer);
    if (error != kClSuccess) {
        logError("clSetKernelArg", error);
        return false;
    }
    const std::size_t localSize = 256;
    const std::size_t globalSize =
        ((count + localSize - 1) / localSize) * localSize;
    error = api.enqueueNdRangeKernel(
        state.queue,
        state.kernel,
        1,
        nullptr,
        &globalSize,
        &localSize,
        0,
        nullptr,
        nullptr);
    if (error != kClSuccess) {
        logError("clEnqueueNDRangeKernel", error);
        return false;
    }
    error = api.finish(state.queue);
    if (error != kClSuccess) {
        logError("clFinish", error);
        return false;
    }
    return true;
}

constexpr std::uint32_t kChunkSize = 1U << 20;

}  // namespace

bool gpuAvailable() {
    std::lock_guard<std::mutex> lock(gpuMutex());
    return ensureInitialized();
}

bool gpuHash(
    const BitcoinHeader& header,
    std::uint32_t nonce,
    Digest256& digest
) {
    std::lock_guard<std::mutex> lock(gpuMutex());
    if (!ensureInitialized()) {
        return false;
    }
    GpuState& state = gpuState();
    const auto words = inputWords(header);
    const std::array<std::uint8_t, 32> zeroTarget{};
    const auto targets = targetWords(zeroTarget);
    if (!enqueueWrite(state, kBufState, words.size() * sizeof(cl_uint), words.data())) {
        return false;
    }
    if (!enqueueWrite(state, kBufTarget, targets.size() * sizeof(cl_uint), targets.data())) {
        return false;
    }
    if (!dispatch(state, nonce, 1, 1, 1)) {
        return false;
    }
    std::array<std::uint32_t, 8> digestWords{};
    if (!enqueueRead(state, kBufDigest, digestWords.size() * sizeof(cl_uint), digestWords.data())) {
        return false;
    }
    for (std::size_t i = 0; i < 8; ++i) {
        digest[i * 4] = static_cast<std::uint8_t>((digestWords[i] >> 24U) & 0xffU);
        digest[i * 4 + 1] = static_cast<std::uint8_t>((digestWords[i] >> 16U) & 0xffU);
        digest[i * 4 + 2] = static_cast<std::uint8_t>((digestWords[i] >> 8U) & 0xffU);
        digest[i * 4 + 3] = static_cast<std::uint8_t>(digestWords[i] & 0xffU);
    }
    return true;
}

GpuMineResult gpuMineRange(
    const BitcoinHeader& header,
    std::uint32_t startNonce,
    std::uint32_t step,
    std::uint64_t iterations,
    const std::array<std::uint8_t, 32>& target
) {
    std::lock_guard<std::mutex> lock(gpuMutex());
    GpuMineResult result;
    if (!ensureInitialized()) {
        return result;
    }
    GpuState& state = gpuState();
    const auto words = inputWords(header);
    const auto targets = targetWords(target);
    if (!enqueueWrite(state, kBufState, words.size() * sizeof(cl_uint), words.data())) {
        return result;
    }
    if (!enqueueWrite(state, kBufTarget, targets.size() * sizeof(cl_uint), targets.data())) {
        return result;
    }

    std::uint64_t processed = 0;
    while (processed < iterations) {
        const std::uint64_t remaining = iterations - processed;
        const std::uint32_t chunk = remaining < kChunkSize
            ? static_cast<std::uint32_t>(remaining)
            : kChunkSize;
        // INT_MAX sentinel: atomicMin in the kernels keeps the smallest
        // matching index, so "not found" must stay above every index.
        const cl_int notFound = 2147483647;
        if (!enqueueWrite(state, kBufFound, sizeof(notFound), &notFound)) {
            return result;
        }
        const std::uint32_t chunkStart = static_cast<std::uint32_t>(
            startNonce + processed * step);
        if (!dispatch(state, chunkStart, step, chunk, 0)) {
            return result;
        }
        cl_int foundIndex = -1;
        if (!enqueueRead(state, kBufFound, sizeof(foundIndex), &foundIndex)) {
            return result;
        }
        processed += chunk;
        result.hashes = processed;
        if (foundIndex >= 0 &&
            foundIndex < static_cast<cl_int>(chunk)) {
            result.found = true;
            result.nonce = chunkStart +
                static_cast<std::uint32_t>(foundIndex) * step;
            return result;
        }
    }
    return result;
}

}  // namespace minerphone
