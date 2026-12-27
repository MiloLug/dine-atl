/* SPDX-License-Identifier: MIT */
#ifndef HOST_GTK_H
#define HOST_GTK_H

#include <gio/gio.h>

/* Before the app runs: the desktop's brightness back if a run ended without restoring it, and
 * again at the application's shutdown. */
void host_gtk_init(GApplication *application);

/* The app's exit status, 0 before its end. */
int host_gtk_end_status(void);

#endif
