/* SPDX-License-Identifier: MIT */
#ifndef GTK_CRASH_WINDOW_H
#define GTK_CRASH_WINDOW_H

#include <gtk/gtk.h>
#include <stdbool.h>

#include "src/shared/failure.h"

/* The window "<app> has stopped", in a process of its own: this executable again, with
 * CRASH_WINDOW_OPTION as its first argument and crash_window_main's after it. */
#define CRASH_WINDOW_OPTION "--crash-window"

/* First in main(): what a crash needs is kept from here, before the process changes its environment or
 * runs out of descriptors. */
void crash_window_init(void);

/* The window opens once this process has ended, or after 5 s. report: its path, NULL for none. False,
 * after printing why, when it couldn't be started, and when ATL_CRASH_WINDOW turns it off. Any thread. */
bool atl_crash_window(const struct atl_failure *failure, const char *report);

/* argv: the failure's code, the app's name and, if there is one, the report's path. */
int crash_window_main(int argc, char **argv);

/* In the environment's language. */
GtkWidget *crash_window_new(enum atl_failure_code code, const char *app, const char *report);

#endif
