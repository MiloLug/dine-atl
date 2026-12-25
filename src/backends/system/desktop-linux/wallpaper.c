/* SPDX-License-Identifier: MIT */
#include <gio/gio.h>
#include <glib/gstdio.h>
#include <libportal/portal.h>
#include <stdio.h>

#include "src/slots/system.h"

/* libportal calls back on the main loop; the image is a file until the portal answered. */

bool system_wallpaper_allowed(void)
{
	return true;
}

static void set(GObject *portal, GAsyncResult *result, gpointer data)
{
	char *path = data;
	GError *error = NULL;
	if (!xdp_portal_set_wallpaper_finish(XDP_PORTAL(portal), result, &error)) {
		fprintf(stderr, "wallpaper: not set: %s\n", error ? error->message : "refused");
		g_clear_error(&error);
	}
	g_unlink(path);
	g_free(path);
	g_object_unref(portal);
}

static gboolean ask(gpointer data)
{
	GBytes *png = data;
	char *path = NULL;
	GError *error = NULL;
	XdpPortal *portal = xdp_portal_initable_new(&error);
	if (!portal) {
		fprintf(stderr, "wallpaper: not set: %s\n", error->message);
		g_error_free(error);
		g_bytes_unref(png);
		return G_SOURCE_REMOVE;
	}
	int fd = g_file_open_tmp("atl-wallpaper-XXXXXX.png", &path, &error);
	gsize size;
	const char *bytes = g_bytes_get_data(png, &size);
	if (fd < 0 || !g_file_set_contents(path, bytes, size, &error)) {
		fprintf(stderr, "wallpaper: can't write the image: %s\n", error->message);
		g_error_free(error);
		if (path)
			g_unlink(path);
		g_free(path);
		g_object_unref(portal);
	} else {
		char *uri = g_filename_to_uri(path, NULL, NULL);
		xdp_portal_set_wallpaper(portal, NULL, uri, XDP_WALLPAPER_FLAG_BACKGROUND | XDP_WALLPAPER_FLAG_LOCKSCREEN, NULL, set, path);
		g_free(uri);
	}
	if (fd >= 0)
		g_close(fd, NULL);
	g_bytes_unref(png);
	return G_SOURCE_REMOVE;
}

void system_wallpaper_set_png(const void *png, size_t len)
{
	g_idle_add(ask, g_bytes_new(png, len));
}
