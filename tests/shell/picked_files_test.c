/* The picked files' grants: each answers only its own app, with its path and modes, until the app
 * ends. */

#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/picked_files.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		fprintf(stderr, "FAIL: %s\n", what);
	}
}

int main(void)
{
	alarm(30);
	// never dereferenced: the table only compares them
	static char a_, b_;
	struct atl_app *a = (struct atl_app *)&a_, *b = (struct atl_app *)&b_;

	uint64_t one = picked_files_grant(a, "/picked/one.txt", 3), two = picked_files_grant(a, "/picked/two.png", 1);
	uint64_t other = picked_files_grant(b, "/picked/b.txt", 1);
	check(one && two && other && one != two && two != other && one != other, "grants get distinct ids, never 0");
	check(!picked_files_grant(NULL, "/picked/none", 1), "no grant to no app");
	check(one > (uint64_t)1500000000 * 1000000, "ids start from the clock in microseconds, past an earlier run's");

	char *path = NULL;
	int modes = 0;
	check(picked_files_find(a, two, &path, &modes) && path && !strcmp(path, "/picked/two.png") && modes == 1,
	      "the app's own grant, with its path and modes");
	free(path);
	path = NULL;
	check(!picked_files_find(b, one, &path, &modes) && !path, "not another app's grant");
	check(!picked_files_find(NULL, one, &path, &modes) && !path, "no app owns a grant");
	check(!picked_files_find(a, other + 100, &path, &modes), "no such grant");

	picked_files_app_end(a);
	check(!picked_files_find(a, one, &path, &modes), "an ended app's grants are gone");
	check(!picked_files_grant(a, "/picked/late", 1), "no grant to an ended app");
	check(picked_files_find(b, other, &path, &modes), "the other app keeps its grant");
	free(path);

	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
