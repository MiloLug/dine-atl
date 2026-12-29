/* SPDX-License-Identifier: MIT */
#ifndef ATL_FAILURE_H
#define ATL_FAILURE_H

#include <stdbool.h>
#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

/* Why an app, or the VM under all of them, failed: a code that never changes its meaning, the texts of
 * the window that tells the user, and the report. No call here needs the VM. */

enum atl_failure_code {
	ATL_FAILURE_EXCEPTION,         // A01
	ATL_FAILURE_OUT_OF_MEMORY,     // A02
	ATL_FAILURE_OWN_HANDLER,       // A03: the app's own crash handler ended it
	ATL_FAILURE_JNI,               // A04
	ATL_FAILURE_REFERENCES,        // A05: too many native references
	ATL_FAILURE_FINALIZER,         // A06
	ATL_FAILURE_HUNG,              // A07
	ATL_FAILURE_START_HUNG,        // A08
	ATL_FAILURE_NO_NATIVE_CODE,    // A09
	ATL_FAILURE_NO_START,          // A10: its package can't be loaded
	ATL_FAILURE_NOT_OVER,          // A11: its last run hasn't finished ending
	ATL_FAILURE_VM_STUCK,          // D01
	ATL_FAILURE_OUTSIDE_APPS,      // D02: an exception on a thread of no app
	ATL_FAILURE_NO_VM,             // D03: the VM can't be made
	ATL_FAILURE_CODES,
};

/* "A01" */
const char *atl_failure_id(enum atl_failure_code code);

/* The window's texts. language is a language tag or a locale's name (es-MX, es_ES.UTF-8): Spanish, or
 * English for every other one and NULL. A07's and A08's ask whether to wait, D01's too. */

/* With the app's name in it, cut to size. app: never NULL, also for an A10 or A11 whose label can't be read
 * (then the name the host shows, or the APK's file name); the D codes leave it out. */
void atl_failure_title(enum atl_failure_code code, const char *language, const char *app, char *title, size_t size);
const char *atl_failure_message(enum atl_failure_code code, const char *language);

enum atl_failure_label {
	ATL_LABEL_CLOSE,
	ATL_LABEL_WAIT,
	ATL_LABEL_QUIT, // Dine
	ATL_LABEL_DETAILS,
	ATL_LABEL_COPY,
	ATL_LABEL_COPIED, // in its place after it, and read aloud
	ATL_FAILURE_LABELS,
};
const char *atl_failure_label(enum atl_failure_label label, const char *language);

/* Text of any origin, UTF-8 or not; NULL for what isn't known or doesn't apply. */
struct atl_failure {
	enum atl_failure_code code;
	const char *app; // its name as the user knows it
	const char *package;
	const char *version;
	const char *thread;
	const char *summary; // one line: the exception's class and message
	const char *details; // the stack trace
	const char *apps;    // D01: a line per app with its state
	const char *threads; // A06 to A08 and D01
};

/* Prints "atl: app failed: <code> <package>: <summary>" to stderr, except in a release build for
 * Apple's systems, and writes the report into the prefix's reports/, where the newest 20 stay. Its
 * path goes to path; false when it wasn't written, after printing why. Any thread. */
bool atl_failure_report(const struct atl_failure *failure, char *path, size_t size);

#ifdef __cplusplus
}
#endif

#endif
