/* SPDX-License-Identifier: MIT */
#ifndef SHARED_CONNECTIVITY_SERVICE_H
#define SHARED_CONNECTIVITY_SERVICE_H

/* The device slot's network for every app: which apps watch it, as ConnectivityService's
 * registered callbacks and receivers. No JNI: ConnectivityManager's natives own the watches
 * (android_net_ConnectivityManager.c). Every call takes any thread. */

#include <stdbool.h>

struct atl_app;

/* A watch of app (NULL: of no app) from now to the app's end: signal(owner) runs at each
 * atl_upcall_network_changed, and release(owner) once, at the app's end; no signal follows it. Both
 * run under the service's lock. False: the app has ended, and owner stays the caller's. */
bool connectivity_service_watch(struct atl_app *app, void (*signal)(void *owner),
                                void (*release)(void *owner), void *owner);
/* The app's watches end: each is released and freed. */
void connectivity_service_app_end(struct atl_app *app);

#endif
