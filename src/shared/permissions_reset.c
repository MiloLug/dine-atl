/* SPDX-License-Identifier: MIT */
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>

#include "permissions_reset.h"

/* Temporary (:=general-todo::DINE-18=:): a missing prefix has no answers to reset */
int atl_permissions_reset(const char *prefix)
{
	char *path;
	if (asprintf(&path, "%s/" ATL_PERMISSIONS_RESET_MARKER, prefix) < 0)
		return -1;
	int fd = open(path, O_WRONLY | O_CREAT | O_CLOEXEC, 0600);
	int saved = errno;
	free(path);
	if (fd < 0)
		return saved == ENOENT ? 0 : (errno = saved, -1);
	close(fd);
	return 0;
}
