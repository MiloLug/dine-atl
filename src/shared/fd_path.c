#include <fcntl.h>
#include <limits.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include "fd_path.h"

char *atl_fd_path(int fd)
{
	char path[PATH_MAX];
#ifdef __APPLE__
	if (fcntl(fd, F_GETPATH, path) == -1)
		return NULL;
#else
	char link[32];
	snprintf(link, sizeof(link), "/proc/self/fd/%d", fd);
	ssize_t len = readlink(link, path, sizeof(path) - 1);
	if (len < 0)
		return NULL;
	path[len] = '\0';
#endif
	// the name may now be another file's, or none: "pipe:[…]", "/a (deleted)"
	struct stat of_fd, of_path;
	if (path[0] != '/' || fstat(fd, &of_fd) || !S_ISREG(of_fd.st_mode) || stat(path, &of_path) ||
	    of_fd.st_dev != of_path.st_dev || of_fd.st_ino != of_path.st_ino)
		return NULL;
	return strdup(path);
}
