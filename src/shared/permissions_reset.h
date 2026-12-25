/* SPDX-License-Identifier: MIT */
#ifndef SHARED_PERMISSIONS_RESET_H
#define SHARED_PERMISSIONS_RESET_H

/* Temporary (:=general-todo::DINE-18=:): Dine's launcher button, until a per-app permissions screen replaces it. A
 * marker in the prefix that ATLPermissions takes at its next read of the stored answers, deleting
 * every package's. */

#define ATL_PERMISSIONS_RESET_MARKER "permissions-reset"

/* Leaves the marker in prefix: 0, also when prefix doesn't exist (no answers to reset); -1 with
 * errno. Any thread; no VM. */
int atl_permissions_reset(const char *prefix);

#endif
