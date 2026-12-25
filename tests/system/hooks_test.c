/* SPDX-License-Identifier: MIT */
/* The system slot's test hooks in front of a fake backend: the machine's clipboard until a take,
 * then the test host's, empty, whose writes and another app's copies move the count and call the
 * upcall; each switch moving the count past any the other side gave; the machine's again after.
 * The machine's wallpaper until a take, then the test one, allowed, keeping a copy of each PNG. */

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/system_hooks.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static bool same(const char *a, const char *b)
{
	return a == b || (a && b && !strcmp(a, b));
}

static uint64_t machine_count = 41;
static int machine_writes, machine_reads, upcalls;

uint64_t system_clipboard_count(void)
{
	return machine_count;
}

void system_clipboard_kinds(bool *text, bool *html, bool *uri)
{
	*text = true;
	*html = *uri = false;
}

bool system_clipboard_read(struct system_clip *out)
{
	machine_reads++;
	*out = (struct system_clip){.text = strdup("machine")};
	return true;
}

uint64_t system_clipboard_write(const struct system_clip *clip)
{
	machine_writes++;
	return ++machine_count;
}

void atl_upcall_clipboard_changed(void)
{
	upcalls++;
}

static int machine_wallpaper_sets;

bool system_wallpaper_allowed(void)
{
	return false;
}

void system_wallpaper_set_png(const void *png, size_t len)
{
	machine_wallpaper_sets++;
}

static void wallpaper(void)
{
	size_t len;
	check(!atl_system_wallpaper_allowed(), "the machine's wallpaper first");
	atl_system_wallpaper_set_png("png", 3);
	check(machine_wallpaper_sets == 1 && !atl_test_system_wallpaper_png(&len), "a set reaches the machine's");

	atl_test_system_set_wallpaper(true);
	check(atl_system_wallpaper_allowed(), "the test wallpaper is allowed");
	check(!atl_test_system_wallpaper_png(&len), "nothing set since the take");
	char png[] = "one";
	atl_system_wallpaper_set_png(png, 3);
	png[0] = 'X';
	void *got = atl_test_system_wallpaper_png(&len);
	check(got && len == 3 && !memcmp(got, "one", 3), "the test wallpaper keeps a copy of the PNG");
	free(got);
	check(machine_wallpaper_sets == 1, "the machine's wallpaper rests meanwhile");

	atl_test_system_set_wallpaper(false);
	check(!atl_system_wallpaper_allowed() && !atl_test_system_wallpaper_png(&len), "the machine's wallpaper again");
	atl_system_wallpaper_set_png("two", 3);
	check(machine_wallpaper_sets == 2, "a set reaches the machine's again");
}

int main(void)
{
	alarm(30);
	struct system_clip clip;
	bool text, html, uri;
	uint64_t machine = atl_system_clipboard_count();
	check(atl_system_clipboard_read(&clip) && same(clip.text, "machine") && machine_reads == 1, "the machine's clipboard first");
	system_clip_free(&clip);
	check(atl_system_clipboard_write(&(struct system_clip){.text = "x"}) == atl_system_clipboard_count() && machine_writes == 1,
	      "a write reaches the machine's and returns its count");
	check(!atl_test_system_host_item(&clip), "no test host item without the test host");
	check(upcalls == 0, "the machine's writes leave the upcall to its backend");

	machine = atl_system_clipboard_count();
	atl_test_system_set_clipboard(true);
	uint64_t test = atl_system_clipboard_count();
	check(upcalls == 1 && test > machine, "a take moves the count up and calls the upcall");
	atl_system_clipboard_kinds(&text, &html, &uri);
	check(!text && !html && !uri && !atl_system_clipboard_read(&clip), "the test host starts empty");

	char own_text[] = "own", own_uri[] = "https://example.com/";
	uint64_t written = atl_system_clipboard_write(&(struct system_clip){.text = own_text, .uri = own_uri});
	own_text[0] = own_uri[0] = 'X';
	check(written > test && written == atl_system_clipboard_count(), "a test write moves the count up and returns it");
	check(upcalls == 2, "a test write calls the upcall, as iOS's does");
	check(machine_writes == 1 && machine_reads == 1, "the machine's clipboard rests meanwhile");
	check(atl_test_system_host_item(&clip) && same(clip.text, "own") && !clip.html && same(clip.uri, "https://example.com/"),
	      "the test host keeps a copy of what was written");
	system_clip_free(&clip);

	atl_test_system_host_copy(&(struct system_clip){.html = "<i>other</i>"});
	check(upcalls == 3 && atl_system_clipboard_count() > written, "another app's copy moves the count up and calls the upcall");
	atl_system_clipboard_kinds(&text, &html, &uri);
	check(!text && html && !uri, "the kinds of the copy");
	check(atl_system_clipboard_read(&clip) && !clip.text && same(clip.html, "<i>other</i>") && !clip.uri, "a read gives the copy");
	system_clip_free(&clip);
	atl_system_clipboard_write(&(struct system_clip){0});
	check(!atl_test_system_host_item(&clip), "an all-NULL write empties it");

	uint64_t last_test = atl_system_clipboard_count();
	machine_count = last_test & 0xffffffff; // a machine count that equals the test host's low bits
	atl_test_system_set_clipboard(false);
	check(upcalls == 5 && atl_system_clipboard_count() > last_test, "a release moves the count past the test host's");
	check(atl_system_clipboard_count() > machine, "and past the machine's before the take");
	check(atl_system_clipboard_read(&clip) && same(clip.text, "machine"), "the machine's clipboard again");
	system_clip_free(&clip);
	atl_test_system_host_copy(&(struct system_clip){.text = "lost"});
	check(upcalls == 5, "another app's copy needs the test host");

	wallpaper();

	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
