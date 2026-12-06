/* The none system backend: the clipboard kept in the process, each write moving the count, an
 * all-NULL write emptying it, and each call's line printed once per process. */

#include <stdio.h>
#include <string.h>
#include <unistd.h>

#include "src/slots/system.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		fprintf(stderr, "FAIL: %s\n", what);
	}
}

static bool same(const char *a, const char *b)
{
	return a == b || (a && b && !strcmp(a, b));
}

// each call twice
static void call_all(void)
{
	for (int i = 0; i < 2; i++) {
		uint64_t before = system_clipboard_count();
		char text[] = "plain", html[] = "<b>plain</b>";
		uint64_t after = system_clipboard_write(&(struct system_clip){.text = text, .html = html});
		check(after != before && after == system_clipboard_count(), "a write moves the count and returns it");
		text[0] = html[0] = 'X';
		bool has_text, has_html, has_uri;
		system_clipboard_kinds(&has_text, &has_html, &has_uri);
		check(has_text && has_html && !has_uri, "the kinds written");
		struct system_clip read;
		check(system_clipboard_read(&read) && same(read.text, "plain") && same(read.html, "<b>plain</b>") && !read.uri,
		      "a read gives a copy of the item written");
		system_clip_free(&read);

		check(system_clipboard_write(&(struct system_clip){0}) == after + 1, "a clear moves the count too");
		system_clipboard_kinds(&has_text, &has_html, &has_uri);
		check(!has_text && !has_html && !has_uri, "nothing after a clear");
		check(!system_clipboard_read(&read) && !read.text && !read.html && !read.uri, "an empty read");
	}
}

static const char *const LINES[] = {
	"system: none clipboard count",
	"system: none clipboard write",
	"system: none clipboard kinds",
	"system: none clipboard read",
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
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
