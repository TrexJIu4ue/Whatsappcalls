#pragma once
#include <jni.h>
#include <memory>
#include <string>
#include <stdexcept>
#include <vector>

inline std::string bytes(JNIEnv *env, jbyteArray input) {
    std::string value(env->GetArrayLength(input), '\0');
    env->GetByteArrayRegion(input, 0, value.size(), reinterpret_cast<jbyte *>(value.data()));
    return value;
}
inline jbyteArray utf8(JNIEnv *env, const std::string &value) {
    auto result = env->NewByteArray(value.size());
    if (result) env->SetByteArrayRegion(result, 0, value.size(), reinterpret_cast<const jbyte *>(value.data()));
    return result;
}
inline void fail(JNIEnv *env, const char *message) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message);
}
