#include <android/NeuralNetworks.h>
#include <android/api-level.h>
#include <dlfcn.h>
#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

// Some NDKs hide API 27/29 declarations when targeting API 24. Use the public
// NNAPI types but resolve every function dynamically, with no link-time imports.
typedef ANeuralNetworksDevice Device;
typedef ANeuralNetworksModel Model;
typedef ANeuralNetworksOperandType Operand;
typedef ANeuralNetworksCompilation Compilation;
typedef ANeuralNetworksExecution Execution;

typedef struct {
    int (*_getDeviceCount)(uint32_t *);
    int (*_getDevice)(uint32_t, Device **);
    int (*Device_getType)(const Device *, int32_t *);
    int (*Device_getName)(const Device *, const char **);
    int (*Model_create)(Model **);
    void (*Model_free)(Model *);
    int (*Model_addOperand)(Model *, const Operand *);
    int (*Model_setOperandValue)(Model *, int32_t, const void *, size_t);
    int (*Model_addOperation)(Model *, ANeuralNetworksOperationType, uint32_t,
                              const uint32_t *, uint32_t, const uint32_t *);
    int (*Model_identifyInputsAndOutputs)(Model *, uint32_t, const uint32_t *,
                                          uint32_t, const uint32_t *);
    int (*Model_relaxComputationFloat32toFloat16)(Model *, bool);
    int (*Model_finish)(Model *);
    int (*Model_getSupportedOperationsForDevices)(const Model *, const Device *const *,
                                                   uint32_t, bool *);
    int (*Compilation_createForDevices)(Model *, const Device *const *, uint32_t, Compilation **);
    int (*Compilation_setPreference)(Compilation *, int32_t);
    int (*Compilation_finish)(Compilation *);
    void (*Compilation_free)(Compilation *);
    int (*Execution_create)(Compilation *, Execution **);
    int (*Execution_setInput)(Execution *, int32_t, const Operand *, const void *, size_t);
    int (*Execution_setOutput)(Execution *, int32_t, const Operand *, void *, size_t);
    int (*Execution_compute)(Execution *);
    void (*Execution_free)(Execution *);
} NnApi;

static bool load_api(void *library, NnApi *api) {
#define LOAD(field) do { \
    api->field = (__typeof__(api->field)) dlsym(library, "ANeuralNetworks" #field); \
    if (!api->field) return false; \
} while (0)
    LOAD(_getDeviceCount);
    LOAD(_getDevice);
    LOAD(Device_getType);
    LOAD(Device_getName);
    LOAD(Model_create);
    LOAD(Model_free);
    LOAD(Model_addOperand);
    LOAD(Model_setOperandValue);
    LOAD(Model_addOperation);
    LOAD(Model_identifyInputsAndOutputs);
    LOAD(Model_relaxComputationFloat32toFloat16);
    LOAD(Model_finish);
    LOAD(Model_getSupportedOperationsForDevices);
    LOAD(Compilation_createForDevices);
    LOAD(Compilation_setPreference);
    LOAD(Compilation_finish);
    LOAD(Compilation_free);
    LOAD(Execution_create);
    LOAD(Execution_setInput);
    LOAD(Execution_setOutput);
    LOAD(Execution_compute);
    LOAD(Execution_free);
#undef LOAD
    return true;
}

enum {
    ROWS = 512, FEATURES = 8, HIDDEN = 16,
    B1_OFFSET = HIDDEN * FEATURES,
    W2_OFFSET = B1_OFFSET + HIDDEN,
    B2_OFFSET = W2_OFFSET + HIDDEN,
    WEIGHTS = B2_OFFSET + 1
};

// One serialized worker owns each handle. NNAPI can retain large constant
// buffers until the model is freed. Never give it pointers into the Java heap.
typedef struct {
    void *library;
    NnApi api;
    Model *model;
    Compilation *compilation;
    const char *device_name;
    float weights[WEIGHTS];
    float features[ROWS * FEATURES];
    float mask[ROWS];
} VocalNpu;

static void release_npu(VocalNpu *npu) {
    if (!npu) return;
    if (npu->compilation) npu->api.Compilation_free(npu->compilation);
    if (npu->model) npu->api.Model_free(npu->model);
    if (npu->library) dlclose(npu->library);
    free(npu);
}

static bool build_model(VocalNpu *npu) {
    enum { INPUT, W1, B1, RELU, HIDDEN_OUT, W2, B2, NONE, LOGITS, MASK };
    static const uint32_t input_shape[] = {ROWS, FEATURES}, w1_shape[] = {HIDDEN, FEATURES};
    static const uint32_t hidden_shape[] = {ROWS, HIDDEN}, w2_shape[] = {1, HIDDEN};
    static const uint32_t b1_shape[] = {HIDDEN}, b2_shape[] = {1}, output_shape[] = {ROWS, 1};
    static const Operand operands[] = {
        [INPUT]      = {ANEURALNETWORKS_TENSOR_FLOAT32, 2, input_shape, 0, 0},
        [W1]         = {ANEURALNETWORKS_TENSOR_FLOAT32, 2, w1_shape, 0, 0},
        [B1]         = {ANEURALNETWORKS_TENSOR_FLOAT32, 1, b1_shape, 0, 0},
        [RELU]       = {ANEURALNETWORKS_INT32, 0, NULL, 0, 0},
        [HIDDEN_OUT] = {ANEURALNETWORKS_TENSOR_FLOAT32, 2, hidden_shape, 0, 0},
        [W2]         = {ANEURALNETWORKS_TENSOR_FLOAT32, 2, w2_shape, 0, 0},
        [B2]         = {ANEURALNETWORKS_TENSOR_FLOAT32, 1, b2_shape, 0, 0},
        [NONE]       = {ANEURALNETWORKS_INT32, 0, NULL, 0, 0},
        [LOGITS]     = {ANEURALNETWORKS_TENSOR_FLOAT32, 2, output_shape, 0, 0},
        [MASK]       = {ANEURALNETWORKS_TENSOR_FLOAT32, 2, output_shape, 0, 0},
    };
    static const int32_t relu = ANEURALNETWORKS_FUSED_RELU, none = ANEURALNETWORKS_FUSED_NONE;
    const uint32_t layer1[] = {INPUT, W1, B1, RELU}, layer2[] = {HIDDEN_OUT, W2, B2, NONE};
    const uint32_t input = INPUT, hidden = HIDDEN_OUT, logits = LOGITS, output = MASK;
    const NnApi *api = &npu->api;
    if (api->Model_create(&npu->model) || !npu->model) return false;
    Model *model = npu->model;
    for (size_t i = 0; i < sizeof(operands) / sizeof(operands[0]); ++i) {
        if (api->Model_addOperand(model, &operands[i])) return false;
    }
    const float *w = npu->weights;
    if (api->Model_setOperandValue(model, W1, w, HIDDEN * FEATURES * sizeof(float)) ||
        api->Model_setOperandValue(model, B1, w + B1_OFFSET, HIDDEN * sizeof(float)) ||
        api->Model_setOperandValue(model, RELU, &relu, sizeof(relu)) ||
        api->Model_setOperandValue(model, W2, w + W2_OFFSET, HIDDEN * sizeof(float)) ||
        api->Model_setOperandValue(model, B2, w + B2_OFFSET, sizeof(float)) ||
        api->Model_setOperandValue(model, NONE, &none, sizeof(none)) ||
        api->Model_addOperation(model, ANEURALNETWORKS_FULLY_CONNECTED, 4, layer1, 1, &hidden) ||
        api->Model_addOperation(model, ANEURALNETWORKS_FULLY_CONNECTED, 4, layer2, 1, &logits) ||
        api->Model_addOperation(model, ANEURALNETWORKS_LOGISTIC, 1, &logits, 1, &output) ||
        api->Model_identifyInputsAndOutputs(model, 1, &input, 1, &output)) return false;
    // Some accelerators support only relaxed precision. Kotlin validates the
    // compiled graph against the FP32 network before accepting any results.
    api->Model_relaxComputationFloat32toFloat16(model, true);
    return api->Model_finish(model) == ANEURALNETWORKS_NO_ERROR;
}

static bool compile_for_accelerator(VocalNpu *npu) {
    const NnApi *api = &npu->api;
    uint32_t count = 0;
    if (api->_getDeviceCount(&count)) return false;
    // Vendor names only influence priority. Device type and complete support
    // on that single device are mandatory. Never compile for a fallback CPU.
    for (int pass = 0; pass < 3; ++pass) {
        for (uint32_t i = 0; i < count; ++i) {
            Device *device = NULL;
            int32_t type;
            const char *name = NULL;
            if (api->_getDevice(i, &device) || !device ||
                api->Device_getType(device, &type) || type != ANEURALNETWORKS_DEVICE_ACCELERATOR ||
                api->Device_getName(device, &name) || !name || !*name) continue;
            int priority = strcasestr(name, "npu") || strcasestr(name, "htp") ? 0 :
                           strcasestr(name, "dsp") ? 1 : 2;
            if (priority != pass) continue;
            const Device *devices[] = {device};
            bool supported[3] = {false};
            if (api->Model_getSupportedOperationsForDevices(npu->model, devices, 1, supported) ||
                !supported[0] || !supported[1] || !supported[2]) continue;
            Compilation *compiled = NULL;
            if (api->Compilation_createForDevices(npu->model, devices, 1, &compiled) || !compiled ||
                api->Compilation_setPreference(compiled, ANEURALNETWORKS_PREFER_SUSTAINED_SPEED) ||
                api->Compilation_finish(compiled)) {
                if (compiled) api->Compilation_free(compiled);
                continue;
            }
            npu->compilation = compiled;
            npu->device_name = name;
            return true;
        }
    }
    return false;
}

JNIEXPORT jlong JNICALL
Java_com_lladlam_melox_playback_karaoke_VocalNpu_create(JNIEnv *env, jobject self,
                                                       jfloatArray weights) {
    (void)self;
    if (!weights || (*env)->GetArrayLength(env, weights) != WEIGHTS ||
        android_get_device_api_level() < 29) return 0;
    VocalNpu *npu = calloc(1, sizeof(*npu));
    if (!npu) return 0;
    (*env)->GetFloatArrayRegion(env, weights, 0, WEIGHTS, npu->weights);
    if ((*env)->ExceptionCheck(env)) {
        release_npu(npu);
        return 0;
    }
    npu->library = dlopen("libneuralnetworks.so", RTLD_NOW);
    if (!npu->library || !load_api(npu->library, &npu->api) ||
        !build_model(npu) || !compile_for_accelerator(npu)) {
        release_npu(npu);
        return 0;
    }
    return (jlong)(intptr_t)npu;
}

JNIEXPORT jstring JNICALL
Java_com_lladlam_melox_playback_karaoke_VocalNpu_name(JNIEnv *env, jobject self, jlong handle) {
    (void)self;
    const VocalNpu *npu = (const VocalNpu *)(intptr_t)handle;
    return (*env)->NewStringUTF(env, npu ? npu->device_name : "");
}

JNIEXPORT jboolean JNICALL
Java_com_lladlam_melox_playback_karaoke_VocalNpu_run(JNIEnv *env, jobject self, jlong handle,
                                                    jfloatArray features, jfloatArray mask) {
    (void)self;
    VocalNpu *npu = (VocalNpu *)(intptr_t)handle;
    if (!npu || !features || !mask || (*env)->GetArrayLength(env, features) != ROWS * FEATURES ||
        (*env)->GetArrayLength(env, mask) != ROWS) return JNI_FALSE;
    (*env)->GetFloatArrayRegion(env, features, 0, ROWS * FEATURES, npu->features);
    if ((*env)->ExceptionCheck(env)) return JNI_FALSE;
    const NnApi *api = &npu->api;
    Execution *execution = NULL;
    bool ok = !api->Execution_create(npu->compilation, &execution) && execution &&
              !api->Execution_setInput(execution, 0, NULL, npu->features, sizeof(npu->features)) &&
              !api->Execution_setOutput(execution, 0, NULL, npu->mask, sizeof(npu->mask)) &&
              !api->Execution_compute(execution);
    if (execution) api->Execution_free(execution);
    if (!ok) return JNI_FALSE;
    (*env)->SetFloatArrayRegion(env, mask, 0, ROWS, npu->mask);
    return (*env)->ExceptionCheck(env) ? JNI_FALSE : JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_lladlam_melox_playback_karaoke_VocalNpu_destroy(JNIEnv *env, jobject self, jlong handle) {
    (void)env;
    (void)self;
    release_npu((VocalNpu *)(intptr_t)handle);
}
