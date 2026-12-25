/* SPDX-License-Identifier: MIT */
#ifndef SHARED_CLIPBOARD_SERVICE_H
#define SHARED_CLIPBOARD_SERVICE_H

#include <stdbool.h>
#include <stdint.h>

/* The system slot's clipboard for every app: which apps hear its changes, as ClipboardService's
 * listeners. No JNI: ATLClipboard's natives deliver (android_atl_ATLClipboard.c). Any thread. */

struct atl_app;

/* While app watches, each atl_upcall_clipboard_changed posts clipboard_service_deliver to its main
 * thread with the host clipboard's count at the upcall. */
void clipboard_service_watch(struct atl_app *app, bool watch);
void clipboard_service_app_end(struct atl_app *app);
/* ATLClipboard's natives': on app's main thread, after a change while it watched. */
void clipboard_service_deliver(struct atl_app *app, uint64_t count);

#endif
