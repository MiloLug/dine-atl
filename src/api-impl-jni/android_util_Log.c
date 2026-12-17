/* //device/libs/android_runtime/android_util_Log.cpp
**
** Copyright 2006, The Android Open Source Project
**
** Licensed under the Apache License, Version 2.0 (the "License");
** you may not use this file except in compliance with the License.
** You may obtain a copy of the License at
**
**     http://www.apache.org/licenses/LICENSE-2.0
**
** Unless required by applicable law or agreed to in writing, software
** distributed under the License is distributed on an "AS IS" BASIS,
** WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
** See the License for the specific language governing permissions and
** limitations under the License.
**
** From core/jni/android_util_Log.cpp at android-security-10.0.0_r75, ported to C for dine-atl.
*/

#include <jni.h>

#include "jni_calls.h"
#include "src/api-impl-jni/generated_headers/android_util_Log.h"
#include "src/api-impl-jni/util.h"

JNIEXPORT jboolean JNICALL Java_android_util_Log_native_1is_1loggable(JNIEnv *env, jclass clazz, jint priority,
                                                                      jstring tag)
{
	if (!tag)
		return JNI_FALSE;

	const char *chars = (*env)->GetStringUTFChars(env, tag, NULL);
	if (!chars)
		return JNI_FALSE;

	jboolean result = __android_log_is_loggable(priority, chars, ANDROID_LOG_INFO) != 0;

	(*env)->ReleaseStringUTFChars(env, tag, chars);
	return result;
}

JNIEXPORT jint JNICALL Java_android_util_Log_println_1native(JNIEnv *env, jclass clazz, jint bufID, jint priority,
                                                             jstring tagObj, jstring msgObj)
{
	if (!msgObj) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_NullPointerException), "println needs a message");
		return -1;
	}

	if (bufID < 0 || bufID >= LOG_ID_MAX) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_NullPointerException), "bad bufID");
		return -1;
	}

	const char *tag = NULL;
	if (tagObj) {
		tag = (*env)->GetStringUTFChars(env, tagObj, NULL);
		if (!tag)
			return -1;
	}

	int res = -1;
	const char *msg = (*env)->GetStringUTFChars(env, msgObj, NULL);
	if (msg) {
		res = __android_log_buf_write(bufID, priority, tag, msg);
		(*env)->ReleaseStringUTFChars(env, msgObj, msg);
	}
	if (tag)
		(*env)->ReleaseStringUTFChars(env, tagObj, tag);
	return res;
}
