/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLMediaCodec.h"
#include "src/api-impl-jni/util.h"
#include "src/slots/media.h"
#include "jni_calls.h"

#include "app.h"
#include "media_codecs.h"
#include "media_service.h"

struct codec {
	struct atl_app *app;
	pthread_mutex_t lock;      // a call against the app's end; Java keeps the calls apart
	struct media_codec *media; // NULL once the app ended
	struct codec *next;
};

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER; // codecs; taken before a codec's
static struct codec *codecs;

JNIEXPORT jobjectArray JNICALL Java_android_atl_ATLMediaCodec_types(JNIEnv *env, jclass class)
{
	const struct media_codec_type *types;
	int n = media_codec_types(&types);
	jobjectArray array = (*env)->NewObjectArray(env, 2 * n, jc_class(env, JC_CLASS_String), NULL);
	for (int i = 0; array && i < 2 * n; i++) {
		jstring string = _JSTRING(i % 2 ? types[i / 2].mime : types[i / 2].name);
		if (!string)
			return NULL;
		(*env)->SetObjectArrayElement(env, array, i, string);
		(*env)->DeleteLocalRef(env, string);
	}
	return array;
}

JNIEXPORT jlong JNICALL Java_android_atl_ATLMediaCodec_nativeOpen(JNIEnv *env, jclass class, jstring mime, jint rate, jint channels, jbyteArray csd)
{
	jsize size = csd ? (*env)->GetArrayLength(env, csd) : 0;
	jbyte *bytes = size ? (*env)->GetByteArrayElements(env, csd, NULL) : NULL;
	if (size && !bytes)
		return 0;
	const char *chars = (*env)->GetStringUTFChars(env, mime, NULL);
	if (!chars) {
		if (bytes)
			(*env)->ReleaseByteArrayElements(env, csd, bytes, JNI_ABORT);
		return 0;
	}
	struct media_codec *media = media_codec_open(chars, rate, channels, bytes, size);
	(*env)->ReleaseStringUTFChars(env, mime, chars);
	if (bytes)
		(*env)->ReleaseByteArrayElements(env, csd, bytes, JNI_ABORT);
	if (!media)
		return 0;

	struct codec *codec = calloc(1, sizeof(*codec));
	if (!codec)
		abort();
	codec->app = atl_app_current();
	codec->media = media;
	pthread_mutex_init(&codec->lock, NULL);
	pthread_mutex_lock(&lock);
	bool ended = media_service_app_ended(codec->app);
	if (!ended) {
		codec->next = codecs;
		codecs = codec;
	}
	pthread_mutex_unlock(&lock);
	if (ended) {
		media_codec_close(media);
		pthread_mutex_destroy(&codec->lock);
		free(codec);
		return 0;
	}
	return _INTPTR(codec);
}

JNIEXPORT jint JNICALL Java_android_atl_ATLMediaCodec_nativeSend(JNIEnv *env, jclass class, jlong handle, jobject packet, jint offset, jint size,
                                                                jlong pts_us)
{
	struct codec *codec = _PTR(handle);
	const char *data = (*env)->GetDirectBufferAddress(env, packet);
	pthread_mutex_lock(&codec->lock);
	enum media_codec_result result = codec->media ? media_codec_send(codec->media, data + offset, size, pts_us) : MEDIA_CODEC_OK;
	pthread_mutex_unlock(&codec->lock);
	return result;
}

JNIEXPORT jint JNICALL Java_android_atl_ATLMediaCodec_nativeReceive(JNIEnv *env, jclass class, jlong handle, jobject pcm, jlongArray answer)
{
	struct codec *codec = _PTR(handle);
	void *data = (*env)->GetDirectBufferAddress(env, pcm);
	size_t capacity = (*env)->GetDirectBufferCapacity(env, pcm);
	struct media_codec_frames frames;
	pthread_mutex_lock(&codec->lock);
	enum media_codec_result result = codec->media ? media_codec_receive(codec->media, data, capacity, &frames) : MEDIA_CODEC_WAIT;
	pthread_mutex_unlock(&codec->lock);
	if (result == MEDIA_CODEC_OK) {
		jlong values[] = {frames.frames, frames.pts_us, frames.rate, frames.channels};
		(*env)->SetLongArrayRegion(env, answer, 0, 4, values);
	}
	return result;
}

JNIEXPORT void JNICALL Java_android_atl_ATLMediaCodec_nativeDrain(JNIEnv *env, jclass class, jlong handle)
{
	struct codec *codec = _PTR(handle);
	pthread_mutex_lock(&codec->lock);
	if (codec->media)
		media_codec_drain(codec->media);
	pthread_mutex_unlock(&codec->lock);
}

JNIEXPORT void JNICALL Java_android_atl_ATLMediaCodec_nativeFlush(JNIEnv *env, jclass class, jlong handle)
{
	struct codec *codec = _PTR(handle);
	pthread_mutex_lock(&codec->lock);
	if (codec->media)
		media_codec_flush(codec->media);
	pthread_mutex_unlock(&codec->lock);
}

JNIEXPORT void JNICALL Java_android_atl_ATLMediaCodec_nativeClose(JNIEnv *env, jclass class, jlong handle)
{
	struct codec *codec = _PTR(handle);
	pthread_mutex_lock(&lock);
	struct codec **at = &codecs;
	while (*at != codec)
		at = &(*at)->next;
	*at = codec->next;
	pthread_mutex_unlock(&lock);
	if (codec->media)
		media_codec_close(codec->media);
	pthread_mutex_destroy(&codec->lock);
	free(codec);
}

void media_codecs_app_end(struct atl_app *app)
{
	pthread_mutex_lock(&lock);
	for (struct codec *codec = codecs; codec; codec = codec->next) {
		if (codec->app != app)
			continue;
		pthread_mutex_lock(&codec->lock);
		if (codec->media)
			media_codec_close(codec->media);
		codec->media = NULL;
		pthread_mutex_unlock(&codec->lock);
	}
	pthread_mutex_unlock(&lock);
}

#ifdef ATL_TEST_HOOKS
#include "src/api-impl-jni/generated_headers/android_atl_ATLTestHooks.h"

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_openMediaCodecs(JNIEnv *env, jclass class)
{
	int open = 0;
	pthread_mutex_lock(&lock);
	for (struct codec *codec = codecs; codec; codec = codec->next)
		open += codec->media != NULL;
	pthread_mutex_unlock(&lock);
	return open;
}
#endif
