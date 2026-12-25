/* SPDX-License-Identifier: MIT */
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_opengl_GLES20.h"

// GLES20's static initializer calls it; AOSP's is empty too
JNIEXPORT void JNICALL Java_android_opengl_GLES20__1nativeClassInit(JNIEnv *env, jclass class)
{
}
