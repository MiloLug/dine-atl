/* SPDX-License-Identifier: MIT */
#include <stddef.h>

#include "src/backends/none_log.h"
#include "src/shared/upcall.h"
#include "src/slots/shell.h"

// nothing outside opens anything, so resolution never offers the opening calls
bool shell_opens_scheme(const char *scheme)
{
	static atomic_bool logged;
	none_log_once(&logged, "shell", "links query");
	return false;
}

void shell_open_uri(struct atl_app *app, const char *uri)
{
	static atomic_bool logged;
	none_log_once(&logged, "shell", "links open");
}

bool shell_opens_files(void)
{
	static atomic_bool logged;
	none_log_once(&logged, "shell", "files query");
	return false;
}

void shell_open_file(struct atl_app *app, const char *path, const char *mime)
{
	static atomic_bool logged;
	none_log_once(&logged, "shell", "files open");
}

bool shell_shares(void)
{
	static atomic_bool logged;
	none_log_once(&logged, "shell", "share query");
	return false;
}

void shell_share(struct atl_app *app, const struct shell_share *share)
{
	static atomic_bool logged;
	none_log_once(&logged, "shell", "share send");
}

bool shell_mime_of(const char *path, char **mime)
{
	static atomic_bool logged;
	none_log_once(&logged, "shell", "mime query");
	return false;
}

// no picker: every pick is cancelled
void shell_pick(struct atl_app *app, uint64_t request, enum shell_pick_kind kind, const char *const *mimes, int n_mimes,
                const char *name, bool multiple)
{
	static atomic_bool logged;
	none_log_once(&logged, "shell", "pick");
	atl_upcall_shell_picked(request, NULL, 0);
}

void shell_release(uint64_t token) {}
