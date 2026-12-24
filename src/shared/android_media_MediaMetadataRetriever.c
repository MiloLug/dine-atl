/*
 * Portions Copyright (C) 2009 The Android Open Source Project, from frameworks/av
 * media/libstagefright/StagefrightMetadataRetriever.cpp and
 * media/extractors/mp4/MPEG4Extractor.cpp at android-security-10.0.0_r75, Apache License 2.0; see
 * doc/AOSP.md.
 */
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

static void set_text(JNIEnv *env, jobjectArray values, int key, const char *text)
{
	if (!text || (*env)->ExceptionCheck(env)) // an OutOfMemoryError
		return;
	jstring string = utf8_to_jstring(env, text);
	if (!string)
		return;
	(*env)->SetObjectArrayElement(env, values, key, string);
	(*env)->DeleteLocalRef(env, string);
}

static void set_number(JNIEnv *env, jobjectArray values, int key, int64_t number)
{
	char digits[24];
	snprintf(digits, sizeof(digits), "%" PRId64, number);
	set_text(env, values, key, digits);
}

/* The value of each METADATA_KEY_* below METADATA_KEYS, null where there is none, and in picture[0] the
 * cover; null: the file at path can't be taken apart. */
JNIEXPORT jobjectArray JNICALL Java_android_media_MediaMetadataRetriever_native_1read(JNIEnv *env, jclass class, jstring path, jobjectArray picture)
{
	char *path_utf8 = jstring_to_utf8(env, path);
	struct media_metadata *found = media_metadata_open(path_utf8);
	struct stat file;
	int64_t size = found && !stat(path_utf8, &file) ? file.st_size : 0;
	free(path_utf8);
	if (!found)
		return NULL;

	jobjectArray values = (*env)->NewObjectArray(env, android_media_MediaMetadataRetriever_METADATA_KEYS, jc_class(env, JC_CLASS_String), NULL);
	if (!values) {
		media_metadata_close(found);
		return NULL;
	}
	set_text(env, values, KEY(MIMETYPE), found->mime);
	set_text(env, values, KEY(TITLE), found->title);
	set_text(env, values, KEY(ARTIST), found->artist);
	set_text(env, values, KEY(ALBUM), found->album);
	set_text(env, values, KEY(ALBUMARTIST), found->album_artist);
	set_text(env, values, KEY(GENRE), found->genre);
	set_text(env, values, KEY(YEAR), found->year);
	char track[32];
	bool mp4 = found->mime && (!strcmp(found->mime, "audio/mp4") || !strcmp(found->mime, "video/mp4"));
	if (found->track) { // Android gives an MP4 file's always with the count, 0 when unknown
		snprintf(track, sizeof(track), mp4 && !strchr(found->track, '/') ? "%s/0" : "%s", found->track);
		set_text(env, values, KEY(CD_TRACK_NUMBER), track);
	}

	/* Copyright (C) 2009 The Android Open Source Project */
	set_number(env, values, KEY(DURATION), (found->duration_us + 500) / 1000);
	if (found->audio)
		set_text(env, values, KEY(HAS_AUDIO), "yes");
	if (found->video) {
		set_text(env, values, KEY(HAS_VIDEO), "yes");
		set_number(env, values, KEY(VIDEO_WIDTH), found->width);
		set_number(env, values, KEY(VIDEO_HEIGHT), found->height);
		set_number(env, values, KEY(VIDEO_ROTATION), found->rotation);
	}
	if (found->bit_rate > 0)
		set_number(env, values, KEY(BITRATE), found->bit_rate);
	else if (size && found->duration_us > 0)
		set_number(env, values, KEY(BITRATE), (int64_t)(size * 8E6 / found->duration_us));

	if (found->picture && !(*env)->ExceptionCheck(env)) {
		jbyteArray bytes = (*env)->NewByteArray(env, (jsize)found->picture_size);
		if (bytes) { // else an OutOfMemoryError is pending
			(*env)->SetByteArrayRegion(env, bytes, 0, (jsize)found->picture_size, found->picture);
			(*env)->SetObjectArrayElement(env, picture, 0, bytes);
		}
	}
	media_metadata_close(found);
	return values;
}
