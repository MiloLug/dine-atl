/* SPDX-License-Identifier: MIT */
#ifndef SHARED_LOCATION_SERVICE_H
#define SHARED_LOCATION_SERVICE_H

#include <stdbool.h>
#include <stdint.h>

#include "src/slots/device.h"

/* The device slot's location for every app, as AOSP's LocationManagerService: a request is one
 * listener's record; each provider runs at the smallest interval of the requests on it, and each
 * request gets the fixes that pass its own minimum time and distance. No JNI: LocationManager's
 * natives own the requests. Every call takes any thread; request, take, free and app end call the
 * backend. */

#define LOCATION_SERVICE_PASSIVE 0u // no provider of its own: every provider's fixes; runs none

struct atl_app;
struct location_request;

enum {
	LOCATION_TAKE_FIX = 1,     // the request's newest fix since its last take
	LOCATION_TAKE_CHANGED = 2, // the switch or Dine's access changed since its last take
};

/* A request of app (NULL: of no app) on the providers whose list indexes are the mask's bits (a
 * fused request names more than one) or on PASSIVE; interval_ms and distance_m are its minimum
 * time and distance between fixes; a single request ends after its first fix; withheld as
 * location_service_withhold. NULL for a bit outside the list. signal(owner) runs, under the
 * service's lock, when the request gets a fix or a change and has no signal pending since its last
 * take; release(owner) runs once, at its free or its app's end, and no signal follows it. A
 * request of an ended app gets nothing. A request that replaces another is made before the other's
 * free, so their provider runs on between them. */
struct location_request *location_service_request(struct atl_app *app, uint32_t providers,
                                                  int64_t interval_ms, float distance_m, bool single,
                                                  bool withheld, void (*signal)(void *owner),
                                                  void (*release)(void *owner), void *owner);
/* What the request got since its last take, as LOCATION_TAKE_* bits: the fix with its provider's
 * index. The next fix or change signals again. */
int location_service_take(struct location_request *request, int *index, struct device_location_fix *fix);
/* AOSP's app op: a withheld request runs no provider and gets no fix, though a fix its filter passes
 * still counts as its last; it still gets changes. Withholding drops a fix not yet taken, which a
 * single request then didn't spend. */
void location_service_withhold(struct location_request *request, bool withheld);
/* The owner can't hand fixes on (its Looper quit): the request keeps nothing more. */
void location_service_post_failed(struct location_request *request);
/* Frees the request; its providers run on only for others. */
void location_service_free(struct location_request *request);
/* The app's requests end: their providers run on only for others; each still needs its free. */
void location_service_app_end(struct atl_app *app);

#endif
