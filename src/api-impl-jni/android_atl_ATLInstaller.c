/* SPDX-License-Identifier: MIT */
#include <errno.h>
#include <fcntl.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "defines.h"
#include "util.h"

#include "generated_headers/android_atl_ATLInstaller.h"

#define CHUNK (1 << 16)

// up to CHUNK bytes, fewer only at the end; -1: an error
static ssize_t read_chunk(int fd, char *out)
{
	size_t have = 0;
	while (have < CHUNK) {
		ssize_t n = read(fd, out + have, CHUNK - have);
		if (n < 0 && errno == EINTR)
			continue;
		if (n < 0)
			return -1;
		if (n == 0)
			break;
		have += n;
	}
	return have;
}

static bool same_bytes(int fd, int other_fd)
{
	char *chunks = malloc(2 * CHUNK);
	if (!chunks)
		return false;
	ssize_t n, other_n;
	do {
		n = read_chunk(fd, chunks);
		other_n = read_chunk(other_fd, chunks + CHUNK);
	} while (n > 0 && n == other_n && !memcmp(chunks, chunks + CHUNK, n));
	free(chunks);
	return n == 0 && other_n == 0;
}

JNIEXPORT jboolean JNICALL Java_android_atl_ATLInstaller_sameBytes(JNIEnv *env, jclass class, jstring path_jstr, jstring other_jstr)
{
	char *path = jstring_to_utf8(env, path_jstr), *other = jstring_to_utf8(env, other_jstr);
	if ((*env)->ExceptionCheck(env)) {
		free(path);
		free(other);
		return false;
	}
	int fd = open(path, O_RDONLY | O_CLOEXEC), other_fd = open(other, O_RDONLY | O_CLOEXEC);
	bool same = fd >= 0 && other_fd >= 0 && same_bytes(fd, other_fd);
	if (fd >= 0)
		close(fd);
	if (other_fd >= 0)
		close(other_fd);
	free(path);
	free(other);
	return same;
}
