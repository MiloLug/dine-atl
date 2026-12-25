/* SPDX-License-Identifier: MIT */
#ifndef BACKENDS_NONE_LOG_H
#define BACKENDS_NONE_LOG_H

#include <stdatomic.h>

/* Prints "<slot>: none <what>" the first time it is passed logged: each none backend's calls. */
void none_log_once(atomic_bool *logged, const char *slot, const char *what);

#endif
