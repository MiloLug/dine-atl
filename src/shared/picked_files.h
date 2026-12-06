#ifndef SHARED_PICKED_FILES_H
#define SHARED_PICKED_FILES_H

#include <stdbool.h>
#include <stdint.h>

/* Files the host's picker gave apps: a grant lets one app open one path, with the Intent
 * FLAG_GRANT_* modes it came with, until the app ends. Any thread. */

struct atl_app;

/* A new grant of path (copied) to app; its id, never 0. 0 for a NULL app or one that ended. */
uint64_t picked_files_grant(struct atl_app *app, const char *path, int modes);

/* Whether grant id is app's; then *path (malloc'd) and *modes are the grant's. */
bool picked_files_find(struct atl_app *app, uint64_t id, char **path, int *modes);

/* Drops the app's grants; later grants to it answer 0. */
void picked_files_app_end(struct atl_app *app);

#endif
