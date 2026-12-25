/* SPDX-License-Identifier: MIT */
#ifndef SHARED_TEST_HOOKS_H
#define SHARED_TEST_HOOKS_H

/* Hooks for test scripts, built with the test_hooks option (ATL_TEST_HOOKS); else no-ops. */

#include <stdbool.h>
#include <stdint.h>

struct atl_app;
struct ui_alert;
struct ui_menu_item;
struct ui_window;

#ifdef ATL_TEST_HOOKS
/* With ATL_DIALOG_ANSWERS set (button or item labels or "!cancel", separated by ';'): the next answer
 * as a result for alert as it is now, a disabled or absent button matching nothing; exits 1 when
 * it doesn't match. Else false. Backends ask after each show and each result that leaves the
 * dialog drawn, once onShow and the result's listener have changed the alert. */
bool atl_dialog_scripted(const struct ui_alert *alert, int *which);
/* On the app's main thread: whether there are answers and a Java message, as onShow's, is still due:
 * an answer waits for it, at most 1 s from its first call with *since (atl_uptime_ms) 0. */
bool atl_dialog_answer_waits(int64_t *since);
/* The same answers for a PopupMenu's items: an enabled item's title (one of a submenu included) or
 * "!cancel" (UI_MENU_DISMISSED). */
bool atl_menu_scripted(const struct ui_menu_item *items, int n, int *index);
/* The app's window got its first layout: with ATL_DUMP_VIEWTREE set, prints its view tree. */
void atl_test_window_ready(struct ui_window *window);
/* A Dialog's window is being freed: with ATL_DUMP_VIEWTREE set, prints "dialogfreed:". */
void atl_test_dialog_freed(void);
/* A Drawable's native object was freed: with ATL_DUMP_VIEWTREE set, prints
 * "drawablefreed: <kind>". */
void atl_test_drawable_freed(const char *kind);
/* The view-tree dump of app's window and its shown dialogs (ui_window_dump), printed on its Android
 * main thread once no Java message is due; after 1 s of due ones "dump: busy: …" comes first. From
 * any other thread; returns once it printed (NULL), else the problem, also printed as "dump: …". */
const char *atl_test_dump(struct atl_app *app);
#else
static inline bool atl_dialog_scripted(const struct ui_alert *alert, int *which) { return false; }
static inline bool atl_dialog_answer_waits(int64_t *since) { return false; }
static inline bool atl_menu_scripted(const struct ui_menu_item *items, int n, int *index) { return false; }
static inline void atl_test_window_ready(struct ui_window *window) {}
static inline void atl_test_dialog_freed(void) {}
static inline void atl_test_drawable_freed(const char *kind) {}
static inline const char *atl_test_dump(struct atl_app *app) { return "no test hooks"; }
#endif

#endif
