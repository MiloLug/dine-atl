/* SPDX-License-Identifier: MIT */
#ifndef SHARED_THREAD_NAMES_H
#define SHARED_THREAD_NAMES_H

/* The names of the process's threads as the system has them, from the system: no VM is needed. Linux
 * keeps 15 characters. */
void atl_thread_names(void (*visit)(const char *name, void *data), void *data);

#endif
