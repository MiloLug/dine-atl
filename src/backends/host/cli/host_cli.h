/* SPDX-License-Identifier: MIT */
#ifndef HOST_CLI_H
#define HOST_CLI_H

#include <stdbool.h>

struct atl_app;

/* Before app starts: it is one of the process's, with the number returned; 0: every app has ended, so the process
 * exits. name: what the command line or `start` calls it, kept. */
int cli_host_add(struct atl_app *app, const char *name);
bool cli_host_ended(const struct atl_app *app);
/* Returns once every app has ended: the exit status of the first one that ended with another than 0. */
int cli_host_wait(void);

#endif
