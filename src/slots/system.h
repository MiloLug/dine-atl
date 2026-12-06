#ifndef SLOTS_SYSTEM_H
#define SLOTS_SYSTEM_H

#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>

/* system slot: what the OS keeps or runs on an app's behalf; the same for every app, so no call
 * names one. Changes come back through upcall.h's system part. Every call takes any thread. */

/* One item of the host clipboard: UTF-8, malloc'd; NULL fields are absent. */
struct system_clip {
	char *text, *html, *uri;
};

static inline void system_clip_free(struct system_clip *clip)
{
	free(clip->text);
	free(clip->html);
	free(clip->uri);
	*clip = (struct system_clip){0};
}

/* The host clipboard's change count: it grows whenever anyone, Dine included, copies or clears. */
uint64_t system_clipboard_count(void);
/* What the host clipboard holds, without reading it (no paste prompt on iOS). */
void system_clipboard_kinds(bool *text, bool *html, bool *uri);
/* The host clipboard's item; false, with out empty, when it holds none of the three or the person
 * refused. May wait for the person (ios: the paste prompt for another app's copy). */
bool system_clipboard_read(struct system_clip *out);
/* Replaces the host clipboard with clip, or empties it when all three fields are NULL: the count
 * after the write. This write never shows up later as another change. */
uint64_t system_clipboard_write(const struct system_clip *clip);

#endif
