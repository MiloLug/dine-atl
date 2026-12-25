/* SPDX-License-Identifier: MIT */
/* The none system backend: the clipboard kept in the process, each write moving the count, an
 * all-NULL write emptying it; the keystore's blobs per package and alias; no wallpaper, no push;
 * each call's line printed once per process. */

#include <stdio.h>
#include <stdlib.h>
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

static bool holds(const char *pkg, const char *alias, const char *blob)
{
	void *got = NULL;
	size_t len = 0;
	int64_t created = -1;
	enum system_keystore_found found = system_keystore_get(pkg, alias, &got, &len, &created);
	bool ok = blob ? found == SYSTEM_KEYSTORE_FOUND && len == strlen(blob) && !memcmp(got, blob, len) && created > 0
	               : found == SYSTEM_KEYSTORE_ABSENT;
	free(got);
	return ok;
}

static size_t count_aliases(const char *pkg)
{
	char **aliases;
	size_t n;
	if (!system_keystore_aliases(pkg, &aliases, &n))
		return (size_t)-1;
	for (size_t i = 0; i < n; i++)
		free(aliases[i]);
	free(aliases);
	return n;
}

static void call_keystore(void)
{
	check(system_keystore_put("a.pkg", "k", "one", 3) && system_keystore_put("a.pkg", "k", "two", 3),
	      "a put over an alias");
	check(holds("a.pkg", "k", "two"), "a get gives the last put, with its creation time");
	check(system_keystore_put("a.pkg", "z", "", 0) && holds("a.pkg", "z", ""), "an empty blob");
	check(system_keystore_put("b.pkg", "k", "other", 5) && holds("a.pkg", "k", "two") && holds("b.pkg", "k", "other"),
	      "the same alias in another package is another key");
	check(count_aliases("a.pkg") == 2 && count_aliases("b.pkg") == 1, "aliases per package");
	check(system_keystore_delete("a.pkg", "z") && holds("a.pkg", "z", NULL) && system_keystore_delete("a.pkg", "z"),
	      "a delete, again on nothing");
	check(system_keystore_clear("a.pkg") && holds("a.pkg", "k", NULL) && count_aliases("a.pkg") == 0,
	      "a clear empties the package");
	check(holds("b.pkg", "k", "other"), "a clear leaves other packages");
	check(system_keystore_clear("b.pkg") && count_aliases("b.pkg") == 0, "the second package cleared");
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
		call_keystore();
		check(!system_wallpaper_allowed(), "setting the wallpaper isn't allowed");
		system_wallpaper_set_png("png", 3);
		check(!system_push_available(), "no push");
		system_push_export("a.pkg");
		system_push_register("a.pkg", "token");
	}
}

static const char *const LINES[] = {
	"system: none clipboard count",
	"system: none clipboard write",
	"system: none clipboard kinds",
	"system: none clipboard read",
	"system: none keystore put",
	"system: none keystore get",
	"system: none keystore aliases",
	"system: none keystore delete",
	"system: none keystore clear",
	"system: none wallpaper allowed",
	"system: none wallpaper set",
	"system: none push available",
	"system: none push export",
	"system: none push register",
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
