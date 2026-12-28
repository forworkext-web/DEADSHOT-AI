#include <jni.h>
#include <cstdint>
#include <cstring>
#include "rnnoise.h"

namespace {
constexpr int kRnnoiseFrameSize = 480;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_deadshot_ai_core_media_CreatorRnnoiseNative_nativeCreate(
    JNIEnv*, jobject) {
    DenoiseState* state = rnnoise_create(nullptr);
    return reinterpret_cast<jlong>(state);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_deadshot_ai_core_media_CreatorRnnoiseNative_nativeProcessFrame(
    JNIEnv* env, jobject, jlong handle, jfloatArray input, jfloatArray output) {
    auto* state = reinterpret_cast<DenoiseState*>(handle);
    if (state == nullptr || input == nullptr || output == nullptr ||
        env->GetArrayLength(input) != kRnnoiseFrameSize ||
        env->GetArrayLength(output) != kRnnoiseFrameSize) {
        return JNI_FALSE;
    }

    jfloat samples[kRnnoiseFrameSize];
    env->GetFloatArrayRegion(input, 0, kRnnoiseFrameSize, samples);
    if (env->ExceptionCheck()) return JNI_FALSE;
    rnnoise_process_frame(state, samples, samples);
    env->SetFloatArrayRegion(output, 0, kRnnoiseFrameSize, samples);
    return env->ExceptionCheck() ? JNI_FALSE : JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_deadshot_ai_core_media_CreatorRnnoiseNative_nativeDestroy(
    JNIEnv*, jobject, jlong handle) {
    auto* state = reinterpret_cast<DenoiseState*>(handle);
    if (state != nullptr) rnnoise_destroy(state);
}
