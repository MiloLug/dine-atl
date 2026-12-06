#ifndef SHARED_SYSTEM_HOOKS_H
#define SHARED_SYSTEM_HOOKS_H

#include "src/slots/system.h"

/* The system slot as shared code reads and drives it. With test hooks (ATL_TEST_HOOKS), a test
 * host clipboard can replace the machine's; else these are the backend's calls. */

#ifdef ATL_TEST_HOOKS
/* The count carries the switches between the machine's clipboard and the test host's in its top
 * bits, so a count read after a switch is above every one read before it. */
uint64_t atl_system_clipboard_count(void);
void atl_system_clipboard_kinds(bool *text, bool *html, bool *uri);
bool atl_system_clipboard_read(struct system_clip *out);
/* The test host's write calls atl_upcall_clipboard_changed before it returns, as iOS's does. */
uint64_t atl_system_clipboard_write(const struct system_clip *clip);

/* An empty test host clipboard from now on, or the machine's again: either way the count moves and
 * atl_upcall_clipboard_changed follows. Any thread. */
void atl_test_system_set_clipboard(bool test);
/* Another app's copy on the test host: its item, the count moved, atl_upcall_clipboard_changed. A
 * no-op without the test host. */
void atl_test_system_host_copy(const struct system_clip *clip);
/* A copy of the test host's item: what Dine last wrote, unless a host copy came since; false when
 * it is empty or the test host isn't in use. */
bool atl_test_system_host_item(struct system_clip *out);
#else
static inline uint64_t atl_system_clipboard_count(void) { return system_clipboard_count(); }
static inline void atl_system_clipboard_kinds(bool *text, bool *html, bool *uri) { system_clipboard_kinds(text, html, uri); }
static inline bool atl_system_clipboard_read(struct system_clip *out) { return system_clipboard_read(out); }
static inline uint64_t atl_system_clipboard_write(const struct system_clip *clip) { return system_clipboard_write(clip); }
#endif

#endif
