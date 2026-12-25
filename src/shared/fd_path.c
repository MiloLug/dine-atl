/* SPDX-License-Identifier: MIT */
#include <fcntl.h>
#include <limits.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include "fd_path.h"

#ifndef PATH_MAX
#define PATH_MAX 4096
#endif

static bool name_of(int fd, char name[PATH_MAX])
{
#ifdef __APPLE__
	return fcntl(fd, F_GETPATH, name) == 0;
#else
	char link[32];
	snprintf(link, sizeof(link), "/proc/self/fd/%d", fd);
	ssize_t length = readlink(link, name, PATH_MAX);
	if (length < 0 || length == PATH_MAX)
		return false;
	name[length] = '\0';
	return true;
#endif
}

char *atl_fd_path(int fd)
{
	struct stat open_file, named_file;
	char name[PATH_MAX];
	if (fstat(fd, &open_file) || !S_ISREG(open_file.st_mode) || !name_of(fd, name))
		return NULL;
	if (stat(name, &named_file) || named_file.st_dev != open_file.st_dev || named_file.st_ino != open_file.st_ino)
		return NULL;
	return strdup(name);
}
