/* SPDX-License-Identifier: MIT */
/* The none shell backend: it opens no scheme and no file, shares nothing, has no type registry and
 * cancels each pick at once, and prints each call's line once per process. */

#include <stdio.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/upcall.h"
#include "src/slots/shell.h"

static int failures;
static uint64_t answered[4];
static int n_answered, n_files;

void atl_upcall_shell_picked(uint64_t request, const struct shell_picked *files, int n)
{
	if (n_answered < 4)
		answered[n_answered] = request;
	n_answered++;
	n_files += n;
}

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		fprintf(stderr, "FAIL: %s\n", what);
	}
}

// each call twice
static void call_all(void)
{
	for (int i = 0; i < 2; i++) {
		check(!shell_opens_scheme("https"), "no scheme opens");
		shell_open_uri(NULL, "https://example.com");
		check(!shell_opens_files(), "no file opens");
		shell_open_file(NULL, "/tmp/a.txt", "text/plain");
		check(!shell_shares(), "nothing shares");
		shell_share(NULL, &(struct shell_share){.text = "a"});
		char *mime = "untouched";
		check(!shell_mime_of("/tmp/a.txt", &mime) && !strcmp(mime, "untouched"), "no type registry");
		shell_pick(NULL, 7 + i, SHELL_PICK_OPEN, (const char *[]){"*/*"}, 1, NULL, false);
		shell_release(1);
	}
}

static const char *const LINES[] = {
	"shell: none links query",
	"shell: none links open",
	"shell: none files query",
	"shell: none files open",
	"shell: none share query",
	"shell: none share send",
	"shell: none mime query",
	"shell: none pick",
};

int main(void)
{
	alarm(30);
	FILE *out = tmpfile();
	int saved = dup(STDOUT_FILENO);
	fflush(stdout);
	dup2(fileno(out), STDOUT_FILENO);
	call_all();
	fflush(stdout);
	dup2(saved, STDOUT_FILENO);

	rewind(out);
	char line[256];
	size_t n = 0, wanted = sizeof(LINES) / sizeof(*LINES);
	while (fgets(line, sizeof(line), out)) {
		line[strcspn(line, "\n")] = '\0';
		if (n < wanted && strcmp(line, LINES[n])) {
			fprintf(stderr, "FAIL: line %zu: \"%s\", wanted \"%s\"\n", n + 1, line, LINES[n]);
			failures++;
		}
		n++;
	}
	if (n != wanted) {
		fprintf(stderr, "FAIL: %zu lines for two rounds of calls, wanted %zu: one per call\n", n, wanted);
		failures++;
	}
	check(n_answered == 2 && answered[0] == 7 && answered[1] == 8 && !n_files, "each pick cancelled once, in the call");
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
