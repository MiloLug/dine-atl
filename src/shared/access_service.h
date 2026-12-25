/* SPDX-License-Identifier: MIT */
#ifndef SHARED_ACCESS_SERVICE_H
#define SHARED_ACCESS_SERVICE_H

#include "src/slots/device.h"

/* The device slot's host access for every app: at most one host request per kind is out, and every
 * app waiting meanwhile shares its end, as iOS shows Dine one prompt. No JNI. Every call takes any
 * thread, but access_service_wait never UIKit's: it may call device_access_request. */

struct atl_app;

/* A wait of app for kind's host answer: done(owner) runs once when the request out ends, a new one
 * going to the slot when none is; or release(owner) runs instead, at the app's end or here when the
 * app has ended. Both run under the service's lock, maybe before this call returns. */
void access_service_wait(struct atl_app *app, enum device_access_kind kind, void (*done)(void *owner),
                         void (*release)(void *owner), void *owner);
/* The app's waits end: each is released and freed. */
void access_service_app_end(struct atl_app *app);

#endif
