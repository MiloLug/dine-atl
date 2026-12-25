/* SPDX-License-Identifier: MIT */
/* The shell slot's test hooks in front of a fake backend: the machine's answers and calls until a
 * take; then the test shell's, which opens and shares only what it is told, ignoring case, logs its
 * calls without reaching the machine and answers picks when told; the machine's again after. */

#include <stdio.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/shell_hooks.h"
#include "src/shared/upcall.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static int machine_uris, machine_files, machine_shares, machine_picks, machine_releases;

void shell_pick(struct atl_app *app, uint64_t request, enum shell_pick_kind kind, const char *const *mimes, int n_mimes,
                const char *name, bool multiple)
{
	machine_picks++;
}

void shell_release(uint64_t token)
{
	machine_releases++;
}

static uint64_t answered[8], answer_tokens[8];
static int n_answered, answer_files[8];
static char answer_path[64];

void atl_upcall_shell_picked(uint64_t request, const struct shell_picked *files, int n)
{
	if (n_answered < 8) {
		answered[n_answered] = request;
		answer_files[n_answered] = n;
		answer_tokens[n_answered] = n ? files[0].token : 0;
		if (n)
			snprintf(answer_path, sizeof(answer_path), "%s", files[n - 1].path);
	}
	n_answered++;
}

bool shell_opens_scheme(const char *scheme)
{
	return !strcmp(scheme, "machine");
}

void shell_open_uri(struct atl_app *app, const char *uri)
{
	machine_uris++;
}

bool shell_opens_files(void)
{
	return true;
}

void shell_open_file(struct atl_app *app, const char *path, const char *mime)
{
	machine_files++;
}

bool shell_shares(void)
{
	return true;
}

void shell_share(struct atl_app *app, const struct shell_share *share)
{
	machine_shares++;
}

static bool log_is(const char *wanted)
{
	char log[ATL_TEST_SHELL_LOG + sizeof("overflow\n")];
	atl_test_shell_take_log(log, sizeof(log));
	if (strcmp(log, wanted))
		printf("log: \"%s\", wanted \"%s\"\n", log, wanted);
	return !strcmp(log, wanted);
}

int main(void)
{
	alarm(30);
	check(atl_shell_opens_scheme("machine") && !atl_shell_opens_scheme("https"), "the machine's schemes before a take");
	check(atl_shell_opens_files(), "the machine's files before a take");
	check(atl_shell_shares(), "the machine shares before a take");
	atl_shell_open_uri(NULL, "machine:a");
	atl_shell_open_file(NULL, "/a", NULL);
	atl_shell_share(NULL, &(struct shell_share){.text = "a"});
	atl_shell_pick(NULL, 1, SHELL_PICK_OPEN, NULL, 0, NULL, false);
	atl_shell_release(5);
	check(machine_uris == 1 && machine_files == 1 && machine_shares == 1 && machine_picks == 1 && machine_releases == 1,
	      "the machine's calls before a take");

	atl_test_shell_set(true);
	check(!atl_shell_opens_scheme("machine") && !atl_shell_opens_files() && !atl_shell_shares(),
	      "an empty test shell opens and shares nothing");
	atl_test_shell_opens((const char *const[]){"https", "mailto"}, 2, true);
	check(atl_shell_opens_scheme("HTTPS") && atl_shell_opens_scheme("mailto") && !atl_shell_opens_scheme("http"),
	      "the test shell's schemes, ignoring case");
	check(atl_shell_opens_files(), "the test shell's files");
	atl_shell_open_uri(NULL, "https://example.com");
	atl_shell_open_file(NULL, "/b.txt", "text/plain");
	atl_shell_open_file(NULL, "/c", NULL);
	atl_shell_open_file(NULL, "/d\n", NULL);
	check(machine_uris == 1 && machine_files == 1, "no call reaches the machine");
	check(log_is("links open https://example.com\nfiles open /b.txt text/plain\nfiles open /c null\nfiles open /d\\n null\n"),
	      "the calls logged, a path's newline escaped");
	check(log_is(""), "a take empties the log");

	atl_test_shell_shares(true);
	check(atl_shell_shares() && atl_shell_opens_files(), "shares beside what it opens");
	struct shell_share_file files[] = {{"/d/a.txt", "a b.txt", "text/plain"}, {"/d/c", "c", NULL}, {"/d/e\nf", "e\\f", "x/\n"}};
	atl_shell_share(NULL, &(struct shell_share){"two\nlines \\n", "a\nsubject", files, 3});
	atl_shell_share(NULL, &(struct shell_share){NULL, NULL, NULL, 0});
	check(machine_shares == 1, "no share reaches the machine");
	check(log_is("share subject a\\nsubject\nshare file /d/a.txt text/plain a b.txt\nshare file /d/c null c\n"
	             "share file /d/e\\nf x/\\n e\\\\f\n"
	             "share text two\\nlines \\\\n\n"
	             "share subject null\nshare text null\n"),
	      "the shares logged, each value's newlines and backslashes escaped");
	atl_test_shell_opens((const char *const[]){"https"}, 1, false);
	check(atl_shell_shares(), "a new open answer keeps the share answer");

	char uri[200];
	memset(uri, 'a', sizeof(uri) - 1);
	uri[sizeof(uri) - 1] = '\0';
	for (int i = 0; i < ATL_TEST_SHELL_LOG / 100; i++)
		atl_shell_open_uri(NULL, uri);
	char log[ATL_TEST_SHELL_LOG + sizeof("overflow\n")];
	atl_test_shell_take_log(log, sizeof(log));
	size_t len = strlen(log);
	check(len > sizeof("overflow\n") && !strcmp(log + len - strlen("overflow\n"), "overflow\n"), "a full log ends with overflow");
	check(strlen(log) - strlen("overflow\n") <= ATL_TEST_SHELL_LOG && log[len - strlen("overflow\n") - 1] == '\n',
	      "whole lines before the overflow");

	atl_test_shell_opens((const char *const[]){"dine"}, 1, false);
	check(atl_shell_opens_scheme("dine") && !atl_shell_opens_scheme("https") && !atl_shell_opens_files(), "a new answer replaces the last");

	check(log_is("") && !atl_test_shell_answer_pick(NULL, 0) && n_answered == 0, "no pick waits");
	atl_shell_pick(NULL, 11, SHELL_PICK_OPEN, (const char *const[]){"image/*", "text/plain"}, 2, NULL, true);
	atl_shell_pick(NULL, 12, SHELL_PICK_CREATE, NULL, 0, "a\nb.txt", false);
	atl_shell_pick(NULL, 13, SHELL_PICK_OPEN, (const char *const[]){"*/*"}, 1, NULL, false);
	check(machine_picks == 1 && n_answered == 0, "no pick reaches the machine or is answered unasked");
	check(log_is("pick open image/*,text/plain null multiple\npick create null a\\nb.txt one\npick open */* null one\n"),
	      "the picks logged");
	check(atl_test_shell_answer_pick((const char *const[]){"/p/1", "/p/2"}, 2) && n_answered == 1 && answered[0] == 11
	          && answer_files[0] == 2 && !strcmp(answer_path, "/p/2"),
	      "an answer goes to the oldest pick, with its files");
	uint64_t test_token = answer_tokens[0];
	check(test_token && test_token != 1, "the test shell's files hold tokens");
	check(atl_test_shell_answer_pick(NULL, 0) && n_answered == 2 && answered[1] == 12 && !answer_files[1], "an answer of none cancels");
	atl_shell_release(test_token);
	atl_shell_release(7);
	check(machine_releases == 2 && log_is("release 1\n"), "the test shell's token goes back to it, the machine's to the machine");

	atl_test_shell_set(false);
	check(n_answered == 3 && answered[2] == 13 && !answer_files[2], "giving the test shell back cancels the picks that wait");
	atl_shell_release(test_token);
	check(machine_releases == 2 && log_is("release 1\n"), "a test shell's token goes back to it after the take too");
	check(atl_shell_opens_scheme("machine") && atl_shell_opens_files() && atl_shell_shares(), "the machine's answers again");
	atl_shell_open_uri(NULL, "machine:b");
	atl_shell_share(NULL, &(struct shell_share){.text = "b"});
	atl_shell_pick(NULL, 14, SHELL_PICK_OPEN, NULL, 0, NULL, false);
	check(machine_uris == 2 && machine_shares == 2 && machine_picks == 2 && log_is(""), "the machine's calls again, unlogged");

	atl_test_shell_set(true);
	check(!atl_shell_shares(), "a new take shares nothing");
	atl_test_shell_set(false);

	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
