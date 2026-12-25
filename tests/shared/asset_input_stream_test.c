/* SPDX-License-Identifier: MIT */
/* The GIO stream over an asset (src/api-impl-jni/AssetInputStream.c), on a fake asset. */

#include <stdio.h>
#include <string.h>

#include <androidfw/androidfw_c_api.h>

#include "src/api-impl-jni/AssetInputStream.h"

static int failed;
#define CHECK(condition) do { \
		if (!(condition)) { \
			printf("%s:%d: %s\n", __FILE__, __LINE__, #condition); \
			failed = 1; \
		} \
	} while (0)

struct Asset {
	const char *data;
	size_t position;
	bool broken;
	int deleted;
};

int Asset_read(struct Asset *asset, void *buf, size_t count)
{
	if (asset->broken)
		return -1;
	size_t left = strlen(asset->data) - asset->position;
	count = MIN(count, left);
	memcpy(buf, asset->data + asset->position, count);
	asset->position += count;
	return count;
}

void Asset_delete(struct Asset *asset)
{
	asset->deleted++;
}

int main(void)
{
	char buffer[4];
	GError *error = NULL;

	// from the asset's place to its end; a close deletes it, the last unref doesn't again
	struct Asset asset = {.data = "0123456789", .position = 3};
	GInputStream *stream = asset_input_stream_new(&asset);
	CHECK(asset.position == 3);
	CHECK(g_input_stream_read(stream, buffer, 4, NULL, &error) == 4 && !memcmp(buffer, "3456", 4));
	CHECK(g_input_stream_read(stream, buffer, 4, NULL, &error) == 3 && !memcmp(buffer, "789", 3));
	CHECK(g_input_stream_read(stream, buffer, 4, NULL, &error) == 0 && !error);
	CHECK(asset.deleted == 0);
	CHECK(g_input_stream_close(stream, NULL, &error) && asset.deleted == 1);
	g_object_unref(stream);
	CHECK(asset.deleted == 1);

	// an unclosed stream deletes it with its last reference
	struct Asset unread = {.data = ""};
	g_object_unref(asset_input_stream_new(&unread));
	CHECK(unread.deleted == 1);

	struct Asset broken = {.data = "", .broken = true};
	stream = asset_input_stream_new(&broken);
	CHECK(g_input_stream_read(stream, buffer, 4, NULL, &error) == -1 && error);
	g_clear_error(&error);
	g_object_unref(stream);

	return failed;
}
