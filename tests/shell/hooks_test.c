/* The shell slot's test hooks in front of a fake backend: the machine's answers and calls until a
 * take; then the test shell's, which opens only what it is told, ignoring case, and logs its
 * opening calls without reaching the machine; the machine's again after. */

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

static int machine_uris, machine_files;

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
	atl_shell_open_uri(NULL, "machine:a");
	atl_shell_open_file(NULL, "/a", NULL);
	check(machine_uris == 1 && machine_files == 1, "the machine's calls before a take");

	atl_test_shell_set(true);
	check(!atl_shell_opens_scheme("machine") && !atl_shell_opens_files(), "an empty test shell opens nothing");
	atl_test_shell_opens((const char *const[]){"https", "mailto"}, 2, true);
	check(atl_shell_opens_scheme("HTTPS") && atl_shell_opens_scheme("mailto") && !atl_shell_opens_scheme("http"),
	      "the test shell's schemes, ignoring case");
	check(atl_shell_opens_files(), "the test shell's files");
	atl_shell_open_uri(NULL, "https://example.com");
	atl_shell_open_file(NULL, "/b.txt", "text/plain");
	atl_shell_open_file(NULL, "/c", NULL);
	check(machine_uris == 1 && machine_files == 1, "no call reaches the machine");
	check(log_is("links open https://example.com\nfiles open /b.txt text/plain\nfiles open /c null\n"), "the calls logged");
	check(log_is(""), "a take empties the log");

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
	check(atl_shell_opens_scheme("machine") && atl_shell_opens_files(), "the machine's answers again");
	atl_shell_open_uri(NULL, "machine:b");
	check(machine_uris == 2 && log_is(""), "the machine's calls again, unlogged");

	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
