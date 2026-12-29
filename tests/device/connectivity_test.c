/* SPDX-License-Identifier: MIT */
/* The connectivity service: each watch signalled at every network change; an app's end releasing
 * its watches once, and only its own, with no signal after; a second end releasing nothing; a
 * watch refused after its app's end. */

#include <stdio.h>
#include <unistd.h>

#include "src/shared/connectivity_service.h"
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

struct owner {
	int signals, releases;
};

static void signal_owner(void *owner)
{
	((struct owner *)owner)->signals++;
}

static void release_owner(void *owner)
{
	((struct owner *)owner)->releases++;
}

int main(void)
{
	alarm(30);
	struct atl_app *app_a = (struct atl_app *)&(int){1}, *app_b = (struct atl_app *)&(int){2};
	struct owner a1 = {0}, a2 = {0}, b = {0}, late = {0};
	connectivity_service_watch(app_a, signal_owner, release_owner, &a1);
	connectivity_service_watch(app_a, signal_owner, release_owner, &a2);
	connectivity_service_watch(app_b, signal_owner, release_owner, &b);

	atl_upcall_network_changed();
	atl_upcall_network_changed();
	check(a1.signals == 2 && a2.signals == 2 && b.signals == 2, "every watch of every app hears each change");
	check(!a1.releases && !a2.releases && !b.releases, "no release before an app's end");

	end_app(app_a, connectivity_service_app_end);
	check(a1.releases == 1 && a2.releases == 1, "an app's end releases each of its watches");
	check(!b.releases, "an app's end leaves the other apps' watches");
	atl_upcall_network_changed();
	check(a1.signals == 2 && a2.signals == 2, "no signal after the release");
	check(b.signals == 3, "the other app still hears changes");

	end_app(app_a, connectivity_service_app_end);
	check(a1.releases == 1 && a2.releases == 1, "a second end releases nothing again");

	check(!connectivity_service_watch(app_a, signal_owner, release_owner, &late), "no watch after the app's end");
	atl_upcall_network_changed();
	check(!late.signals && !late.releases, "it stays the caller's");

	end_app(app_b, connectivity_service_app_end);
	check(b.releases == 1, "the last app's end releases its watch");
	return failures ? 1 : 0;
}
