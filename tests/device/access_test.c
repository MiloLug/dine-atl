/* SPDX-License-Identifier: MIT */
/* The shared access service on a fake backend: one host request per kind while waits share it, each
 * wait done once in the order made, an upcall inside the request, an app's end releasing its waits,
 * a wait made after the end released at once. */

#include <stdio.h>
#include <unistd.h>

#include "src/shared/access_service.h"
#include "src/shared/upcall.h"
#include "tests/shared/services_over.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static int requests[DEVICE_ACCESS_KINDS];
static bool answer_at_once;

void device_access_request(enum device_access_kind kind)
{
	requests[kind]++;
	if (answer_at_once)
		atl_upcall_device_access_changed(kind);
}

struct owner {
	int done, released;
};
static struct owner *order[8];
static int n_done;

static void done(void *owner)
{
	((struct owner *)owner)->done++;
	if (n_done < 8)
		order[n_done] = owner;
	n_done++;
}

static void release(void *owner)
{
	((struct owner *)owner)->released++;
}

static void wait_for(struct atl_app *app, enum device_access_kind kind, struct owner *owner)
{
	access_service_wait(app, kind, done, release, owner);
}

int main(void)
{
	alarm(30);
	struct atl_app *app_a = (struct atl_app *)&(int){1}, *app_b = (struct atl_app *)&(int){2};
	struct atl_app *app_c = (struct atl_app *)&(int){3};
	struct owner a1 = {0}, b1 = {0}, b2 = {0}, a2 = {0}, a3 = {0}, c1 = {0}, b3 = {0}, c2 = {0};

	wait_for(app_a, DEVICE_ACCESS_LOCATION, &a1);
	wait_for(app_b, DEVICE_ACCESS_LOCATION, &b1);
	check(requests[DEVICE_ACCESS_LOCATION] == 1, "one host request for two waits");
	wait_for(app_b, DEVICE_ACCESS_MOTION, &b2);
	check(requests[DEVICE_ACCESS_MOTION] == 1, "a request of its own for another kind");
	check(!a1.done && !b1.done && !b2.done, "no wait done before the host answers");

	atl_upcall_device_access_changed(DEVICE_ACCESS_LOCATION);
	check(a1.done == 1 && b1.done == 1 && n_done == 2 && order[0] == &a1 && order[1] == &b1,
	      "the answer ends every wait of its kind once, oldest first");
	check(!b2.done, "the answer leaves another kind's waits");
	wait_for(app_b, DEVICE_ACCESS_MOTION, &b2);
	check(requests[DEVICE_ACCESS_MOTION] == 1, "and its request out: a new wait of that kind asks nothing");
	atl_upcall_device_access_changed(DEVICE_ACCESS_LOCATION);
	check(a1.done == 1 && b1.done == 1, "an ended wait isn't done again");

	wait_for(app_a, DEVICE_ACCESS_LOCATION, &a2);
	check(requests[DEVICE_ACCESS_LOCATION] == 2, "a wait after the answer asks the host again");

	end_app(app_a, access_service_app_end);
	check(a2.released == 1 && !a2.done, "the app's end releases its wait");
	check(!b2.released, "another app's wait stays");
	atl_upcall_device_access_changed(DEVICE_ACCESS_LOCATION);
	check(a2.released == 1 && !a2.done, "no done after the release");
	wait_for(app_a, DEVICE_ACCESS_LOCATION, &a3);
	check(a3.released == 1 && !a3.done && requests[DEVICE_ACCESS_LOCATION] == 2,
	      "a wait of an ended app is released at once and asks nothing");

	atl_upcall_device_access_changed(DEVICE_ACCESS_MOTION);
	check(b2.done == 2, "the other kind's answer ends its waits");

	answer_at_once = true;
	wait_for(app_c, DEVICE_ACCESS_MOTION, &c1);
	check(c1.done == 1 && requests[DEVICE_ACCESS_MOTION] == 2, "an answer inside the request ends the wait");
	wait_for(app_c, DEVICE_ACCESS_MOTION, &c1);
	check(c1.done == 2 && requests[DEVICE_ACCESS_MOTION] == 3, "and the next wait asks again");

	answer_at_once = false;
	end_app(app_b, access_service_app_end);
	wait_for(app_b, DEVICE_ACCESS_LOCATION, &b3);
	wait_for(app_c, DEVICE_ACCESS_LOCATION, &c2);
	check(b3.released == 1 && requests[DEVICE_ACCESS_LOCATION] == 3, "an ended app's wait doesn't ask, another's does");
	atl_upcall_device_access_changed(DEVICE_ACCESS_LOCATION);
	check(c2.done == 1 && !b3.done, "the live app's wait ends");

	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
