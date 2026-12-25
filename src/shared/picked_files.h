/* SPDX-License-Identifier: MIT */
#ifndef SHARED_PICKED_FILES_H
#define SHARED_PICKED_FILES_H

#include <stdbool.h>
#include <stdint.h>

/* Files the host's picker gave apps: a grant lets one app open one path, with the Intent
 * FLAG_GRANT_* modes it came with, until the app ends; then the picker's token for the file is
 * released. Any thread. */

struct atl_app;

/* A new grant of path (copied) to app, holding token (0: none); its id, never 0. 0 for a NULL app,
 * one that ended, or no modes: the token is released then. */
uint64_t picked_files_grant(struct atl_app *app, const char *path, int modes, uint64_t token);

/* Whether grant id is app's; then *path (malloc'd) and *modes are the grant's. */
bool picked_files_find(struct atl_app *app, uint64_t id, char **path, int *modes);

/* Waits for the shell's answer to request (atl_upcall_shell_picked), whose files app gets grants of
 * modes for (0: nobody takes them). False for an ended app, which waits for nothing. */
bool picked_files_ask(struct atl_app *app, uint64_t request, int modes);

/* The JNI glue's: the answer to the app's request, on its main thread: the grant ids and paths of
 * the n files (0: cancelled). */
void picked_files_deliver(struct atl_app *app, uint64_t request, const uint64_t *ids, char *const *paths, int n);

/* Drops the app's grants and requests; later grants and requests to it answer 0 and false. */
void picked_files_app_end(struct atl_app *app);

#endif
