/* SPDX-License-Identifier: MIT */
#ifndef LIBC_BIO_PATH_OVERIDES_H
#define LIBC_BIO_PATH_OVERIDES_H

#include <stdbool.h>

/* For libc_bio_set_apply_path_overrides_func: puts the host's path for an Android one in *path. True:
 * the caller frees it. Any thread. */
bool libc_bio_path_override(char **path);

#endif
