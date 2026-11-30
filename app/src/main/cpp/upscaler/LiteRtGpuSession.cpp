#include <EGL/egl.h>
#include <GLES3/gl31.h>
#include <dlfcn.h>
#include <jni.h>
#include <android/log.h>

#include <cstring>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>

#include "litert/c/litert_compiled_model.h"
#include "litert/c/litert_environment.h"
#include "litert/c/litert_model.h"
#include "litert/c/litert_options.h"
#include "litert/c/litert_opaque_options.h"
#include "litert/c/litert_tensor_buffer.h"
#include "litert/c/litert_tensor_buffer_requirements.h"

namespace {
#define LITERT_FUNCTIONS(F) \
    F(LiteRtCreateEnvironment) \
    F(LiteRtDestroyEnvironment) \
    F(LiteRtEnvironmentSupportsClGlInterop) \
    F(LiteRtCreateModelFromBuffer) \
    F(LiteRtDestroyModel) \
    F(LiteRtGetModelSubgraph) \
    F(LiteRtGetNumSubgraphInputs) \
    F(LiteRtGetNumSubgraphOutputs) \
    F(LiteRtGetSubgraphInput) \
    F(LiteRtGetSubgraphOutput) \
    F(LiteRtGetRankedTensorType) \
    F(LiteRtCreateOptions) \
    F(LiteRtCreateOpaqueOptions) \
    F(LiteRtDestroyOpaqueOptions) \
    F(LiteRtAddOpaqueOptions) \
    F(LiteRtDestroyOptions) \
    F(LiteRtSetOptionsHardwareAccelerators) \
    F(LiteRtCreateCompiledModel) \
    F(LiteRtDestroyCompiledModel) \
    F(LiteRtCompiledModelIsNonCpuFullyAccelerated) \
    F(LiteRtGetCompiledModelInputBufferRequirements) \
    F(LiteRtGetCompiledModelOutputBufferRequirements) \
    F(LiteRtGetNumTensorBufferRequirementsSupportedBufferTypes) \
    F(LiteRtGetTensorBufferRequirementsSupportedTensorBufferType) \
    F(LiteRtGetTensorBufferRequirementsBufferSize) \
    F(LiteRtGetTensorBufferRequirementsStrides) \
    F(LiteRtCreateTensorBufferFromGlBuffer) \
    F(LiteRtCreateManagedTensorBuffer) \
    F(LiteRtLockTensorBuffer) \
    F(LiteRtUnlockTensorBuffer) \
    F(LiteRtDestroyTensorBuffer) \
    F(LiteRtRunCompiledModel)

void Check(LiteRtStatus status, const char* operation) {
    if (status != kLiteRtStatusOk) {
        throw std::runtime_error(std::string(operation) + " failed (" +
                                 std::to_string(status) + ")");
    }
}

class LiteRtApi {
private:
    void* library_ = nullptr;

public:
#define DECLARE(name) decltype(&::name) name = nullptr;
    LITERT_FUNCTIONS(DECLARE)
#undef DECLARE

    LiteRtApi() {
        library_ = dlopen("libLiteRt.so", RTLD_NOW | RTLD_LOCAL);
        if (!library_) throw std::runtime_error("LiteRT is unavailable for this ABI");
        try {
#define LOAD(name) \
            name = reinterpret_cast<decltype(name)>(dlsym(library_, #name)); \
            if (!name) throw std::runtime_error("Missing LiteRT API: " #name);
            LITERT_FUNCTIONS(LOAD)
#undef LOAD
        } catch (...) {
            dlclose(library_);
            throw;
        }
    }

    // Keep the runtime loaded while its accelerator's process-wide state exists.
    static LiteRtApi& Get() {
        static LiteRtApi api;
        return api;
    }
};

class Session {
private:
    LiteRtApi& api_;
    std::vector<uint8_t> model_bytes_;
    std::string library_dir_;
    std::string gpu_options_ = "precision = " + std::to_string(kLiteRtDelegatePrecisionFp16) + "\n";
    LiteRtEnvironment environment_ = nullptr;
    LiteRtModel model_ = nullptr;
    LiteRtOptions options_ = nullptr;
    LiteRtCompiledModel compiled_ = nullptr;
    LiteRtTensorBuffer input_ = nullptr;
    LiteRtTensorBuffer output_ = nullptr;
    GLuint buffers_[2] = {};
    size_t packed_sizes_[2] = {};
    bool staged_[2] = {};
    bool gl_interop_ = false;

public:
    explicit Session(LiteRtApi& api) : api_(api) {}

    ~Session() {
        if (compiled_) api_.LiteRtDestroyCompiledModel(compiled_);
        if (output_) api_.LiteRtDestroyTensorBuffer(output_);
        if (input_) api_.LiteRtDestroyTensorBuffer(input_);
        glDeleteBuffers(2, buffers_);
        if (options_) api_.LiteRtDestroyOptions(options_);
        if (model_) api_.LiteRtDestroyModel(model_);
        if (environment_) api_.LiteRtDestroyEnvironment(environment_);
    }

    void Initialize(std::vector<uint8_t> bytes, std::string library_dir,
                    int width, int height, int scale) {
        model_bytes_ = std::move(bytes);
        library_dir_ = std::move(library_dir);
        LiteRtEnvOption env_options[3] = {};
        env_options[0].tag = kLiteRtEnvOptionTagRuntimeLibraryDir;
        env_options[0].value.type = kLiteRtAnyTypeString;
        env_options[0].value.str_value = library_dir_.c_str();
        env_options[1].tag = kLiteRtEnvOptionTagEglDisplay;
        env_options[1].value.type = kLiteRtAnyTypeVoidPtr;
        env_options[1].value.ptr_value = eglGetCurrentDisplay();
        env_options[2].tag = kLiteRtEnvOptionTagEglContext;
        env_options[2].value.type = kLiteRtAnyTypeVoidPtr;
        env_options[2].value.ptr_value = eglGetCurrentContext();
        Check(api_.LiteRtCreateEnvironment(3, env_options, &environment_), "Create environment");
        Check(api_.LiteRtCreateModelFromBuffer(environment_, model_bytes_.data(),
                                              model_bytes_.size(), &model_), "Load model");
        LiteRtSubgraph graph = nullptr;
        LiteRtParamIndex inputs = 0, outputs = 0;
        Check(api_.LiteRtGetModelSubgraph(model_, 0, &graph), "Get graph");
        Check(api_.LiteRtGetNumSubgraphInputs(graph, &inputs), "Get inputs");
        Check(api_.LiteRtGetNumSubgraphOutputs(graph, &outputs), "Get outputs");
        if (inputs != 1 || outputs != 1) throw std::runtime_error("Expected one RGB input and output");
        LiteRtTensor input_tensor = nullptr, output_tensor = nullptr;
        LiteRtRankedTensorType input_type = {}, output_type = {};
        Check(api_.LiteRtGetSubgraphInput(graph, 0, &input_tensor), "Get input");
        Check(api_.LiteRtGetSubgraphOutput(graph, 0, &output_tensor), "Get output");
        Check(api_.LiteRtGetRankedTensorType(input_tensor, &input_type), "Get input shape");
        Check(api_.LiteRtGetRankedTensorType(output_tensor, &output_type), "Get output shape");
        ValidateShape(input_type, width, height);
        ValidateShape(output_type, width * scale, height * scale);
        Check(api_.LiteRtCreateOptions(&options_), "Create options");
        Check(api_.LiteRtSetOptionsHardwareAccelerators(options_, kLiteRtHwAcceleratorGpu), "Select GPU");
        // LiteRT 2.3 GPU options use a TOML payload; the session owns this string.
        LiteRtOpaqueOptions gpu_options = nullptr;
        Check(api_.LiteRtCreateOpaqueOptions("gpu_options", gpu_options_.data(), [](void*) {}, &gpu_options), "Create FP16 options");
        const auto options_status = api_.LiteRtAddOpaqueOptions(options_, gpu_options);
        if (options_status != kLiteRtStatusOk) api_.LiteRtDestroyOpaqueOptions(gpu_options);
        Check(options_status, "Set GPU FP16 precision");
        Check(api_.LiteRtCreateCompiledModel(environment_, model_, options_, &compiled_), "Compile for GPU");
        bool fully_accelerated = false;
        Check(api_.LiteRtCompiledModelIsNonCpuFullyAccelerated(compiled_, &fully_accelerated), "Check GPU delegation");
        if (!fully_accelerated) throw std::runtime_error("Model is not fully delegated to GPU");
        __android_log_print(ANDROID_LOG_INFO, "LiteRtGpuSession", "FP16 requested; model fully GPU delegated");
        Check(api_.LiteRtEnvironmentSupportsClGlInterop(environment_, &gl_interop_), "Check GPU buffer interoperability");
        LiteRtTensorBufferRequirements input_req = nullptr, output_req = nullptr;
        Check(api_.LiteRtGetCompiledModelInputBufferRequirements(compiled_, 0, 0, &input_req), "Get input requirements");
        Check(api_.LiteRtGetCompiledModelOutputBufferRequirements(compiled_, 0, 0, &output_req), "Get output requirements");
        glGenBuffers(2, buffers_);
        CreateBuffer(input_type, input_req, 0, &input_);
        CreateBuffer(output_type, output_req, 1, &output_);
        __android_log_print(ANDROID_LOG_INFO, "LiteRtGpuSession", "GPU frame transfer: %s",
                            staged_[0] || staged_[1] ? "staged OpenCL buffers" : "shared OpenCL/OpenGL buffers");
    }

    void GetBuffers(jint* ids) const {
        ids[0] = static_cast<jint>(buffers_[0]);
        ids[1] = static_cast<jint>(buffers_[1]);
    }

    void Run() {
        glFinish();
        if (staged_[0]) UploadInput();
        Check(api_.LiteRtRunCompiledModel(compiled_, 0, 1, &input_, 1, &output_), "Run GPU model");
        if (staged_[1]) DownloadOutput();
    }

private:
    static void ValidateShape(const LiteRtRankedTensorType& type, int width, int height) {
        const auto& layout = type.layout;
        if (type.element_type != kLiteRtElementTypeFloat32 || layout.rank != 4 ||
            layout.has_strides || layout.dimensions[0] != 1 ||
            layout.dimensions[1] != height || layout.dimensions[2] != width ||
            layout.dimensions[3] != 3) {
            throw std::runtime_error("Model does not match the configured NHWC float RGB shape");
        }
    }

    void CreateBuffer(const LiteRtRankedTensorType& type,
                      LiteRtTensorBufferRequirements requirements, size_t index,
                      LiteRtTensorBuffer* buffer) {
        int count = 0;
        Check(api_.LiteRtGetNumTensorBufferRequirementsSupportedBufferTypes(requirements, &count), "Get buffer types");
        int gl_type_index = -1;
        int cl_type_index = -1;
        for (int i = 0; i < count; ++i) {
            LiteRtTensorBufferType buffer_type;
            Check(api_.LiteRtGetTensorBufferRequirementsSupportedTensorBufferType(requirements, i, &buffer_type), "Get buffer type");
            if (buffer_type == kLiteRtTensorBufferTypeGlBuffer) gl_type_index = i;
            if (buffer_type == kLiteRtTensorBufferTypeOpenClBufferPacked) cl_type_index = i;
        }
        const int type_index = gl_interop_ && gl_type_index >= 0 ? gl_type_index : cl_type_index;
        if (type_index < 0) throw std::runtime_error("GPU model does not accept packed GL or OpenCL buffers");
        staged_[index] = type_index != gl_type_index;
        int num_strides = 0;
        const uint32_t* strides = nullptr;
        Check(api_.LiteRtGetTensorBufferRequirementsStrides(requirements, &num_strides, &strides), "Get strides");
        // The GPU backend reports one storage stride per supported buffer type.
        // A zero stride denotes packed NHWC, not PHWC4 storage.
        if (num_strides != 0 && (num_strides != count || strides[type_index] != 0)) {
            throw std::runtime_error("GPU buffer is not packed NHWC");
        }
        size_t size = 0;
        Check(api_.LiteRtGetTensorBufferRequirementsBufferSize(requirements, &size), "Get buffer size");
        const size_t packed_size = static_cast<size_t>(type.layout.dimensions[1]) * type.layout.dimensions[2] * 3 * sizeof(float);
        if (size < packed_size || size > 64 * 1024 * 1024) throw std::runtime_error("Invalid GPU buffer size");
        packed_sizes_[index] = packed_size;
        glBindBuffer(GL_SHADER_STORAGE_BUFFER, buffers_[index]);
        glBufferData(GL_SHADER_STORAGE_BUFFER, static_cast<GLsizeiptr>(size), nullptr, GL_DYNAMIC_COPY);
        if (glGetError() != GL_NO_ERROR) throw std::runtime_error("Cannot allocate GPU buffer");
        if (staged_[index]) {
            Check(api_.LiteRtCreateManagedTensorBuffer(environment_, kLiteRtTensorBufferTypeOpenClBufferPacked,
                  &type, size, buffer), "Create packed OpenCL buffer");
        } else {
            Check(api_.LiteRtCreateTensorBufferFromGlBuffer(environment_, &type,
                  GL_SHADER_STORAGE_BUFFER, buffers_[index], size, 0, nullptr, buffer), "Wrap GL buffer");
        }
    }

    // Drivers without CL/GL sharing need host staging for transfers; inference stays on the GPU.
    void UploadInput() {
        void* destination = nullptr;
        Check(api_.LiteRtLockTensorBuffer(input_, &destination, kLiteRtTensorBufferLockModeWrite), "Lock GPU input");
        glBindBuffer(GL_SHADER_STORAGE_BUFFER, buffers_[0]);
        const void* source = glMapBufferRange(GL_SHADER_STORAGE_BUFFER, 0,
                                            static_cast<GLsizeiptr>(packed_sizes_[0]), GL_MAP_READ_BIT);
        if (!source) {
            api_.LiteRtUnlockTensorBuffer(input_);
            throw std::runtime_error("Cannot map GL input for GPU transfer");
        }
        std::memcpy(destination, source, packed_sizes_[0]);
        const bool intact = glUnmapBuffer(GL_SHADER_STORAGE_BUFFER) == GL_TRUE;
        Check(api_.LiteRtUnlockTensorBuffer(input_), "Upload GPU input");
        if (!intact) throw std::runtime_error("GL input became invalid during GPU transfer");
    }

    void DownloadOutput() {
        void* source = nullptr;
        Check(api_.LiteRtLockTensorBuffer(output_, &source, kLiteRtTensorBufferLockModeRead), "Download GPU output");
        glBindBuffer(GL_SHADER_STORAGE_BUFFER, buffers_[1]);
        glBufferSubData(GL_SHADER_STORAGE_BUFFER, 0, static_cast<GLsizeiptr>(packed_sizes_[1]), source);
        const GLenum error = glGetError();
        Check(api_.LiteRtUnlockTensorBuffer(output_), "Unlock GPU output");
        if (error != GL_NO_ERROR) throw std::runtime_error("Cannot upload GPU output to GL buffer");
    }
};

void ThrowJava(JNIEnv* env, const std::exception& error) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), error.what());
}
}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_futo_platformplayer_upscaler_LiteRtGpuSession_nativeCreate(
    JNIEnv* env, jobject, jbyteArray model, jstring library_dir, jint width, jint height, jint scale) {
    try {
        const jsize length = env->GetArrayLength(model);
        std::vector<uint8_t> bytes(length);
        env->GetByteArrayRegion(model, 0, length, reinterpret_cast<jbyte*>(bytes.data()));
        if (env->ExceptionCheck()) return 0;
        const char* chars = env->GetStringUTFChars(library_dir, nullptr);
        if (!chars) return 0;
        std::string directory(chars);
        env->ReleaseStringUTFChars(library_dir, chars);
        auto session = std::make_unique<Session>(LiteRtApi::Get());
        session->Initialize(std::move(bytes), std::move(directory), width, height, scale);
        return reinterpret_cast<jlong>(session.release());
    } catch (const std::exception& error) {
        ThrowJava(env, error);
        return 0;
    }
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_futo_platformplayer_upscaler_LiteRtGpuSession_nativeBuffers(JNIEnv* env, jobject, jlong handle) {
    jint ids[2];
    reinterpret_cast<Session*>(handle)->GetBuffers(ids);
    jintArray result = env->NewIntArray(2);
    if (result) env->SetIntArrayRegion(result, 0, 2, ids);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_futo_platformplayer_upscaler_LiteRtGpuSession_nativeRun(JNIEnv* env, jobject, jlong handle) {
    try {
        reinterpret_cast<Session*>(handle)->Run();
    } catch (const std::exception& error) {
        ThrowJava(env, error);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_futo_platformplayer_upscaler_LiteRtGpuSession_nativeRelease(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<Session*>(handle);
}
