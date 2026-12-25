/* SPDX-License-Identifier: MIT */
#ifndef SLOTS_SHELL_H
#define SLOTS_SHELL_H

#include <stdbool.h>
#include <stdint.h>

/* shell slot: what the OS opens for an app. Queries take any thread; the opening calls run on the
 * app's Android main thread and don't wait for the app that opens. */

struct atl_app;

/* Whether the host opens links of the scheme (lower case, no colon). */
bool shell_opens_scheme(const char *scheme);
/* Opens uri, whose scheme the host opens, in the host's app for it; a failure is logged. */
void shell_open_uri(struct atl_app *app, const char *uri);
/* Whether the host offers a file to its apps that open it. */
bool shell_opens_files(void);
/* Offers the file at path, of the MIME type mime (NULL: unknown), to the host's apps that open it. */
void shell_open_file(struct atl_app *app, const char *path, const char *mime);

struct shell_share_file {
	const char *path;
	const char *name; // what the person sees
	const char *mime; // NULL: unknown
};

/* NULL text or subject: none. */
struct shell_share {
	const char *text;
	const char *subject;
	const struct shell_share_file *files;
	int n_files;
};

/* Whether the host has a sheet that shares text and files with its apps. */
bool shell_shares(void);
/* Shows the host's share sheet for share, which is valid for the call only; nothing comes back to
 * the app. Logs "shell: share shown" and "shell: share dismissed <how>" when the sheet shows and goes. */
void shell_share(struct atl_app *app, const struct shell_share *share);

/* The MIME type the host's type registry gives the file at path, in *mime (malloc'd; NULL: the
 * registry doesn't know it). False: the host has no type registry, *mime untouched. Any thread. */
bool shell_mime_of(const char *path, char **mime);

enum shell_pick_kind {
	SHELL_PICK_OPEN, // existing files
	SHELL_PICK_CREATE, // a new file the backend makes, empty, where the person says, under name
};

/* Shows the host's picker for request over the app's window: files of the MIME types (a subtype may
 * be a wildcard; none: any file), several when multiple. Answers with atl_upcall_shell_picked once,
 * from any thread, also when the picker can't show or goes away without a pick. */
void shell_pick(struct atl_app *app, uint64_t request, enum shell_pick_kind kind, const char *const *mimes, int n_mimes,
                const char *name, bool multiple);
/* Gives back the access a picked file's token holds (iOS: its security scope). 0 and tokens the
 * backend didn't give are nothing. Any thread. */
void shell_release(uint64_t token);

#endif
