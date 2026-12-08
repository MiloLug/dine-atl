#include <gio/gio.h>
#include <libportal/portal.h>

#include "src/slots/system.h"

bool system_wallpaper_allowed(void)
{
	return true;
}

static void set_done(GObject *portal, GAsyncResult *res, gpointer file)
{
	xdp_portal_set_wallpaper_finish(XDP_PORTAL(portal), res, NULL);
	g_file_delete(file, NULL, NULL);
	g_object_unref(file);
}

// the portal takes a file: a temporary one, deleted once the portal answers
void system_wallpaper_set_png(const void *png, size_t len)
{
	GFileIOStream *stream;
	GFile *file = g_file_new_tmp("XXXXXX.png", &stream, NULL);
	if (!file)
		return;
	g_output_stream_write_all(g_io_stream_get_output_stream(G_IO_STREAM(stream)), png, len, NULL, NULL, NULL);
	g_io_stream_close(G_IO_STREAM(stream), NULL, NULL);
	g_object_unref(stream);
	XdpPortal *portal = xdp_portal_new();
	char *uri = g_file_get_uri(file);
	xdp_portal_set_wallpaper(portal, NULL, uri, XDP_WALLPAPER_FLAG_NONE, NULL, set_done, file);
	g_free(uri);
	g_object_unref(portal);
}
