/* SPDX-License-Identifier: MIT */
#ifndef SHARED_CONNECTIVITY_SERVICE_H
#define SHARED_CONNECTIVITY_SERVICE_H

/* The device slot's network for every app: which apps watch it, as ConnectivityService's
 * registered callbacks and receivers. No JNI: ConnectivityManager's natives own the watches
 * (android_net_ConnectivityManager.c). Every call takes any thread. */

struct atl_app;

/* A watch of app (NULL: of no app) from now to the app's end: signal(owner) runs at each
 * atl_upcall_network_changed, and release(owner) once, at the app's end or here when the app has
 * ended; no signal follows it. Both run under the service's lock. */
void connectivity_service_watch(struct atl_app *app, void (*signal)(void *owner),
                                void (*release)(void *owner), void *owner);
/* The app's watches end: each is released and freed. */
void connectivity_service_app_end(struct atl_app *app);

#endif
