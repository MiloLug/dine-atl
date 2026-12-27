/* SPDX-License-Identifier: MIT */
// for memfd_create
#define _GNU_SOURCE

#include <errno.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#ifndef __linux__
	#include <fcntl.h>
	#include <limits.h>
#endif

#include "jni_calls.h"

#include "defines.h"
#include "util.h"
#include "generated_headers/android_os_MemoryFile.h"

#define NAME_SIZE 250 // memfd_create refuses a longer label

/* Java holds a mapping in an int: its index here plus 1. */
static struct mapping {
	char *address; // NULL: free
	size_t length;
} *mappings;
static size_t n_mappings;
static pthread_mutex_t mappings_lock = PTHREAD_MUTEX_INITIALIZER;

static jint mapping_add(void *address, size_t length)
{
	pthread_mutex_lock(&mappings_lock);
	size_t i = 0;
	while (i < n_mappings && mappings[i].address)
		i++;
	if (i == n_mappings) {
		size_t n = n_mappings ? n_mappings * 2 : 8;
		struct mapping *grown = n < INT32_MAX ? realloc(mappings, n * sizeof(*grown)) : NULL;
		if (!grown) {
			pthread_mutex_unlock(&mappings_lock);
			return 0;
		}
		memset(grown + n_mappings, 0, (n - n_mappings) * sizeof(*grown));
		mappings = grown;
		n_mappings = n;
	}
	mappings[i] = (struct mapping){address, length};
	pthread_mutex_unlock(&mappings_lock);
	return i + 1;
}

static struct mapping mapping_get(jint token, bool take)
{
	struct mapping mapping = {0};
	pthread_mutex_lock(&mappings_lock);
	if (token > 0 && token <= n_mappings) {
		mapping = mappings[token - 1];
		if (take)
			mappings[token - 1].address = NULL;
	}
	pthread_mutex_unlock(&mappings_lock);
	return mapping;
}

// a descriptor of an empty region that no path leads to, or -1
static int region_open(const char *name)
{
#ifdef __linux__
	return memfd_create(name, MFD_CLOEXEC);
#else
	const char *dir = getenv("TMPDIR");
	char path[PATH_MAX];
	if (snprintf(path, sizeof(path), "%s/memoryfile.XXXXXX", dir && *dir ? dir : "/tmp") >= sizeof(path)) {
		errno = ENAMETOOLONG;
		return -1;
	}
	int fd = mkstemp(path);
	if (fd >= 0) {
		unlink(path);
		fcntl(fd, F_SETFD, FD_CLOEXEC);
	}
	return fd;
#endif
}

static void throw_errno(JNIEnv *env, const char *what)
{
	char message[128];
	snprintf(message, sizeof(message), "%s failed: %s", what, strerror(errno));
	(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IOException), message);
}

JNIEXPORT jobject JNICALL Java_android_os_MemoryFile_native_1open(JNIEnv *env, jclass class, jstring name, jint length)
{
	char label[NAME_SIZE];
	char *utf8 = jstring_to_utf8(env, name);
	if (!utf8 && (*env)->ExceptionCheck(env))
		return NULL;
	snprintf(label, sizeof(label), "%s", utf8 ? utf8 : "MemoryFile");
	free(utf8);
	int fd = region_open(label);
	if (fd < 0 || ftruncate(fd, length) < 0) {
		throw_errno(env, "making the region");
		if (fd >= 0)
			close(fd);
		return NULL;
	}
	jobject descriptor = jc_FileDescriptor_new(env);
	if (!descriptor) {
		close(fd);
		return NULL;
	}
	jc_FileDescriptor_setInt(env, descriptor, fd);
	return descriptor;
}

JNIEXPORT jint JNICALL Java_android_os_MemoryFile_native_1mmap(JNIEnv *env, jclass class, jobject descriptor, jint length, jint prot)
{
	void *address = mmap(NULL, length, prot, MAP_SHARED, jc_FileDescriptor_getInt(env, descriptor), 0);
	if (address == MAP_FAILED) {
		throw_errno(env, "mmap");
		return 0;
	}
	jint token = mapping_add(address, length);
	if (!token) {
		munmap(address, length);
		errno = ENOMEM;
		throw_errno(env, "mmap");
	}
	return token;
}

JNIEXPORT void JNICALL Java_android_os_MemoryFile_native_1munmap(JNIEnv *env, jclass class, jint token, jint length)
{
	struct mapping mapping = mapping_get(token, true);
	errno = EINVAL;
	if (!mapping.address || munmap(mapping.address, mapping.length) < 0)
		throw_errno(env, "munmap");
}

JNIEXPORT void JNICALL Java_android_os_MemoryFile_native_1close(JNIEnv *env, jclass class, jobject descriptor)
{
	int fd = jc_FileDescriptor_getInt(env, descriptor);
	if (fd < 0)
		return;
	jc_FileDescriptor_setInt(env, descriptor, -1);
	close(fd);
}

JNIEXPORT jint JNICALL Java_android_os_MemoryFile_native_1read(JNIEnv *env, jclass class, jobject descriptor, jint token, jbyteArray buffer,
                                                               jint src_offset, jint dest_offset, jint count, jboolean unpinned)
{
	struct mapping mapping = mapping_get(token, false);
	if (!mapping.address) {
		errno = EINVAL;
		throw_errno(env, "read");
		return -1;
	}
	(*env)->SetByteArrayRegion(env, buffer, dest_offset, count, (const jbyte *)mapping.address + src_offset);
	return count;
}

JNIEXPORT void JNICALL Java_android_os_MemoryFile_native_1write(JNIEnv *env, jclass class, jobject descriptor, jint token, jbyteArray buffer,
                                                                jint src_offset, jint dest_offset, jint count, jboolean unpinned)
{
	struct mapping mapping = mapping_get(token, false);
	if (!mapping.address) {
		errno = EINVAL;
		throw_errno(env, "write");
		return;
	}
	(*env)->GetByteArrayRegion(env, buffer, src_offset, count, (jbyte *)mapping.address + dest_offset);
}

// nothing purges a region
JNIEXPORT void JNICALL Java_android_os_MemoryFile_native_1pin(JNIEnv *env, jclass class, jobject descriptor, jboolean pin)
{
}

// -1 for a descriptor of something else, as AOSP's for one that isn't ashmem's
JNIEXPORT jint JNICALL Java_android_os_MemoryFile_native_1get_1size(JNIEnv *env, jclass class, jobject descriptor)
{
	struct stat stat;
	if (fstat(jc_FileDescriptor_getInt(env, descriptor), &stat) < 0) {
		throw_errno(env, "fstat");
		return -1;
	}
	return S_ISREG(stat.st_mode) ? stat.st_size : -1;
}
