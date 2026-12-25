/* SPDX-License-Identifier: MIT */
#include <png.h>
#include <stdlib.h>
#include <string.h>
#include <webp/decode.h>

#include "src/shared/pixels.h"
#include "src/slots/gfx.h"

#include "record.h"

/* PNG and WebP are the only images decoded here; libpng writes PNGs. */

static void premultiply(uint32_t *words, size_t count)
{
	for (size_t i = 0; i < count; i++)
		words[i] = argb_premultiply(words[i]);
}

static uint32_t *decode_webp(const void *data, size_t size, int *width, int *height)
{
	if (!WebPGetInfo(data, size, width, height))
		return NULL;
	size_t count = (size_t)*width * *height;
	uint32_t *words = malloc(count * sizeof(*words));
	if (!words || !WebPDecodeBGRAInto(data, size, (uint8_t *)words, count * sizeof(*words), *width * sizeof(*words))) {
		free(words);
		return NULL;
	}
	premultiply(words, count);
	return words;
}

uint32_t *gfx_image_decode(const void *data, size_t size, int *width, int *height)
{
	png_image image = {.version = PNG_IMAGE_VERSION};
	if (!png_image_begin_read_from_memory(&image, data, size))
		return decode_webp(data, size, width, height);
	image.format = PNG_FORMAT_BGRA; // a little-endian ARGB word per pixel
	uint32_t *words = malloc(PNG_IMAGE_SIZE(image));
	if (!png_image_finish_read(&image, NULL, words, 0, NULL)) {
		free(words);
		png_image_free(&image);
		return NULL;
	}
	premultiply(words, (size_t)image.width * image.height);
	*width = image.width;
	*height = image.height;
	return words;
}

void *gfx_image_encode_png(const uint32_t *words, int width, int height, size_t *size)
{
	size_t n = (size_t)width * height;
	uint32_t *argb = malloc((n ? n : 1) * sizeof(*argb));
	for (size_t i = 0; i < n; i++)
		argb[i] = argb_unpremultiply(words[i]);
	png_image image = {.version = PNG_IMAGE_VERSION, .width = width, .height = height, .format = PNG_FORMAT_BGRA};
	png_alloc_size_t length = 0;
	void *png = NULL;
	if (png_image_write_get_memory_size(image, length, 0, argb, 0, NULL)) {
		png = malloc(length);
		if (!png_image_write_to_memory(&image, png, &length, 0, argb, 0, NULL)) {
			free(png);
			png = NULL;
		}
	}
	free(argb);
	*size = length;
	return png;
}

// headless shows no bitmap, so none has a display image
void gfx_bitmap_image_free(void *image) {}

// record keeps nothing on its ops
void record_op_cache_free(void *cache) {}

#ifdef ATL_TEST_HOOKS
// headless dumps a list and never draws it
bool gfx_test_render_view(struct gfx_canvas *canvas, struct gfx_bitmap *target, float scale)
{
	gfx_canvas_free(canvas);
	return false;
}
#endif
