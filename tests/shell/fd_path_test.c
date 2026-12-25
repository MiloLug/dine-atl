/* SPDX-License-Identifier: MIT */
/* atl_fd_path: a regular file's path; NULL for a pipe, a directory, a deleted file and one whose
 * name now belongs to another file. */

#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/fd_path.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static bool gives_null(int fd)
{
	char *path = atl_fd_path(fd);
	free(path);
	return !path;
}

int main(void)
{
	alarm(30);
	char dir[] = "/tmp/atl-fd-path-XXXXXX";
	if (!mkdtemp(dir))
		return 1;
	char file[64], other[64];
	snprintf(file, sizeof(file), "%s/a", dir);
	snprintf(other, sizeof(other), "%s/b", dir);

	int fd = open(file, O_CREAT | O_RDWR, 0600);
	char *path = atl_fd_path(fd);
	check(path && !strcmp(path, file), "a regular file's path");
	free(path);

	int replacement = open(other, O_CREAT | O_RDWR, 0600);
	rename(other, file);
	check(gives_null(fd), "NULL when the name is another file's");
	unlink(file);
	check(gives_null(replacement), "NULL for a deleted file");
	// Linux names a deleted file "<path> (deleted)": a file of that name is another one
	char decoy[80];
	snprintf(decoy, sizeof(decoy), "%s (deleted)", file);
	close(open(decoy, O_CREAT | O_RDWR, 0600));
	check(gives_null(replacement), "NULL when a file has the deleted one's shown name");
	unlink(decoy);
	close(fd);
	close(replacement);

	int pipe_fds[2];
	if (pipe(pipe_fds))
		return 1;
	check(gives_null(pipe_fds[0]), "NULL for a pipe");
	close(pipe_fds[0]);
	close(pipe_fds[1]);

	int dir_fd = open(dir, O_RDONLY | O_DIRECTORY);
	check(gives_null(dir_fd), "NULL for a directory");
	close(dir_fd);
	rmdir(dir);

	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
