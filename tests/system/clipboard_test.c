/* SPDX-License-Identifier: MIT */
/* The clipboard: a change goes to the loops of the apps that watch, and to none whose services are over. */

#include <stdio.h>

#include "src/shared/clipboard_service.h"
#include "src/shared/system_hooks.h"
#include "src/shared/upcall.h"
#include "src/slots/loop.h"
#include "tests/shared/services_over.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

struct loop_main *atl_app_loop(struct atl_app *app)
{
	return (struct loop_main *)app;
}

bool loop_main_post(struct loop_main *loop, void (*fn)(void *data), void *data)
{
	fn(data);
	return true;
}

uint64_t system_clipboard_count(void)
{
	return 0;
}

static int ids[2], heard[2];
static struct atl_app *first = (struct atl_app *)&ids[0], *second = (struct atl_app *)&ids[1];

void clipboard_service_deliver(struct atl_app *app, uint64_t count)
{
	heard[app == second]++;
}

static bool change_goes_to(int to_first, int to_second)
{
	heard[0] = heard[1] = 0;
	atl_upcall_clipboard_changed();
	return heard[0] == to_first && heard[1] == to_second;
}

int main(void)
{
	check(change_goes_to(0, 0), "nobody watches");
	clipboard_service_watch(first, true);
	clipboard_service_watch(first, true);
	clipboard_service_watch(second, true);
	check(change_goes_to(1, 1), "each watcher hears a change once");
	clipboard_service_watch(second, false);
	check(change_goes_to(1, 0), "one that stopped hears none");
	clipboard_service_watch(second, true);
	end_app(first, clipboard_service_app_end);
	check(change_goes_to(0, 1), "nor does an ended app");
	clipboard_service_watch(first, true); // by a thread that outlived the end
	check(change_goes_to(0, 1), "which watches no more");
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
