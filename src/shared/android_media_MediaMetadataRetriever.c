/* SPDX-License-Identifier: MIT */
#include <inttypes.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_media_MediaMetadataRetriever.h"
#include "src/api-impl-jni/util.h"
#include "src/slots/media.h"
#include "jni_calls.h"

#define KEY(name) android_media_MediaMetadataRetriever_METADATA_KEY_##name

// false: an OutOfMemoryError is pending
static bool put(JNIEnv *env, jobjectArray values, int key, const char *text)
{
	if (!text)
		return true;
	jstring string = utf8_to_jstring(env, text);
	if (!string)
		return false;
	(*env)->SetObjectArrayElement(env, values, key, string);
	(*env)->DeleteLocalRef(env, string);
	return true;
}

static bool put_number(JNIEnv *env, jobjectArray values, int key, int64_t number)
{
	char text[24];
	snprintf(text, sizeof(text), "%" PRId64, number);
	return put(env, values, key, text);
}

static bool put_track(JNIEnv *env, jobjectArray values, const struct media_metadata *metadata)
{
	bool mp4 = metadata->mime && (!strcmp(metadata->mime, "audio/mp4") || !strcmp(metadata->mime, "video/mp4"));
	if (!mp4 || !metadata->track || strchr(metadata->track, '/'))
		return put(env, values, KEY(CD_TRACK_NUMBER), metadata->track);
	char text[32]; // MPEG4Extractor gives the count also when the file has none
	snprintf(text, sizeof(text), "%.20s/0", metadata->track);
	return put(env, values, KEY(CD_TRACK_NUMBER), text);
}

static int64_t bit_rate(const struct media_metadata *metadata, const char *path)
{
	struct stat file;
	if (metadata->bit_rate > 0)
		return metadata->bit_rate;
	if (metadata->duration_us <= 0 || stat(path, &file))
		return 0;
	return (int64_t)(file.st_size * 8e6 / metadata->duration_us);
}

static bool put_all(JNIEnv *env, jobjectArray values, const struct media_metadata *metadata, const char *path)
{
	int64_t rate = bit_rate(metadata, path);
	return put_track(env, values, metadata)
	       && put(env, values, KEY(ALBUM), metadata->album)
	       && put(env, values, KEY(ARTIST), metadata->artist)
	       && put(env, values, KEY(GENRE), metadata->genre)
	       && put(env, values, KEY(TITLE), metadata->title)
	       && put(env, values, KEY(YEAR), metadata->year)
	       && put(env, values, KEY(MIMETYPE), metadata->mime)
	       && put(env, values, KEY(ALBUMARTIST), metadata->album_artist)
	       && put_number(env, values, KEY(DURATION), ((metadata->duration_us > 0 ? metadata->duration_us : 0) + 500) / 1000)
	       && (rate <= 0 || put_number(env, values, KEY(BITRATE), rate))
	       && (!metadata->audio || put(env, values, KEY(HAS_AUDIO), "yes"))
	       && (!metadata->video
	           || (put(env, values, KEY(HAS_VIDEO), "yes")
	               && put_number(env, values, KEY(VIDEO_WIDTH), metadata->width)
	               && put_number(env, values, KEY(VIDEO_HEIGHT), metadata->height)
	               && put_number(env, values, KEY(VIDEO_ROTATION), metadata->rotation)));
}

static bool put_picture(JNIEnv *env, jobjectArray picture, const struct media_metadata *metadata)
{
	if (!metadata->picture_size)
		return true;
	jbyteArray bytes = (*env)->NewByteArray(env, metadata->picture_size);
	if (!bytes)
		return false;
	(*env)->SetByteArrayRegion(env, bytes, 0, metadata->picture_size, metadata->picture);
	(*env)->SetObjectArrayElement(env, picture, 0, bytes);
	return true;
}

JNIEXPORT jobjectArray JNICALL Java_android_media_MediaMetadataRetriever_native_1read(JNIEnv *env, jclass class, jstring path, jobjectArray picture)
{
	char *path_utf8 = jstring_to_utf8(env, path);
	if (!path_utf8)
		return NULL;
	jobjectArray values = NULL;
	struct media_metadata *metadata = media_metadata_open(path_utf8);
	if (metadata) {
		values = (*env)->NewObjectArray(env, android_media_MediaMetadataRetriever_METADATA_KEYS, jc_class(env, JC_CLASS_String), NULL);
		if (values && !(put_all(env, values, metadata, path_utf8) && put_picture(env, picture, metadata)))
			values = NULL;
		media_metadata_close(metadata);
	}
	free(path_utf8);
	return values;
}
