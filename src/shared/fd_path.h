/* SPDX-License-Identifier: MIT */
#ifndef SHARED_FD_PATH_H
#define SHARED_FD_PATH_H

/* The path of the regular file fd is open on, malloc'd; NULL when it has none the host could open
 * (a pipe, a socket, a deleted or replaced file). */
char *atl_fd_path(int fd);

#endif
