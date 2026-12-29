/* SPDX-License-Identifier: MIT */
/* Push: a package's messages go to the loop of the app that exported it last, and to nobody after its end; an export by a
 * thread that outlived its app's end changes nothing. */

#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "src/shared/push_service.h"
#include "src/shared/upcall.h"
#include "src/slots/loop.h"
#include "src/slots/system.h"
#include "tests/shared/services_over.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static int exports;

void system_push_export(const char *pkg)
{
	exports++;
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

static struct atl_app *got;

void push_service_deliver(const struct push_delivery *delivery)
{
	got = delivery->app;
}

static struct atl_app *message(const char *pkg)
{
	got = NULL;
	atl_upcall_push_message(pkg, "token", "hi", 2);
	return got;
}

int main(void)
{
	struct atl_app *first = (struct atl_app *)&(int){1}, *second = (struct atl_app *)&(int){2}, *third = (struct atl_app *)&(int){3};
	push_service_export(first, "a");
	push_service_export(second, "b");
	check(message("a") == first && message("b") == second && !message("c"), "each package's app gets its message");
	end_app(first, push_service_app_end);
	check(!message("a") && message("b") == second, "nobody gets an ended app's");
	push_service_export(first, "a");
	check(!message("a"), "an ended app exports nothing");
	push_service_export(third, "a");
	push_service_export(first, "a");
	check(message("a") == third, "nor over the package's next run");
	push_service_export(first, "c");
	check(exports == 2 && !message("c"), "nor a new package");
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
