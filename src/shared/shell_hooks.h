#ifndef SHARED_SHELL_HOOKS_H
#define SHARED_SHELL_HOOKS_H

#include <stddef.h>

#include "src/slots/shell.h"

/* The shell slot as shared code calls it. With test hooks (ATL_TEST_HOOKS), a test shell can replace
 * the machine's: it answers as told and logs the opening calls instead of making them. */

#ifdef ATL_TEST_HOOKS
bool atl_shell_opens_scheme(const char *scheme);
void atl_shell_open_uri(struct atl_app *app, const char *uri);
bool atl_shell_opens_files(void);
void atl_shell_open_file(struct atl_app *app, const char *path, const char *mime);

/* A test shell from now on, which opens no scheme and no file until atl_test_shell_opens, or the
 * machine's again; either way the log is emptied. Any thread. */
void atl_test_shell_set(bool test);
/* What the test shell opens: n schemes (copied; matched ignoring case), and files or not. */
void atl_test_shell_opens(const char *const *schemes, int n, bool files);
/* The test shell's opening calls since the last take, a line each ("links open <uri>", "files open
 * <path> <mime or null>"), cut to size; past ATL_TEST_SHELL_LOG bytes, "overflow". Any thread. */
#define ATL_TEST_SHELL_LOG 4096
void atl_test_shell_take_log(char *out, size_t size);
#else
static inline bool atl_shell_opens_scheme(const char *scheme) { return shell_opens_scheme(scheme); }
static inline void atl_shell_open_uri(struct atl_app *app, const char *uri) { shell_open_uri(app, uri); }
static inline bool atl_shell_opens_files(void) { return shell_opens_files(); }
static inline void atl_shell_open_file(struct atl_app *app, const char *path, const char *mime) { shell_open_file(app, path, mime); }
#endif

#endif
