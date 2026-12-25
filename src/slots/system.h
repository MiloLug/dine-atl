/* SPDX-License-Identifier: MIT */
#ifndef SLOTS_SYSTEM_H
#define SLOTS_SYSTEM_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <stdlib.h>

/* system slot: what the host keeps for its apps: the clipboard, secrets, the wallpaper, push. Any
 * thread may make any call, UIKit's included. Changes come back through upcall.h's system part. */

/* One clipboard item, UTF-8; NULL for a kind it lacks. */
struct system_clip {
	char *text;
	char *html;
	char *uri;
};
static inline void system_clip_free(struct system_clip *clip)
{
	free(clip->text);
	free(clip->html);
	free(clip->uri);
}

/* The host's one clipboard, shared by every app. The count rises at each change to it, Dine's own
 * writes included; it and the kinds never prompt the person. */
uint64_t system_clipboard_count(void);
void system_clipboard_kinds(bool *text, bool *html, bool *uri);
/* A copy of the item for the caller to free; false, all NULL, when there is none or the person
 * refused. May block on iOS's paste prompt: hold no lock another thread needs. */
bool system_clipboard_read(struct system_clip *out);
/* Replaces the item, or empties the clipboard with all NULL; clip stays the caller's. Returns the
 * count of this write, which the backend doesn't raise again for it. */
uint64_t system_clipboard_write(const struct system_clip *clip);

/* A store of byte blobs by package and alias. A false or FAILED is the host's store failing, which
 * the backend logs. */
enum system_keystore_found {
	SYSTEM_KEYSTORE_ABSENT,
	SYSTEM_KEYSTORE_FOUND,
	SYSTEM_KEYSTORE_FAILED,
};
/* Replaces what the alias held; its creation time becomes now. */
bool system_keystore_put(const char *pkg, const char *alias, const void *blob, size_t len);
/* The outputs are set only when FOUND: a blob to free, never NULL, and its creation time in ms
 * since 1970, -1 when the host keeps none. */
enum system_keystore_found system_keystore_get(const char *pkg, const char *alias, void **blob, size_t *len,
                                               int64_t *created_ms);
/* True when the alias holds nothing afterwards, so also when it held nothing before. */
bool system_keystore_delete(const char *pkg, const char *alias);
/* The package's aliases in no order; the caller frees each and the array. */
bool system_keystore_aliases(const char *pkg, char ***aliases, size_t *n);
/* Deletes all the package's blobs. */
bool system_keystore_clear(const char *pkg);

/* Whether an app may set the host's wallpaper. */
bool system_wallpaper_allowed(void);
/* The bytes are the caller's: a backend that finishes later copies them. */
void system_wallpaper_set_png(const void *png, size_t len);

/* Whether the host has UnifiedPush. */
bool system_push_available(void);
/* Lets the host's distributor reach the package; once per package and process. */
void system_push_export(const char *pkg);
/* Asks for an endpoint for the token; it comes through atl_upcall_push_endpoint, or never. */
void system_push_register(const char *pkg, const char *token);

#endif
