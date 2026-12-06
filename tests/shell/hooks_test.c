/* The shell slot's test hooks in front of a fake backend: the machine's answers and calls until a
 * take; then the test shell's, which opens and shares only what it is told, ignoring case, and logs
 * its calls without reaching the machine; the machine's again after. */

#include <stdio.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/shell_hooks.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static int machine_uris, machine_files, machine_shares;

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
	check(machine_uris == 1 && machine_files == 1 && machine_shares == 1, "the machine's calls before a take");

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

	atl_test_shell_set(false);
	check(atl_shell_opens_scheme("machine") && atl_shell_opens_files() && atl_shell_shares(), "the machine's answers again");
	atl_shell_open_uri(NULL, "machine:b");
	atl_shell_share(NULL, &(struct shell_share){.text = "b"});
	check(machine_uris == 2 && machine_shares == 2 && log_is(""), "the machine's calls again, unlogged");

	atl_test_shell_set(true);
	check(!atl_shell_shares(), "a new take shares nothing");
	atl_test_shell_set(false);

	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
