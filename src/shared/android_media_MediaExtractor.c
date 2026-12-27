/*
 * Portions Copyright 2012 The Android Open Source Project, from frameworks/av
 * media/libstagefright/NuMediaExtractor.cpp at android-16.0.0_r4, Apache License 2.0; see
 * licensing/AOSP.md.
 */
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_media_MediaExtractor.h"
#include "src/api-impl-jni/util.h"
#include "src/slots/media.h"
#include "jni_calls.h"

#include "app.h"
#include "media_extractors.h"
#include "media_service.h"

struct track {
	struct media_track *media; // NULL: not selected
	struct media_sample sample; // the next one, when it is there
	bool there, ended;
	int turn; // tracks are selected in this order
};

struct extractor {
	struct atl_app *app;
	pthread_mutex_t lock;          // a call against the app's end; Java keeps the calls apart
	struct media_extractor *media; // NULL once the app ended, under both locks
	const struct media_track_format *formats;
	int n; // 0 once the app ended
	struct track *tracks;
	int turns;
	struct extractor *next;
};

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER; // extractors; taken before an extractor's
static struct extractor *extractors;

static void close_media(struct extractor *extractor)
{
	for (int i = 0; i < extractor->n; i++)
		if (extractor->tracks[i].media)
			media_track_close(extractor->tracks[i].media);
	extractor->n = 0;
	if (extractor->media)
		media_extractor_close(extractor->media);
	extractor->media = NULL;
}

static struct extractor *hold(jlong handle)
{
	struct extractor *extractor = _PTR(handle);
	pthread_mutex_lock(&extractor->lock);
	return extractor;
}

static void let_go(struct extractor *extractor)
{
	pthread_mutex_unlock(&extractor->lock);
}

// the selected track whose next sample is the earliest, of two the one selected first; NULL at the end of all, and
// while one can't read: no other's sample goes ahead of its
static struct track *current(struct extractor *extractor)
{
	struct track *first = NULL;
	for (int i = 0; i < extractor->n; i++) {
		struct track *track = &extractor->tracks[i];
		if (!track->media)
			continue;
		if (!track->there && !track->ended) {
			enum media_track_result result = media_track_read(track->media, &track->sample);
			if (result == MEDIA_TRACK_LATER)
				return NULL;
			track->there = result == MEDIA_TRACK_SAMPLE;
			track->ended = !track->there;
		}
		if (!track->there)
			continue;
		int64_t later = first ? track->sample.time_us - first->sample.time_us : -1;
		if (later < 0 || (later == 0 && track->turn < first->turn))
			first = track;
	}
	return first;
}

JNIEXPORT jlong JNICALL Java_android_media_MediaExtractor_native_1open(JNIEnv *env, jclass class, jstring path)
{
	char *path_utf8 = jstring_to_utf8(env, path);
	if (!path_utf8 && (*env)->ExceptionCheck(env))
		return 0;
	struct media_extractor *media = path_utf8 ? media_extractor_open(path_utf8) : NULL;
	free(path_utf8);
	if (!media)
		return 0;

	struct extractor *extractor = calloc(1, sizeof(*extractor));
	if (!extractor)
		abort();
	extractor->app = atl_app_current();
	extractor->media = media;
	extractor->n = media_extractor_tracks(media, &extractor->formats);
	extractor->tracks = calloc(extractor->n + 1, sizeof(*extractor->tracks));
	if (!extractor->tracks)
		abort();
	pthread_mutex_init(&extractor->lock, NULL);
	pthread_mutex_lock(&lock);
	if (media_service_app_ended(extractor->app))
		close_media(extractor);
	extractor->next = extractors;
	extractors = extractor;
	pthread_mutex_unlock(&lock);
	return _INTPTR(extractor);
}

JNIEXPORT jint JNICALL Java_android_media_MediaExtractor_native_1count(JNIEnv *env, jclass class, jlong handle)
{
	struct extractor *extractor = hold(handle);
	int n = extractor->n;
	let_go(extractor);
	return n;
}

// the MIME type, the language, csd-0 to csd-2; NULL: an OutOfMemoryError is pending
static jobjectArray format_objects(JNIEnv *env, const struct media_track_format *format)
{
	jobjectArray objects = (*env)->NewObjectArray(env, 2 + MEDIA_TRACK_CSD, jc_class(env, JC_CLASS_Object), NULL);
	jstring mime = objects ? _JSTRING(format->mime) : NULL;
	if (!mime)
		return NULL;
	(*env)->SetObjectArrayElement(env, objects, 0, mime);
	if (format->language) {
		jstring language = utf8_to_jstring(env, format->language);
		if (!language)
			return NULL;
		(*env)->SetObjectArrayElement(env, objects, 1, language);
	}
	for (int i = 0; i < MEDIA_TRACK_CSD; i++) {
		if (!format->csd[i].size)
			continue;
		jbyteArray csd = (*env)->NewByteArray(env, format->csd[i].size);
		if (!csd)
			return NULL;
		(*env)->SetByteArrayRegion(env, csd, 0, format->csd[i].size, format->csd[i].data);
		(*env)->SetObjectArrayElement(env, objects, 2 + i, csd);
	}
	return objects;
}

// numbers: MediaExtractor.FORMAT_*; the answer: format_objects'
JNIEXPORT jobjectArray JNICALL Java_android_media_MediaExtractor_native_1format(JNIEnv *env, jclass class, jlong handle, jint index, jlongArray numbers)
{
	struct extractor *extractor = hold(handle);
	jobjectArray answer = NULL;
	if (index >= 0 && index < extractor->n) {
		const struct media_track_format *format = &extractor->formats[index];
		jlong values[] = {
			[android_media_MediaExtractor_FORMAT_DURATION] = format->duration_us,
			[android_media_MediaExtractor_FORMAT_MAX_SAMPLE] = format->max_sample,
			[android_media_MediaExtractor_FORMAT_RATE] = format->rate,
			[android_media_MediaExtractor_FORMAT_CHANNELS] = format->channels,
			[android_media_MediaExtractor_FORMAT_WIDTH] = format->width,
			[android_media_MediaExtractor_FORMAT_HEIGHT] = format->height,
			[android_media_MediaExtractor_FORMAT_FRAME_RATE] = format->frame_rate,
		};
		(*env)->SetLongArrayRegion(env, numbers, 0, android_media_MediaExtractor_FORMAT_NUMBERS, values);
		answer = format_objects(env, format);
	}
	let_go(extractor);
	return answer;
}

JNIEXPORT jboolean JNICALL Java_android_media_MediaExtractor_native_1select(JNIEnv *env, jclass class, jlong handle, jint index, jboolean selected)
{
	struct extractor *extractor = hold(handle);
	bool ok = index >= 0 && index < extractor->n;
	if (ok) {
		struct track *track = &extractor->tracks[index];
		if (selected && !track->media) {
			*track = (struct track){.media = media_track_open(extractor->media, index), .turn = extractor->turns++};
			ok = track->media;
		} else if (!selected && track->media) {
			media_track_close(track->media);
			track->media = NULL;
		}
	}
	let_go(extractor);
	return ok;
}

JNIEXPORT void JNICALL Java_android_media_MediaExtractor_native_1seek(JNIEnv *env, jclass class, jlong handle, jlong time_us, jint mode)
{
	struct extractor *extractor = hold(handle);
	for (int i = 0; i < extractor->n; i++) {
		struct track *track = &extractor->tracks[i];
		if (!track->media)
			continue;
		media_track_seek(track->media, time_us, mode);
		track->there = track->ended = false;
	}
	let_go(extractor);
}

JNIEXPORT jboolean JNICALL Java_android_media_MediaExtractor_native_1advance(JNIEnv *env, jclass class, jlong handle)
{
	struct extractor *extractor = hold(handle);
	struct track *track = current(extractor);
	if (track) {
		track->there = false;
		track = current(extractor);
	}
	let_go(extractor);
	return track != NULL;
}

// into the direct buffer, or into array; the size, -1 at the end or while the host refuses, -2 when it has no room
JNIEXPORT jint JNICALL Java_android_media_MediaExtractor_native_1read(JNIEnv *env, jclass class, jlong handle, jobject buffer, jbyteArray array,
                                                                      jint offset, jint room)
{
	struct extractor *extractor = hold(handle);
	struct track *track = current(extractor);
	jint size = -1;
	if (track && track->sample.size > (size_t)room) {
		size = -2;
	} else if (track) {
		size = (jint)track->sample.size;
		if (array)
			(*env)->SetByteArrayRegion(env, array, offset, size, track->sample.data);
		else
			memcpy((char *)(*env)->GetDirectBufferAddress(env, buffer) + offset, track->sample.data, size);
	}
	let_go(extractor);
	return size;
}

// sample: MediaExtractor.SAMPLE_*; false at the end or while the host refuses
JNIEXPORT jboolean JNICALL Java_android_media_MediaExtractor_native_1sample(JNIEnv *env, jclass class, jlong handle, jlongArray sample)
{
	struct extractor *extractor = hold(handle);
	struct track *track = current(extractor);
	if (track) {
		jlong values[] = {
			[android_media_MediaExtractor_SAMPLE_TRACK] = track - extractor->tracks,
			[android_media_MediaExtractor_SAMPLE_TIME] = track->sample.time_us,
			[android_media_MediaExtractor_SAMPLE_SIZE] = track->sample.size,
			[android_media_MediaExtractor_SAMPLE_FLAGS] = track->sample.sync ? android_media_MediaExtractor_SAMPLE_FLAG_SYNC : 0,
		};
		(*env)->SetLongArrayRegion(env, sample, 0, android_media_MediaExtractor_SAMPLE_NUMBERS, values);
	}
	let_go(extractor);
	return track != NULL;
}

// beside any other call but the close
JNIEXPORT void JNICALL Java_android_media_MediaExtractor_native_1cancel(JNIEnv *env, jclass class, jlong handle)
{
	struct extractor *extractor = _PTR(handle);
	pthread_mutex_lock(&lock);
	if (extractor->media)
		media_extractor_cancel(extractor->media);
	pthread_mutex_unlock(&lock);
}

JNIEXPORT void JNICALL Java_android_media_MediaExtractor_native_1close(JNIEnv *env, jclass class, jlong handle)
{
	struct extractor *extractor = _PTR(handle);
	pthread_mutex_lock(&lock);
	struct extractor **at = &extractors;
	while (*at != extractor)
		at = &(*at)->next;
	*at = extractor->next;
	pthread_mutex_unlock(&lock);
	close_media(extractor);
	pthread_mutex_destroy(&extractor->lock);
	free(extractor->tracks);
	free(extractor);
}

void media_extractors_app_end(struct atl_app *app)
{
	pthread_mutex_lock(&lock);
	for (struct extractor *extractor = extractors; extractor; extractor = extractor->next) {
		if (extractor->app != app)
			continue;
		if (extractor->media)
			media_extractor_cancel(extractor->media); // else a read that waits keeps the lock
		pthread_mutex_lock(&extractor->lock);
		close_media(extractor);
		pthread_mutex_unlock(&extractor->lock);
	}
	pthread_mutex_unlock(&lock);
}

#ifdef ATL_TEST_HOOKS
#include "src/api-impl-jni/generated_headers/android_atl_ATLTestHooks.h"

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_openMediaExtractors(JNIEnv *env, jclass class)
{
	int open = 0;
	pthread_mutex_lock(&lock);
	for (struct extractor *extractor = extractors; extractor; extractor = extractor->next)
		open += extractor->media != NULL;
	pthread_mutex_unlock(&lock);
	return open;
}
#endif
