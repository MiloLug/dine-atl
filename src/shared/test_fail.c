/* SPDX-License-Identifier: MIT */
#include "test_fail.h"

#if ATL_ONE_PROCESS
#include <art_embedder.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "src/slots/loop.h"
#include "src/slots/ui.h"

#include "app.h"
#include "input.h"
#include "jni_calls.h"
#include "upcall.h"

#define QUIET_LOOKS 10 // in a row, LOOK_MS apart, with nothing due and no call
#define LOOK_MS     10
#define BUSY_MS     5000

struct arming {
	int n;
	bool stop; // else throw
};

static atomic_bool used;
static struct arming armed; // before counting is set
static atomic_int calls;
static atomic_bool woke; // a due message's Looper.loop was counted since the last settle's end
static char hit[256]; // the armed thread's
static __thread bool counting;
static __thread bool looking; // this module's own calls
static __thread int made;     // every call, armed or not
static atomic_int made_at_look;

bool atl_fail_used(void)
{
	return used;
}

static bool message_due(void)
{
	looking = true;
	bool is_due = atl_upcall_looper_message_due();
	looking = false;
	return is_due;
}

static bool on_call(JNIEnv *env, const char *class_name, const char *name)
{
	if (looking)
		return true;
	bool wake = !strcmp(name, "loop") && !strcmp(class_name, "android/os/Looper");
	if (wake && !message_due())
		return true;
	made++;
	if (!counting || (wake && atomic_exchange(&woke, true))) // how many wakes the messages take varies from run to run
		return true;
	int n = ++calls;
	if (!armed.n) {
		printf("atl: fail: call %d %s.%s\n", n, class_name, name);
		return true;
	}
	if (n != armed.n)
		return true;
	counting = false; // the failure's own calls go through
	snprintf(hit, sizeof(hit), "%s.%s", class_name, name);
	if (!armed.stop)
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IllegalStateException), "the call failed");
	else if (!art_stop_current_thread())
		fprintf(stderr, "atl: fail: the thread can't stop\n");
	return false;
}

static bool parse(const char *arguments, struct arming *arming)
{
	char kind[8];
	if (sscanf(arguments, "%d %7s", &arming->n, kind) != 2 || arming->n < 0 || (strcmp(kind, "throw") && strcmp(kind, "stop")))
		return false;
	arming->stop = !strcmp(kind, "stop");
	return true;
}

static void arm(const struct arming *arming)
{
	armed = *arming;
	used = true;
	jcrt_call_hook = on_call;
	counting = true;
}

void atl_fail_at_start(void)
{
	const char *arguments = getenv("ATL_FAIL");
	if (!arguments)
		return;
	struct arming arming;
	if (!parse(arguments, &arming)) {
		fprintf(stderr, "error: ATL_FAIL is \"<n> throw|stop\", not \"%s\"\n", arguments);
		exit(1);
	}
	arm(&arming);
}

static void run_arm(void *data)
{
	arm(data);
	free(data);
}

static atomic_int looks;
static atomic_bool due;

static void run_look(void *data)
{
	struct atl_app *app = data;
	jcrt_call_hook = on_call;
	due = message_due() || ui_window_pass_waits(app->window);
	made_at_look = made;
	looks++;
}

// a stopping thread makes no calls: there only the window tells of C that goes on
static void settle(struct atl_app *app)
{
	int64_t end = atl_uptime_ms() + BUSY_MS;
	int before = -1, looked = looks;
	bool posted = false;
	for (int quiet = 0; quiet < QUIET_LOOKS && app->running; usleep(LOOK_MS * 1000)) {
		if (atl_uptime_ms() > end) {
			fprintf(stderr, "atl: fail: busy\n");
			return;
		}
		if (posted && looks == looked)
			continue;
		if (posted) {
			quiet = !due && made_at_look == before ? quiet + 1 : 0;
			before = made_at_look;
			looked = looks;
		}
		posted = loop_main_post(atl_app_loop(app), run_look, app);
		if (!posted)
			return;
	}
	woke = false;
}

static void run_end(void *data)
{
	struct atl_app *app = data;
	counting = false;
	ui_window_close(app->window);
}

bool atl_fail_command(struct atl_app *app, const char *arguments)
{
	if (!strcmp(arguments, "settle")) {
		settle(app);
		return true;
	}
	if (!strcmp(arguments, "end")) {
		settle(app);
		if (app->running)
			loop_main_post(atl_app_loop(app), run_end, app);
		return true;
	}
	struct arming *arming = malloc(sizeof(*arming));
	if (!arming)
		abort();
	if (!parse(arguments, arming)) {
		free(arming);
		return false;
	}
	if (!loop_main_post(atl_app_loop(app), run_arm, arming))
		free(arming);
	return true;
}

void atl_fail_print(void)
{
	if (!used)
		return;
	counting = false;
	printf("atl: fail: %d calls, %s%s%s\n", calls, *hit ? "hit " : "not hit", hit, art_thread_is_stopping() ? ", stopping" : "");
	fflush(stdout);
}
#endif
