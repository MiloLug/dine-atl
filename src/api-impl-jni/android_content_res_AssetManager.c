/* Portions Copyright (C) 2006 The Android Open Source Project, from core/jni/android_util_AssetManager.cpp
 * at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */

#include <androidfw/androidfw_c_api.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>

#include "jni_calls.h"
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_content_res_AssetManager.h"

/* AssetManager.java orders the sources and walks them; each open here reads one manager. Every
 * access to a manager goes under its AssetManager_lock, a plain mutex: nothing locks one twice. */

#define STYLE_NUM_ENTRIES android_content_res_AssetManager_STYLE_NUM_ENTRIES

#ifdef __APPLE__
#define MTIME(st) ((st)->st_mtimespec)
#else
#define MTIME(st) ((st)->st_mtim)
#endif

static atomic_int asset_count;
static atomic_int manager_count;

static jint java_cookie(ApkAssetsCookie cookie)
{
	return cookie >= 0 ? cookie + 1 : -1;
}

/* One ApkAssets per file version for the whole process: androidfw can't free them and they hold
 * no app state. Each also gets a manager of its own, for the opens of a cookie. */
struct source {
	char *path;
	bool dir, system;
	struct stat st;
	const struct ApkAssets *apk;
	struct AssetManager *alone;
};

static pthread_mutex_t sources_lock = PTHREAD_MUTEX_INITIALIZER;
static struct source *sources;
static size_t sources_len;

static bool same_version(const struct stat *a, const struct stat *b)
{
	return a->st_dev == b->st_dev && a->st_ino == b->st_ino && a->st_size == b->st_size &&
	       MTIME(a).tv_sec == MTIME(b).tv_sec && MTIME(a).tv_nsec == MTIME(b).tv_nsec;
}

JNIEXPORT jlong JNICALL Java_android_content_res_AssetManager_nativeLoadSource(JNIEnv *env, jclass class, jstring java_path, jboolean dir, jboolean system)
{
	const char *path = (*env)->GetStringUTFChars(env, java_path, NULL);
	if (!path)
		return 0;
	const struct ApkAssets *apk = NULL;
	struct stat st;
	if (stat(path, &st) == 0) {
		pthread_mutex_lock(&sources_lock);
		for (size_t i = 0; i < sources_len && !apk; i++) {
			struct source *source = &sources[i];
			if (source->dir == dir && source->system == system && same_version(&source->st, &st) && !strcmp(source->path, path))
				apk = source->apk;
		}
		if (!apk && (apk = dir ? ApkAssets_loadDir(path) : ApkAssets_load(path, system))) {
			sources = realloc(sources, (sources_len + 1) * sizeof(*sources));
			sources[sources_len++] = (struct source){.path = strdup(path), .dir = dir, .system = system, .st = st, .apk = apk};
		}
		pthread_mutex_unlock(&sources_lock);
	}
	(*env)->ReleaseStringUTFChars(env, java_path, path);
	return _INTPTR(apk);
}

JNIEXPORT jlong JNICALL Java_android_content_res_AssetManager_nativeSourceManager(JNIEnv *env, jclass class, jlong apk_ptr)
{
	const struct ApkAssets *apk = _PTR(apk_ptr);
	struct AssetManager *alone = NULL;
	pthread_mutex_lock(&sources_lock);
	for (size_t i = 0; i < sources_len && !alone; i++) {
		if (sources[i].apk != apk)
			continue;
		if (!sources[i].alone) {
			sources[i].alone = AssetManager_new();
			AssetManager_setApkAssets(sources[i].alone, &apk, 1, true, false);
		}
		alone = sources[i].alone;
	}
	pthread_mutex_unlock(&sources_lock);
	return _INTPTR(alone);
}

JNIEXPORT jlong JNICALL Java_android_content_res_AssetManager_nativeCreate(JNIEnv *env, jclass class)
{
	atomic_fetch_add(&manager_count, 1);
	return _INTPTR(AssetManager_new());
}

JNIEXPORT void JNICALL Java_android_content_res_AssetManager_nativeDestroy(JNIEnv *env, jclass class, jlong ptr)
{
	AssetManager_delete(_PTR(ptr));
	atomic_fetch_sub(&manager_count, 1);
}

JNIEXPORT void JNICALL Java_android_content_res_AssetManager_nativeSetApkAssets(JNIEnv *env, jobject this, jlong ptr, jlongArray java_apks)
{
	struct AssetManager *am = _PTR(ptr);
	jsize len = (*env)->GetArrayLength(env, java_apks);
	jlong *ptrs = (*env)->GetLongArrayElements(env, java_apks, NULL);
	if (!ptrs)
		return;
	const struct ApkAssets **apks = malloc((len ? len : 1) * sizeof(*apks));
	for (jsize i = 0; i < len; i++)
		apks[i] = _PTR(ptrs[i]);
	(*env)->ReleaseLongArrayElements(env, java_apks, ptrs, JNI_ABORT);
	AssetManager_lock(am);
	AssetManager_setApkAssets(am, apks, len, true, true);
	AssetManager_unlock(am);
	free(apks);
}

/* Copyright (C) 2006 The Android Open Source Project */
JNIEXPORT void JNICALL Java_android_content_res_AssetManager_nativeSetConfiguration(JNIEnv *env, jobject this, jlong ptr, jint mcc, jint mnc, jstring locale, jint orientation, jint touchscreen, jint density, jint keyboard, jint keyboard_hidden, jint navigation, jint screen_width, jint screen_height, jint smallest_screen_width_dp, jint screen_width_dp, jint screen_height_dp, jint screen_layout, jint ui_mode, jint major_version)
{
	struct AssetManager *am = _PTR(ptr);
	struct ResTable_config configuration;
	memset(&configuration, 0, sizeof(configuration));
	configuration.mcc = mcc;
	configuration.mnc = mnc;
	configuration.orientation = orientation;
	configuration.touchscreen = touchscreen;
	configuration.density = density;
	configuration.keyboard = keyboard;
	configuration.inputFlags = keyboard_hidden;
	configuration.navigation = navigation;
	configuration.screenWidth = screen_width;
	configuration.screenHeight = screen_height;
	configuration.smallestScreenWidthDp = smallest_screen_width_dp;
	configuration.screenWidthDp = screen_width_dp;
	configuration.screenHeightDp = screen_height_dp;
	configuration.screenLayout = screen_layout;
	configuration.uiMode = ui_mode;
	configuration.sdkVersion = major_version;

	if (locale) {
		const char *locale_utf8 = (*env)->GetStringUTFChars(env, locale, NULL);
		if (!locale_utf8)
			return;
		ResTable_config_setBcp47Locale(&configuration, locale_utf8);
		(*env)->ReleaseStringUTFChars(env, locale, locale_utf8);
	}

	// Java's screenLayout carries the round qualifier, which C++ keeps in screenLayout2.
	configuration.screenLayout2 = (screen_layout & 0x300) >> 8;

	AssetManager_lock(am);
	AssetManager_setConfiguration(am, &configuration);
	AssetManager_unlock(am);
}

JNIEXPORT void JNICALL Java_android_content_res_AssetManager_nativeSetLocale(JNIEnv *env, jobject this, jlong ptr, jstring locale)
{
	struct AssetManager *am = _PTR(ptr);
	const char *locale_utf8 = (*env)->GetStringUTFChars(env, locale, NULL);
	if (!locale_utf8)
		return;
	struct ResTable_config configuration;
	AssetManager_lock(am);
	AssetManager_getConfiguration(am, &configuration);
	ResTable_config_setBcp47Locale(&configuration, locale_utf8);
	AssetManager_setConfiguration(am, &configuration);
	AssetManager_unlock(am);
	(*env)->ReleaseStringUTFChars(env, locale, locale_utf8);
}

static jobjectArray string_array(JNIEnv *env, size_t len)
{
	return (*env)->NewObjectArray(env, len, jc_class(env, JC_CLASS_String), NULL);
}

// null: no such directory
JNIEXPORT jobjectArray JNICALL Java_android_content_res_AssetManager_nativeList(JNIEnv *env, jobject this, jlong ptr, jstring path)
{
	struct AssetManager *am = _PTR(ptr);
	const char *path_utf8 = (*env)->GetStringUTFChars(env, path, NULL);
	if (!path_utf8)
		return NULL;
	AssetManager_lock(am);
	struct AssetDir *dir = AssetManager_openDir(am, path_utf8);
	AssetManager_unlock(am);
	(*env)->ReleaseStringUTFChars(env, path, path_utf8);
	if (!dir)
		return NULL;
	size_t count = AssetDir_getFileCount(dir);
	jobjectArray array = string_array(env, count);
	for (size_t i = 0; array && i < count; i++) {
		jstring name = (*env)->NewStringUTF(env, AssetDir_getFileName(dir, i));
		if ((*env)->ExceptionCheck(env)) {
			array = NULL;
			break;
		}
		(*env)->SetObjectArrayElement(env, array, i, name);
		(*env)->DeleteLocalRef(env, name);
	}
	AssetDir_delete(dir);
	return array;
}

static struct Asset *open_asset(JNIEnv *env, struct AssetManager *am, jstring name, jint mode)
{
	const char *name_utf8 = (*env)->GetStringUTFChars(env, name, NULL);
	if (!name_utf8)
		return NULL;
	AssetManager_lock(am);
	struct Asset *asset = AssetManager_openNonAsset(am, name_utf8, mode);
	AssetManager_unlock(am);
	(*env)->ReleaseStringUTFChars(env, name, name_utf8);
	if (asset)
		atomic_fetch_add(&asset_count, 1);
	return asset;
}

// 0: the manager has no such file
JNIEXPORT jlong JNICALL Java_android_content_res_AssetManager_nativeOpen(JNIEnv *env, jclass class, jlong manager, jstring name, jint mode)
{
	return _INTPTR(open_asset(env, _PTR(manager), name, mode));
}

/* Copyright (C) 2006 The Android Open Source Project; -1: no such file, -2: it can't be opened as
 * a descriptor (compressed) */
JNIEXPORT jint JNICALL Java_android_content_res_AssetManager_nativeOpenFd(JNIEnv *env, jclass class, jlong manager, jstring name, jlongArray out_offsets)
{
	struct Asset *asset = open_asset(env, _PTR(manager), name, ACCESS_RANDOM);
	if (!asset)
		return -1;
	off64_t start, length;
	int fd = Asset_openFileDescriptor(asset, &start, &length);
	Asset_delete(asset);
	atomic_fetch_sub(&asset_count, 1);
	if (fd < 0)
		return -2;
	jlong offsets[2] = {start, length};
	(*env)->SetLongArrayRegion(env, out_offsets, 0, 2, offsets);
	return fd;
}

/* Copyright (C) 2006 The Android Open Source Project; the tree takes ptr's dynamic reference table
 * of cookie, the source the bytes came from. 0: no such file, -1: not compiled XML */
JNIEXPORT jlong JNICALL Java_android_content_res_AssetManager_nativeOpenXml(JNIEnv *env, jobject this, jlong ptr, jint cookie, jlong manager, jstring name)
{
	struct Asset *asset = open_asset(env, _PTR(manager), name, ACCESS_BUFFER);
	if (!asset)
		return 0;
	struct AssetManager *am = _PTR(ptr);
	AssetManager_lock(am);
	struct ResXMLTree *tree = ResXMLTree_new2(AssetManager_getDynamicRefTableForCookie(am, cookie));
	AssetManager_unlock(am);
	ResXMLTree_setTo(tree, Asset_getBuffer(asset, true), Asset_getLength(asset), true);
	Asset_delete(asset);
	atomic_fetch_sub(&asset_count, 1);
	if (ResXMLTree_getError(tree)) {
		ResXMLTree_delete(tree);
		return -1;
	}
	return _INTPTR(tree);
}

JNIEXPORT void JNICALL Java_android_content_res_AssetManager_nativeAssetDestroy(JNIEnv *env, jclass class, jlong asset)
{
	Asset_delete(_PTR(asset));
	atomic_fetch_sub(&asset_count, 1);
}

/* Copyright (C) 2006 The Android Open Source Project */
JNIEXPORT jint JNICALL Java_android_content_res_AssetManager_nativeAssetReadChar(JNIEnv *env, jclass class, jlong asset)
{
	uint8_t b;
	return Asset_read(_PTR(asset), &b, sizeof(b)) == sizeof(b) ? b : -1;
}

/* Copyright (C) 2006 The Android Open Source Project */
JNIEXPORT jint JNICALL Java_android_content_res_AssetManager_nativeAssetRead(JNIEnv *env, jclass class, jlong asset, jbyteArray java_buffer, jint offset, jint len)
{
	if (len == 0)
		return 0;

	jsize buffer_len = (*env)->GetArrayLength(env, java_buffer);
	if (offset < 0 || offset >= buffer_len || len < 0 || len > buffer_len || offset > buffer_len - len) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IndexOutOfBoundsException), "");
		return -1;
	}

	jbyte *buffer = (*env)->GetByteArrayElements(env, java_buffer, NULL);
	if (!buffer)
		return -1;
	int res = Asset_read(_PTR(asset), buffer + offset, len);
	(*env)->ReleaseByteArrayElements(env, java_buffer, buffer, res > 0 ? 0 : JNI_ABORT);
	if (res < 0) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IOException), "");
		return -1;
	}
	return res > 0 ? res : -1;
}

/* Copyright (C) 2006 The Android Open Source Project */
JNIEXPORT jlong JNICALL Java_android_content_res_AssetManager_nativeAssetSeek(JNIEnv *env, jclass class, jlong asset, jlong offset, jint whence)
{
	return Asset_seek(_PTR(asset), offset, whence > 0 ? SEEK_END : (whence < 0 ? SEEK_SET : SEEK_CUR));
}

JNIEXPORT jlong JNICALL Java_android_content_res_AssetManager_nativeAssetGetLength(JNIEnv *env, jclass class, jlong asset)
{
	return Asset_getLength(_PTR(asset));
}

JNIEXPORT jlong JNICALL Java_android_content_res_AssetManager_nativeAssetGetRemainingLength(JNIEnv *env, jclass class, jlong asset)
{
	return Asset_getRemainingLength(_PTR(asset));
}

/* Copyright (C) 2006 The Android Open Source Project; TypedValue.string is AssetManager.java's */
static jint copy_value(JNIEnv *env, ApkAssetsCookie cookie, const struct Res_value *value, uint32_t ref, jobject out_typed_value)
{
	jc_set_TypedValue_type(env, out_typed_value, value->dataType);
	jc_set_TypedValue_assetCookie(env, out_typed_value, java_cookie(cookie));
	jc_set_TypedValue_data(env, out_typed_value, value->data);
	jc_set_TypedValue_resourceId(env, out_typed_value, ref);
	return java_cookie(cookie);
}

/* Copyright (C) 2006 The Android Open Source Project */
JNIEXPORT jint JNICALL Java_android_content_res_AssetManager_nativeGetResourceValue(JNIEnv *env, jobject this, jlong ptr, jint resid, jshort density, jobject typed_value, jboolean resolve_references)
{
	struct AssetManager *am = _PTR(ptr);
	struct Res_value value;
	struct ResTable_config selected_config;
	uint32_t flags;
	AssetManager_lock(am);
	ApkAssetsCookie cookie = AssetManager_getResource(am, resid, false, density, &value, &selected_config, &flags);
	uint32_t ref = resid;
	if (cookie >= 0 && resolve_references)
		cookie = AssetManager_resolveReference(am, cookie, &value, &selected_config, &flags, &ref);
	AssetManager_unlock(am);
	if (cookie < 0)
		return -1;
	return copy_value(env, cookie, &value, ref, typed_value);
}

/* Copyright (C) 2006 The Android Open Source Project */
JNIEXPORT jint JNICALL Java_android_content_res_AssetManager_nativeGetResourceBagValue(JNIEnv *env, jobject this, jlong ptr, jint resid, jint bag_entry_id, jobject typed_value)
{
	struct AssetManager *am = _PTR(ptr);
	AssetManager_lock(am);
	const struct ResolvedBag *bag = AssetManager_getBag(am, resid);
	if (!bag) {
		AssetManager_unlock(am);
		return -1;
	}

	uint32_t type_spec_flags = bag->type_spec_flags;
	ApkAssetsCookie cookie = -1;
	const struct Res_value *bag_value = NULL;
	for (uint32_t i = 0; i < bag->entry_count; i++) {
		if (bag->entries[i].key == (uint32_t)bag_entry_id) {
			cookie = bag->entries[i].cookie;
			bag_value = &bag->entries[i].value;
			// no break: the last entry with the key wins, as in AOSP
		}
	}

	if (cookie < 0) {
		AssetManager_unlock(am);
		return -1;
	}

	struct Res_value value = *bag_value;
	uint32_t ref = resid;
	struct ResTable_config selected_config;
	cookie = AssetManager_resolveReference(am, cookie, &value, &selected_config, &type_spec_flags, &ref);
	AssetManager_unlock(am);
	if (cookie < 0)
		return -1;
	return copy_value(env, cookie, &value, ref, typed_value);
}

// the pool of cookie's strings, which lives as long as the process: ApkAssets are never freed
JNIEXPORT jlong JNICALL Java_android_content_res_AssetManager_nativeGetStringPool(JNIEnv *env, jobject this, jlong ptr, jint cookie)
{
	struct AssetManager *am = _PTR(ptr);
	AssetManager_lock(am);
	const struct ResStringPool *pool = AssetManager_getStringPoolForCookie(am, cookie);
	AssetManager_unlock(am);
	return _INTPTR(pool);
}

static jstring pool_string(JNIEnv *env, const struct ResStringPool *pool, uint32_t index)
{
	size_t len;
	const char *utf8 = ResStringPool_string8At(pool, index, &len);
	if (utf8)
		return (*env)->NewStringUTF(env, utf8);
	const char16_t *utf16 = ResStringPool_stringAt(pool, index, &len);
	return utf16 ? (*env)->NewString(env, (const jchar *)utf16, len) : NULL;
}

/* Copyright (C) 2006 The Android Open Source Project */
JNIEXPORT jobjectArray JNICALL Java_android_content_res_AssetManager_nativeGetResourceStringArray(JNIEnv *env, jobject this, jlong ptr, jint resid)
{
	struct AssetManager *am = _PTR(ptr);
	jobjectArray array = NULL;
	AssetManager_lock(am);
	const struct ResolvedBag *bag = AssetManager_getBag(am, resid);
	if (bag)
		array = string_array(env, bag->entry_count);
	for (uint32_t i = 0; array && i < bag->entry_count; i++) {
		struct Res_value value = bag->entries[i].value;
		struct ResTable_config selected_config;
		uint32_t flags, ref;
		ApkAssetsCookie cookie = AssetManager_resolveReference(am, bag->entries[i].cookie, &value, &selected_config, &flags, &ref);
		if (cookie < 0) {
			array = NULL;
			break;
		}
		if (value.dataType == TYPE_STRING) {
			jstring string = pool_string(env, AssetManager_getStringPoolForCookie(am, cookie), value.data);
			if ((*env)->ExceptionCheck(env)) {
				array = NULL;
				break;
			}
			(*env)->SetObjectArrayElement(env, array, i, string);
			(*env)->DeleteLocalRef(env, string);
		}
	}
	AssetManager_unlock(am);
	return array;
}

/* Copyright (C) 2006 The Android Open Source Project; per entry its Java cookie and its string's
 * index in that cookie's pool, -1 for a value of another type */
JNIEXPORT jintArray JNICALL Java_android_content_res_AssetManager_nativeGetResourceStringArrayInfo(JNIEnv *env, jobject this, jlong ptr, jint resid)
{
	struct AssetManager *am = _PTR(ptr);
	AssetManager_lock(am);
	const struct ResolvedBag *bag = AssetManager_getBag(am, resid);
	if (!bag) {
		AssetManager_unlock(am);
		return NULL;
	}
	jint *info = malloc((bag->entry_count ? bag->entry_count : 1) * 2 * sizeof(*info));
	uint32_t count = bag->entry_count;
	bool ok = true;
	for (uint32_t i = 0; ok && i < count; i++) {
		struct Res_value value = bag->entries[i].value;
		struct ResTable_config selected_config;
		uint32_t flags, ref;
		ApkAssetsCookie cookie = AssetManager_resolveReference(am, bag->entries[i].cookie, &value, &selected_config, &flags, &ref);
		ok = cookie >= 0;
		info[i * 2] = java_cookie(cookie);
		info[i * 2 + 1] = value.dataType == TYPE_STRING ? (jint)value.data : -1;
	}
	AssetManager_unlock(am);
	jintArray array = ok ? (*env)->NewIntArray(env, count * 2) : NULL;
	if (array)
		(*env)->SetIntArrayRegion(env, array, 0, count * 2, info);
	free(info);
	return array;
}

/* Copyright (C) 2006 The Android Open Source Project */
JNIEXPORT jintArray JNICALL Java_android_content_res_AssetManager_nativeGetResourceIntArray(JNIEnv *env, jobject this, jlong ptr, jint resid)
{
	struct AssetManager *am = _PTR(ptr);
	AssetManager_lock(am);
	const struct ResolvedBag *bag = AssetManager_getBag(am, resid);
	if (!bag) {
		AssetManager_unlock(am);
		return NULL;
	}
	uint32_t count = bag->entry_count;
	jint *ints = calloc(count ? count : 1, sizeof(*ints));
	bool ok = true;
	for (uint32_t i = 0; ok && i < count; i++) {
		struct Res_value value = bag->entries[i].value;
		struct ResTable_config selected_config;
		uint32_t flags, ref;
		ok = AssetManager_resolveReference(am, bag->entries[i].cookie, &value, &selected_config, &flags, &ref) >= 0;
		if (value.dataType >= TYPE_FIRST_INT && value.dataType <= TYPE_LAST_INT)
			ints[i] = value.data;
	}
	AssetManager_unlock(am);
	jintArray array = ok ? (*env)->NewIntArray(env, count) : NULL;
	if (array)
		(*env)->SetIntArrayRegion(env, array, 0, count, ints);
	free(ints);
	return array;
}

JNIEXPORT jint JNICALL Java_android_content_res_AssetManager_nativeGetResourceArraySize(JNIEnv *env, jobject this, jlong ptr, jint resid)
{
	struct AssetManager *am = _PTR(ptr);
	AssetManager_lock(am);
	const struct ResolvedBag *bag = AssetManager_getBag(am, resid);
	jint size = bag ? (jint)bag->entry_count : -1;
	AssetManager_unlock(am);
	return size;
}

/* Copyright (C) 2006 The Android Open Source Project */
JNIEXPORT jint JNICALL Java_android_content_res_AssetManager_nativeGetResourceArray(JNIEnv *env, jobject this, jlong ptr, jint resid, jintArray out_data)
{
	struct AssetManager *am = _PTR(ptr);
	jsize out_data_length = (*env)->GetArrayLength(env, out_data);
	AssetManager_lock(am);
	const struct ResolvedBag *bag = AssetManager_getBag(am, resid);
	if (!bag) {
		AssetManager_unlock(am);
		return -1;
	}
	if ((jsize)bag->entry_count > out_data_length * STYLE_NUM_ENTRIES) {
		AssetManager_unlock(am);
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IllegalArgumentException), "Input array is not large enough");
		return -1;
	}

	uint32_t count = bag->entry_count;
	jint *buffer = calloc(count ? count * STYLE_NUM_ENTRIES : 1, sizeof(*buffer));
	jint *cursor = buffer;
	bool ok = true;
	for (uint32_t i = 0; ok && i < count; i++) {
		struct Res_value value = bag->entries[i].value;
		struct ResTable_config selected_config;
		selected_config.density = 0;
		uint32_t flags = bag->type_spec_flags;
		uint32_t ref = 0;
		ApkAssetsCookie cookie = AssetManager_resolveReference(am, bag->entries[i].cookie, &value, &selected_config, &flags, &ref);
		ok = cookie >= 0;

		// Deal with the special @null value -- it turns back to TYPE_NULL.
		if (value.dataType == TYPE_REFERENCE && value.data == 0) {
			value.dataType = TYPE_NULL;
			value.data = DATA_NULL_UNDEFINED;
		}

		cursor[android_content_res_AssetManager_STYLE_TYPE] = value.dataType;
		cursor[android_content_res_AssetManager_STYLE_DATA] = value.data;
		cursor[android_content_res_AssetManager_STYLE_ASSET_COOKIE] = java_cookie(cookie);
		cursor[android_content_res_AssetManager_STYLE_RESOURCE_ID] = ref;
		cursor[android_content_res_AssetManager_STYLE_CHANGING_CONFIGURATIONS] = flags;
		cursor[android_content_res_AssetManager_STYLE_DENSITY] = selected_config.density;
		cursor += STYLE_NUM_ENTRIES;
	}
	AssetManager_unlock(am);
	if (ok)
		(*env)->SetIntArrayRegion(env, out_data, 0, count * STYLE_NUM_ENTRIES, buffer);
	free(buffer);
	return ok ? (jint)count : -1;
}

JNIEXPORT jint JNICALL Java_android_content_res_AssetManager_nativeGetResourceIdentifier(JNIEnv *env, jobject this, jlong ptr, jstring name, jstring def_type, jstring def_package)
{
	struct AssetManager *am = _PTR(ptr);
	const char *name_utf8 = (*env)->GetStringUTFChars(env, name, NULL);
	const char *type_utf8 = name_utf8 && def_type ? (*env)->GetStringUTFChars(env, def_type, NULL) : NULL;
	bool failed = !name_utf8 || (def_type && !type_utf8);
	const char *package_utf8 = !failed && def_package ? (*env)->GetStringUTFChars(env, def_package, NULL) : NULL;
	failed = failed || (def_package && !package_utf8);
	uint32_t id = 0;
	if (!failed) {
		AssetManager_lock(am);
		id = AssetManager_getResourceId(am, name_utf8, type_utf8 ? type_utf8 : "", package_utf8 ? package_utf8 : "");
		AssetManager_unlock(am);
	}
	if (name_utf8)
		(*env)->ReleaseStringUTFChars(env, name, name_utf8);
	if (type_utf8)
		(*env)->ReleaseStringUTFChars(env, def_type, type_utf8);
	if (package_utf8)
		(*env)->ReleaseStringUTFChars(env, def_package, package_utf8);
	return id;
}

static jstring name_part(JNIEnv *env, const char *utf8, const char16_t *utf16, size_t len)
{
	if ((*env)->ExceptionCheck(env)) // the part before it
		return NULL;
	if (utf16)
		return (*env)->NewString(env, (const jchar *)utf16, len);
	if (!utf8)
		return NULL;
	char *copy = strndup(utf8, len);
	jstring string = (*env)->NewStringUTF(env, copy);
	free(copy);
	return string;
}

// {package, type, entry}, each null when the name lacks it; null when resid has no name
JNIEXPORT jobjectArray JNICALL Java_android_content_res_AssetManager_nativeGetResourceNameParts(JNIEnv *env, jobject this, jlong ptr, jint resid)
{
	struct AssetManager *am = _PTR(ptr);
	struct resource_name name;
	AssetManager_lock(am);
	bool found = AssetManager_getResourceName(am, resid, &name);
	AssetManager_unlock(am);
	if (!found)
		return NULL;
	jobjectArray parts = string_array(env, 3);
	jstring strings[3] = {
		name_part(env, name.package, NULL, name.package_len),
		name_part(env, name.type, name.type16, name.type_len),
		name_part(env, name.entry, name.entry16, name.entry_len),
	};
	for (int i = 0; i < 3; i++) {
		if (parts && strings[i] && !(*env)->ExceptionCheck(env))
			(*env)->SetObjectArrayElement(env, parts, i, strings[i]);
		if (strings[i])
			(*env)->DeleteLocalRef(env, strings[i]);
	}
	return parts;
}

JNIEXPORT jobjectArray JNICALL Java_android_content_res_AssetManager_nativeGetLocales(JNIEnv *env, jobject this, jlong ptr, jboolean exclude_system)
{
	struct AssetManager *am = _PTR(ptr);
	AssetManager_lock(am);
	char **locales = AssetManager_getLocales(am, exclude_system, true);
	AssetManager_unlock(am);
	size_t count = 0;
	while (locales[count])
		count++;
	jobjectArray array = string_array(env, count);
	for (size_t i = 0; i < count; i++) {
		if (array && !(*env)->ExceptionCheck(env)) {
			jstring locale = (*env)->NewStringUTF(env, locales[i]);
			if (locale)
				(*env)->SetObjectArrayElement(env, array, i, locale);
			(*env)->DeleteLocalRef(env, locale);
		}
		free(locales[i]);
	}
	free(locales);
	return array;
}

/* Copyright (C) 2006 The Android Open Source Project */
JNIEXPORT void JNICALL Java_android_content_res_AssetManager_nativeApplyStyle(JNIEnv *env, jobject this, jlong ptr, jlong theme, jint def_style_attr, jint def_style_resid, jlong xml_parser, jintArray java_attrs, jint attrs_len, jlong out_values, jlong out_indices)
{
	struct AssetManager *am = _PTR(ptr);
	jint *attrs = (*env)->GetIntArrayElements(env, java_attrs, NULL);
	if (!attrs)
		return;
	AssetManager_lock(am);
	ApplyStyle(_PTR(theme), _PTR(xml_parser), def_style_attr, def_style_resid, (const uint32_t *)attrs, attrs_len, _PTR(out_values), _PTR(out_indices));
	AssetManager_unlock(am);
	(*env)->ReleaseIntArrayElements(env, java_attrs, attrs, JNI_ABORT);
}

/* Copyright (C) 2006 The Android Open Source Project */
JNIEXPORT jboolean JNICALL Java_android_content_res_AssetManager_nativeResolveAttrs(JNIEnv *env, jobject this, jlong ptr, jlong theme, jint def_style_attr, jint def_style_resid, jintArray java_values, jintArray java_attrs, jintArray out_java_values, jintArray out_java_indices)
{
	struct AssetManager *am = _PTR(ptr);
	jsize attrs_len = (*env)->GetArrayLength(env, java_attrs);
	jsize out_values_len = (*env)->GetArrayLength(env, out_java_values);
	if (out_values_len < attrs_len * STYLE_NUM_ENTRIES) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IndexOutOfBoundsException), "outValues too small");
		return JNI_FALSE;
	}

	jsize values_len = java_values ? (*env)->GetArrayLength(env, java_values) : 0;
	bool wants_indices = out_java_indices && (*env)->GetArrayLength(env, out_java_indices) > attrs_len;
	bool result = false;
	jint *values = NULL, *out_values = NULL, *out_indices = NULL;
	jint *attrs = (*env)->GetIntArrayElements(env, java_attrs, NULL);
	if (!attrs)
		return JNI_FALSE;
	if (java_values && !(values = (*env)->GetIntArrayElements(env, java_values, NULL)))
		goto release;
	if (!(out_values = (*env)->GetIntArrayElements(env, out_java_values, NULL)))
		goto release;
	if (wants_indices && !(out_indices = (*env)->GetIntArrayElements(env, out_java_indices, NULL)))
		goto release;

	AssetManager_lock(am);
	result = ResolveAttrs(_PTR(theme), def_style_attr, def_style_resid, (uint32_t *)values, values_len, (uint32_t *)attrs, attrs_len, (uint32_t *)out_values, (uint32_t *)out_indices);
	AssetManager_unlock(am);

release:
	if (out_indices)
		(*env)->ReleaseIntArrayElements(env, out_java_indices, out_indices, 0);
	if (out_values)
		(*env)->ReleaseIntArrayElements(env, out_java_values, out_values, 0);
	if (values)
		(*env)->ReleaseIntArrayElements(env, java_values, values, JNI_ABORT);
	(*env)->ReleaseIntArrayElements(env, java_attrs, attrs, JNI_ABORT);
	return result;
}

/* Copyright (C) 2006 The Android Open Source Project; into native memory at the two addresses */
JNIEXPORT jboolean JNICALL Java_android_content_res_AssetManager_nativeRetrieveAttributes(JNIEnv *env, jobject this, jlong ptr, jlong xml_parser, jintArray java_attrs, jint attrs_len, jlong out_values, jlong out_indices)
{
	struct AssetManager *am = _PTR(ptr);
	jint *attrs = (*env)->GetIntArrayElements(env, java_attrs, NULL);
	if (!attrs)
		return JNI_FALSE;
	AssetManager_lock(am);
	bool result = RetrieveAttributes(am, _PTR(xml_parser), (uint32_t *)attrs, attrs_len, _PTR(out_values), _PTR(out_indices));
	AssetManager_unlock(am);
	(*env)->ReleaseIntArrayElements(env, java_attrs, attrs, JNI_ABORT);
	return result;
}

JNIEXPORT jlong JNICALL Java_android_content_res_AssetManager_nativeThemeCreate(JNIEnv *env, jobject this, jlong ptr)
{
	struct AssetManager *am = _PTR(ptr);
	AssetManager_lock(am);
	struct Theme *theme = AssetManager_newTheme(am);
	AssetManager_unlock(am);
	return _INTPTR(theme);
}

JNIEXPORT void JNICALL Java_android_content_res_AssetManager_nativeThemeDestroy(JNIEnv *env, jobject this, jlong ptr, jlong theme)
{
	struct AssetManager *am = _PTR(ptr);
	AssetManager_lock(am);
	Theme_delete(_PTR(theme));
	AssetManager_unlock(am);
}

JNIEXPORT void JNICALL Java_android_content_res_AssetManager_nativeThemeApplyStyle(JNIEnv *env, jobject this, jlong ptr, jlong theme, jint resid, jboolean force)
{
	struct AssetManager *am = _PTR(ptr);
	AssetManager_lock(am);
	Theme_applyStyle(_PTR(theme), resid, force);
	AssetManager_unlock(am);
}

JNIEXPORT void JNICALL Java_android_content_res_AssetManager_nativeThemeCopy(JNIEnv *env, jobject this, jlong ptr, jlong dst_theme, jlong src_theme)
{
	struct AssetManager *am = _PTR(ptr);
	AssetManager_lock(am);
	Theme_setTo(_PTR(dst_theme), _PTR(src_theme));
	AssetManager_unlock(am);
}

/* Copyright (C) 2006 The Android Open Source Project */
JNIEXPORT jint JNICALL Java_android_content_res_AssetManager_nativeThemeGetAttributeValue(JNIEnv *env, jobject this, jlong ptr, jlong theme, jint resid, jobject typed_value, jboolean resolve_references)
{
	struct AssetManager *am = _PTR(ptr);
	struct Res_value value;
	uint32_t flags;
	uint32_t ref = 0;
	AssetManager_lock(am);
	ApkAssetsCookie cookie = Theme_getAttribute(_PTR(theme), resid, &value, &flags);
	if (cookie >= 0 && resolve_references) {
		struct ResTable_config selected_config;
		cookie = AssetManager_resolveReference(am, cookie, &value, &selected_config, &flags, &ref);
	}
	AssetManager_unlock(am);
	if (cookie < 0)
		return -1;
	return copy_value(env, cookie, &value, ref, typed_value);
}

JNIEXPORT jint JNICALL Java_android_content_res_AssetManager_nativeGetGlobalAssetCount(JNIEnv *env, jclass class)
{
	return atomic_load(&asset_count);
}

JNIEXPORT jint JNICALL Java_android_content_res_AssetManager_nativeGetGlobalAssetManagerCount(JNIEnv *env, jclass class)
{
	return atomic_load(&manager_count);
}
