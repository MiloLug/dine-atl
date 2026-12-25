/* SPDX-License-Identifier: MIT */
#ifndef MAIN_ACTIONS_H
#define MAIN_ACTIONS_H

#include <gio/gio.h>

/* Adds startActivity, startService and sendBroadcast (doc/DBusIntentApi.md), before the application
 * registers. */
void actions_add(GApplication *application);

#endif
