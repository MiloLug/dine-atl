/* SPDX-License-Identifier: MIT */
#ifndef SHARED_PUSH_SERVICE_H
#define SHARED_PUSH_SERVICE_H

#include <stddef.h>

/* The system slot's push for every app: which app gets a package's endpoints and messages. No JNI:
 * ATLPush's natives deliver (android_atl_ATLPush.c). Any thread. */

struct atl_app;

struct push_delivery {
	struct atl_app *app;
	char *token;
	char *endpoint; // NULL for a message
	void *message;
	size_t len;
};

/* app gets pkg's from now on, unless it ended; the first export of pkg in the process exports it in the slot. */
void push_service_export(struct atl_app *app, const char *pkg);
void push_service_app_end(struct atl_app *app);
/* ATLPush's natives': on the app's main thread, for each endpoint or message of its package. */
void push_service_deliver(const struct push_delivery *delivery);

#endif
