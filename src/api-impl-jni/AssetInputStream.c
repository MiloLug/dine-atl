/* SPDX-License-Identifier: MIT */
#include <androidfw/androidfw_c_api.h>
#include <limits.h>

#include "AssetInputStream.h"

struct _AssetInputStream {
	GInputStream parent_instance;
	struct Asset *asset;
};

G_DECLARE_FINAL_TYPE(AssetInputStream, asset_input_stream, ATL, ASSET_INPUT_STREAM, GInputStream)
G_DEFINE_FINAL_TYPE(AssetInputStream, asset_input_stream, G_TYPE_INPUT_STREAM)

static gssize asset_input_stream_read(GInputStream *stream, void *buffer, gsize count, GCancellable *cancellable, GError **error)
{
	if (g_cancellable_set_error_if_cancelled(cancellable, error))
		return -1;

	int read = Asset_read(ATL_ASSET_INPUT_STREAM(stream)->asset, buffer, MIN(count, INT_MAX));
	if (read < 0) {
		g_set_error_literal(error, G_IO_ERROR, G_IO_ERROR_FAILED, "Can't read the asset");
		return -1;
	}
	return read;
}

// GInputStream calls it once: on a close, or when the last reference to an open stream goes.
static gboolean asset_input_stream_close(GInputStream *stream, GCancellable *cancellable, GError **error)
{
	g_clear_pointer(&ATL_ASSET_INPUT_STREAM(stream)->asset, Asset_delete);
	return TRUE;
}

static void asset_input_stream_class_init(AssetInputStreamClass *class)
{
	GInputStreamClass *stream_class = G_INPUT_STREAM_CLASS(class);
	stream_class->read_fn = asset_input_stream_read;
	stream_class->close_fn = asset_input_stream_close;
}

static void asset_input_stream_init(AssetInputStream *self)
{
}

GInputStream *asset_input_stream_new(struct Asset *asset)
{
	AssetInputStream *stream = g_object_new(asset_input_stream_get_type(), NULL);
	stream->asset = asset;
	return G_INPUT_STREAM(stream);
}
