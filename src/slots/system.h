#ifndef SLOTS_SYSTEM_H
#define SLOTS_SYSTEM_H

#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>

/* system slot: what the OS keeps or runs on an app's behalf. The clipboard and the wallpaper are
 * the same for every app; the keystore's and push's calls name the app's package. Changes come back
 * through upcall.h's system part. Every call takes any thread. */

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

/* The keystore: opaque blobs per package and alias. false and SYSTEM_KEYSTORE_FAILED: the host's
 * store refused or failed, its reason logged. */
enum system_keystore_found {
	SYSTEM_KEYSTORE_ABSENT,
	SYSTEM_KEYSTORE_FOUND,
	SYSTEM_KEYSTORE_FAILED,
};

/* Stores blob under alias in place of what alias held, created now. */
bool system_keystore_put(const char *pkg, const char *alias, const void *blob, size_t len);
/* FOUND: *blob malloc'd; *created_ms its creation time in ms since the epoch, -1 when the host
 * doesn't know it. */
enum system_keystore_found system_keystore_get(const char *pkg, const char *alias, void **blob, size_t *len,
                                               int64_t *created_ms);
/* true: alias holds nothing now, whether it held something before or not. */
bool system_keystore_delete(const char *pkg, const char *alias);
/* The package's aliases, in no order: *aliases and each of them malloc'd. */
bool system_keystore_aliases(const char *pkg, char ***aliases, size_t *n);
/* Deletes every blob of pkg. */
bool system_keystore_clear(const char *pkg);

/* Whether apps may set the host's wallpaper. */
bool system_wallpaper_allowed(void);
/* Sets the host's wallpaper to the PNG; the data is the caller's again on return. */
void system_wallpaper_set_png(const void *png, size_t len);

/* UnifiedPush: a distributor on the host gives an app's registrations endpoints and brings their
 * messages (atl_upcall_push_endpoint, atl_upcall_push_message). */
bool system_push_available(void);
/* The distributor reaches pkg from now on. Once per package and process. */
void system_push_export(const char *pkg);
/* Asks the distributor for an endpoint for pkg's registration token. */
void system_push_register(const char *pkg, const char *token);

#endif
