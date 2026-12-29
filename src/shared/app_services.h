/* SPDX-License-Identifier: MIT */
#ifndef SHARED_APP_SERVICES_H
#define SHARED_APP_SERVICES_H

#include <stdbool.h>

struct atl_app;

/* What the C services hold for app goes. app_end.c calls it, once. */
void atl_app_services_end(struct atl_app *app);
/* Whether that has begun; false for NULL. A thread of app may still run then: a service asks before it opens or keeps
 * anything for app, under the lock that its own *_app_end takes, so that the end finds what the answer false let through. */
bool atl_app_services_over(struct atl_app *app);

#endif
