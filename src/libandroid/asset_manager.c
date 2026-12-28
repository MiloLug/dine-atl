/*
 * Copyright (C) 2010 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * From native/android/asset_manager.cpp at android-17.0.0_r2, modified.
 */
#include <stdlib.h>
#include <string.h>

#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <androidfw/androidfw_c_api.h>

#include "../api-impl-jni/defines.h"
#include "jni_calls.h"

/* An AAssetManager is libandroidfw's struct AssetManager, an AAsset its struct Asset. */

struct AAssetDir {
	struct AssetDir *dir;
	size_t next;
};

AAssetManager *AAssetManager_fromJava(JNIEnv *env, jobject asset_manager)
{
	jobject users = jc_get_AssetManager_users(env, asset_manager);
	jc_set_AssetManager_Users_nativeCode(env, users, JNI_TRUE);
	(*env)->DeleteLocalRef(env, users);
	return _PTR(jc_get_AssetManager_mObject(env, asset_manager));
}

AAsset *AAssetManager_open(AAssetManager *manager, const char *filename, int mode)
{
	if (mode < AASSET_MODE_UNKNOWN || mode > AASSET_MODE_BUFFER)
		return NULL;
	static const char root[] = "assets/";
	char *path = malloc(sizeof(root) + strlen(filename));
	strcpy(stpcpy(path, root), filename);
	struct AssetManager *asset_manager = (struct AssetManager *)manager;
	AssetManager_lock(asset_manager);
	struct Asset *asset = AssetManager_openNonAsset(asset_manager, path, (enum AccessMode)mode);
	AssetManager_unlock(asset_manager);
	free(path);
	return (AAsset *)asset;
}

AAssetDir *AAssetManager_openDir(AAssetManager *manager, const char *dir_name)
{
	struct AssetManager *asset_manager = (struct AssetManager *)manager;
	AAssetDir *dir = calloc(1, sizeof(*dir));
	AssetManager_lock(asset_manager);
	dir->dir = AssetManager_openDir(asset_manager, dir_name);
	AssetManager_unlock(asset_manager);
	return dir;
}

const char *AAssetDir_getNextFileName(AAssetDir *dir)
{
	size_t count = AssetDir_getFileCount(dir->dir);
	while (dir->next < count && AssetDir_getFileType(dir->dir, dir->next) != FILE_TYPE_REGULAR)
		dir->next++;
	return dir->next < count ? AssetDir_getFileName(dir->dir, dir->next++) : NULL;
}

void AAssetDir_rewind(AAssetDir *dir)
{
	dir->next = 0;
}

const char *AAssetDir_getFileName(AAssetDir *dir, int index)
{
	return AssetDir_getFileName(dir->dir, index);
}

void AAssetDir_close(AAssetDir *dir)
{
	AssetDir_delete(dir->dir);
	free(dir);
}

int AAsset_read(AAsset *asset, void *buffer, size_t count)
{
	return Asset_read((struct Asset *)asset, buffer, count);
}

off_t AAsset_seek(AAsset *asset, off_t offset, int whence)
{
	return Asset_seek((struct Asset *)asset, offset, whence);
}

off64_t AAsset_seek64(AAsset *asset, off64_t offset, int whence)
{
	return Asset_seek((struct Asset *)asset, offset, whence);
}

void AAsset_close(AAsset *asset)
{
	Asset_delete((struct Asset *)asset);
}

const void *AAsset_getBuffer(AAsset *asset)
{
	return Asset_getBuffer((struct Asset *)asset, false);
}

off_t AAsset_getLength(AAsset *asset)
{
	return Asset_getLength((struct Asset *)asset);
}

off64_t AAsset_getLength64(AAsset *asset)
{
	return Asset_getLength((struct Asset *)asset);
}

off_t AAsset_getRemainingLength(AAsset *asset)
{
	return Asset_getRemainingLength((struct Asset *)asset);
}

off64_t AAsset_getRemainingLength64(AAsset *asset)
{
	return Asset_getRemainingLength((struct Asset *)asset);
}

int AAsset_openFileDescriptor(AAsset *asset, off_t *start, off_t *length)
{
	off64_t start64 = 0, length64 = 0;
	int fd = Asset_openFileDescriptor((struct Asset *)asset, &start64, &length64);
	*start = start64;
	*length = length64;
	return fd;
}

int AAsset_openFileDescriptor64(AAsset *asset, off64_t *start, off64_t *length)
{
	return Asset_openFileDescriptor((struct Asset *)asset, start, length);
}

// the C API can't tell; true is what makes no app write into a mapped file
int AAsset_isAllocated(AAsset *asset)
{
	return 1;
}
