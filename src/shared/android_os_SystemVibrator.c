/* SPDX-License-Identifier: MIT */
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "jni_calls.h"
#include "src/api-impl-jni/generated_headers/android_os_SystemVibrator.h"

#include "device_hooks.h"
#include "vibrator_service.h"

JNIEXPORT jboolean JNICALL Java_android_os_SystemVibrator_nativeHasVibrator(JNIEnv *env, jclass class)
{
	return atl_device_vibrator_present();
}

JNIEXPORT jboolean JNICALL Java_android_os_SystemVibrator_nativeHasAmplitudeControl(JNIEnv *env, jclass class)
{
	return atl_device_vibrator_amplitude_control();
}

JNIEXPORT void JNICALL Java_android_os_SystemVibrator_nativeVibrate(JNIEnv *env, jclass class, jobject owner, jlong token, jintArray effects,
                                                                     jint strength, jlongArray timings, jintArray amplitudes, jint repeat,
                                                                     jboolean one_shot, jboolean scaled, jint default_amplitude)
{
	struct vibration vibration = {
		.n_effects = (*env)->GetArrayLength(env, effects),
		.strength = strength,
		.n = (*env)->GetArrayLength(env, timings),
		.repeat = repeat,
		.one_shot = one_shot,
		.scaled = scaled,
		.default_amplitude = default_amplitude,
	};
	if (vibration.n_effects > VIBRATOR_SERVICE_EFFECTS
	    || (*env)->GetArrayLength(env, amplitudes) != vibration.n) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IllegalArgumentException), "effects or amplitudes that don't fit");
		return;
	}
	(*env)->GetIntArrayRegion(env, effects, 0, vibration.n_effects, vibration.effects);
	struct atl_app *app = owner ? _PTR(jc_get_ATLLoadedApp_native_app(env, owner)) : NULL;
	jlong *timing_elements = (*env)->GetLongArrayElements(env, timings, NULL);
	if (!timing_elements)
		return;
	jint *amplitude_elements = (*env)->GetIntArrayElements(env, amplitudes, NULL);
	if (!amplitude_elements) {
		(*env)->ReleaseLongArrayElements(env, timings, timing_elements, JNI_ABORT);
		return;
	}
	vibration.timings = timing_elements;
	vibration.amplitudes = amplitude_elements;
	vibrator_service_vibrate(app, token, &vibration);
	(*env)->ReleaseIntArrayElements(env, amplitudes, amplitude_elements, JNI_ABORT);
	(*env)->ReleaseLongArrayElements(env, timings, timing_elements, JNI_ABORT);
}

JNIEXPORT void JNICALL Java_android_os_SystemVibrator_nativeCancel(JNIEnv *env, jclass class, jlong token)
{
	vibrator_service_cancel(token);
}
