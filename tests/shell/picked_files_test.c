/* SPDX-License-Identifier: MIT */
/* The picked files' grants: each answers only its own app, with its path and modes, until the app
 * ends, which gives back its tokens. Picks: an answer reaches the app that asked once, posted to its
 * loop; an answer nobody waits for any more, or one whose app ended, gives back its tokens. */

#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/picked_files.h"
#include "src/shared/upcall.h"
#include "src/slots/loop.h"
#include "src/slots/shell.h"
#include "tests/shared/services_over.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		fprintf(stderr, "FAIL: %s\n", what);
	}
}

static int released[64];
static int n_released;

void shell_release(uint64_t token)
{
	if (n_released < 64)
		released[n_released] = (int)token;
	n_released++;
}

static bool was_released(int token)
{
	int times = 0;
	for (int i = 0; i < n_released && i < 64; i++)
		times += released[i] == token;
	return times == 1;
}

struct loop_main *atl_app_loop(struct atl_app *app)
{
	return (struct loop_main *)app;
}

static bool posts = true;
static struct loop_main *posted_loop;
static void (*posted_fn)(void *);
static void *posted_data;

bool loop_main_post(struct loop_main *loop, void (*fn)(void *data), void *data)
{
	if (!posts)
		return false;
	posted_loop = loop;
	posted_fn = fn;
	posted_data = data;
	return true;
}

static bool run_posted(void)
{
	void (*fn)(void *) = posted_fn;
	posted_fn = NULL;
	if (fn)
		fn(posted_data);
	return fn != NULL;
}

static struct atl_app *delivered_app;
static uint64_t delivered_request, delivered_ids[4];
static char delivered_paths[4][64];
static int n_delivered = -1;

void picked_files_deliver(struct atl_app *app, uint64_t request, const uint64_t *ids, char *const *paths, int n)
{
	delivered_app = app;
	delivered_request = request;
	n_delivered = n;
	for (int i = 0; i < n && i < 4; i++) {
		delivered_ids[i] = ids[i];
		snprintf(delivered_paths[i], sizeof(delivered_paths[i]), "%s", paths[i]);
	}
}

int main(void)
{
	alarm(30);
	// never dereferenced: the tables only compare them
	static char a_, b_, c_, d_;
	struct atl_app *a = (struct atl_app *)&a_, *b = (struct atl_app *)&b_, *c = (struct atl_app *)&c_,
	               *d = (struct atl_app *)&d_;

	uint64_t one = picked_files_grant(a, "/picked/one.txt", 3, 1), two = picked_files_grant(a, "/picked/two.png", 1, 0);
	uint64_t other = picked_files_grant(b, "/picked/b.txt", 1, 2);
	check(one && two && other && one != two && two != other && one != other, "grants get distinct ids, never 0");
	check(!picked_files_grant(NULL, "/picked/none", 1, 3) && was_released(3), "no grant to no app; its token given back");
	check(!picked_files_grant(a, "/picked/no-modes", 0, 4) && was_released(4), "no grant of no modes; its token given back");
	check(one > (uint64_t)1500000000 * 1000000, "ids start from the clock in microseconds, past an earlier run's");
	check(n_released == 2, "only the tokens of grants refused given back");

	char *path = NULL;
	int modes = 0;
	check(picked_files_find(a, two, &path, &modes) && path && !strcmp(path, "/picked/two.png") && modes == 1,
	      "the app's own grant, with its path and modes");
	free(path);
	path = NULL;
	check(!picked_files_find(b, one, &path, &modes) && !path, "not another app's grant");
	check(!picked_files_find(NULL, one, &path, &modes) && !path, "no app owns a grant");
	check(!picked_files_find(a, other + 100, &path, &modes), "no such grant");

	// a pick answered: posted to the asking app's loop, then granted with the asked modes
	check(picked_files_ask(c, 10, 3), "a running app asks");
	struct shell_picked files[] = {{"/picked/c1.txt", 11}, {"/picked/c2.txt", 0}};
	atl_upcall_shell_picked(10, files, 2);
	check(posted_loop == atl_app_loop(c) && n_delivered == -1, "the answer is posted to the app's loop, not delivered in the call");
	check(run_posted() && delivered_app == c && delivered_request == 10 && n_delivered == 2, "the posted answer reaches the app");
	check(!strcmp(delivered_paths[0], "/picked/c1.txt") && !strcmp(delivered_paths[1], "/picked/c2.txt"), "with the paths picked");
	check(picked_files_find(c, delivered_ids[0], &path, &modes) && !strcmp(path, "/picked/c1.txt") && modes == 3,
	      "each a grant of the app's, with the asked modes");
	free(path);

	int before = n_released;
	atl_upcall_shell_picked(10, (struct shell_picked[]){{"/picked/again", 12}}, 1);
	check(!run_posted() && n_released == before + 1 && was_released(12), "a second answer reaches nobody; its token given back");
	atl_upcall_shell_picked(99, (struct shell_picked[]){{"/picked/unknown", 13}}, 1);
	check(!run_posted() && was_released(13), "an answer to nothing asked gives back its token");

	check(picked_files_ask(c, 20, 1), "another pick");
	n_delivered = -1;
	atl_upcall_shell_picked(20, NULL, 0);
	check(run_posted() && delivered_request == 20 && n_delivered == 0, "a cancel reaches the app with no files");

	check(picked_files_ask(c, 21, 0), "a pick nobody takes the result of");
	atl_upcall_shell_picked(21, (struct shell_picked[]){{"/picked/nobody", 14}}, 1);
	check(run_posted() && n_delivered == 0 && was_released(14), "no grant for it; its token given back");

	check(picked_files_ask(c, 22, 1), "a pick whose post fails");
	posts = false;
	atl_upcall_shell_picked(22, (struct shell_picked[]){{"/picked/quit", 15}}, 1);
	posts = true;
	check(!run_posted() && was_released(15), "a loop that took no post: the token given back");

	// app end: grants, requests, posted answers
	check(picked_files_ask(d, 30, 3) && picked_files_ask(d, 31, 3), "two picks of an app that ends");
	atl_upcall_shell_picked(30, (struct shell_picked[]){{"/picked/d.txt", 16}}, 1);
	n_delivered = -1;
	end_app(d, picked_files_app_end);
	check(run_posted() && n_delivered == -1 && was_released(16), "an answer posted before the end: not delivered, token given back");
	atl_upcall_shell_picked(31, (struct shell_picked[]){{"/picked/d2.txt", 17}}, 1);
	check(!run_posted() && was_released(17), "an answer after the end: token given back");
	check(!picked_files_ask(d, 32, 3), "an ended app asks nothing");

	before = n_released;
	end_app(a, picked_files_app_end);
	check(n_released == before + 1 && was_released(1), "an ended app's grants give back their tokens, once each");
	check(!picked_files_find(a, one, &path, &modes), "an ended app's grants are gone");
	check(!picked_files_grant(a, "/picked/late", 1, 18) && was_released(18), "no grant to an ended app; its token given back");
	check(picked_files_find(b, other, &path, &modes), "the other app keeps its grant");
	free(path);
	before = n_released;
	end_app(a, picked_files_app_end);
	check(n_released == before, "a second end gives back nothing");

	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
