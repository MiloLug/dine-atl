/* SPDX-License-Identifier: MIT */
#include <gio/gio.h>
#include <stdio.h>

#include "src/slots/shell.h"

#include "portal.h"

/* The OpenURI portal, no parent window (no libportal-gtk4); libportal sends a file:// URI as
 * OpenFile with an fd it opens on the path. */

XdpPortal *shell_portal(void)
{
	static XdpPortal *portal;
	if (!portal)
		portal = xdp_portal_new();
	return portal;
}

static void opened(GObject *source, GAsyncResult *result, gpointer uri)
{
	GError *error = NULL;
	if (!xdp_portal_open_uri_finish(XDP_PORTAL(source), result, &error)) {
		fprintf(stderr, "shell: the portal didn't open %s: %s\n", (char *)uri, error->message);
		g_error_free(error);
	}
	g_free(uri);
}

bool shell_opens_scheme(const char *scheme)
{
	GAppInfo *app = g_app_info_get_default_for_uri_scheme(scheme);
	if (!app)
		return false;
	g_object_unref(app);
	return true;
}

void shell_open_uri(struct atl_app *app, const char *uri)
{
	xdp_portal_open_uri(shell_portal(), NULL, uri, XDP_OPEN_URI_FLAG_NONE, NULL, opened, g_strdup(uri));
}

bool shell_opens_files(void)
{
	return true;
}

void shell_open_file(struct atl_app *app, const char *path, const char *mime)
{
	GError *error = NULL;
	char *uri = g_filename_to_uri(path, NULL, &error);
	if (!uri) {
		fprintf(stderr, "shell: no file URI for %s: %s\n", path, error->message);
		g_error_free(error);
		return;
	}
	xdp_portal_open_uri(shell_portal(), NULL, uri, XDP_OPEN_URI_FLAG_NONE, NULL, opened, uri);
}
