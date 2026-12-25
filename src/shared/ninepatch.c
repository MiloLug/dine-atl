/*
 * Portions Copyright (C) 2006, 2008 and 2011 The Android Open Source Project, from
 * core/jni/android/graphics/NinePatch.cpp, libs/androidfw/ResourceTypes.cpp and
 * core/jni/android/graphics/NinePatchPeeker.cpp at android-security-10.0.0_r75, Apache License 2.0;
 * see licensing/AOSP.md.
 */
#include <stdlib.h>
#include <string.h>

#include "ninepatch.h"

/* Res_png_9patch's header: wasDeserialized, numXDivs, numYDivs, numColors, then uint32 xDivsOffset,
 * yDivsOffset, int32 paddingLeft, paddingRight, paddingTop, paddingBottom, uint32 colorsOffset. */
#define HEADER    32
#define PADDING   12 // paddingLeft's offset
#define SIZE(x, y, colors) (HEADER + 4 * ((size_t)(x) + (y) + (colors)))

static uint32_t be32(const uint8_t *p)
{
	return (uint32_t)p[0] << 24 | p[1] << 16 | p[2] << 8 | p[3];
}

static void put32(uint8_t *p, uint32_t value)
{
	memcpy(p, &value, 4);
}

static int32_t get32(const uint8_t *p)
{
	int32_t value;
	memcpy(&value, p, 4);
	return value;
}

/* Copyright (C) 2011 The Android Open Source Project: NinePatchPeeker::readChunk; Copyright (C) 2008:
 * Res_png_9patch's deserialize, fill9patchOffsets and fileToDevice */
void *ninepatch_chunk_from_png(const uint8_t *png, size_t size, size_t *chunk_size)
{
	static const uint8_t signature[8] = {0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
	if (size < 8 || memcmp(png, signature, 8))
		return NULL;
	for (size_t at = 8; at + 12 <= size;) {
		uint32_t length = be32(png + at);
		const uint8_t *type = png + at + 4, *data = png + at + 8;
		if (length > size - at - 12)
			return NULL;
		if (!memcmp(type, "IDAT", 4) || !memcmp(type, "IEND", 4))
			return NULL; // npTc comes before the image data
		if (!memcmp(type, "npTc", 4)) {
			if (length < HEADER || length != SIZE(data[1], data[2], data[3]))
				return NULL;
			uint8_t *chunk = malloc(length);
			memcpy(chunk, data, length);
			chunk[0] = 1;
			put32(chunk + 4, HEADER);
			put32(chunk + 8, HEADER + 4 * chunk[1]);
			put32(chunk + 28, HEADER + 4 * (chunk[1] + chunk[2]));
			for (size_t i = PADDING; i < PADDING + 16; i += 4)
				put32(chunk + i, be32(data + i));
			for (size_t i = HEADER; i < length; i += 4)
				put32(chunk + i, be32(data + i));
			*chunk_size = length;
			return chunk;
		}
		at += 12 + length;
	}
	return NULL;
}

/* Copyright (C) 2006 The Android Open Source Project: NinePatch.cpp's validateNinePatchChunk, with
 * Copyright (C) 2008 deserialize; the arrays inside the chunk are checked here, which AOSP doesn't */
struct gfx_ninepatch *ninepatch_parse(const void *chunk_data, size_t size)
{
	const uint8_t *chunk = chunk_data;
	if (size < HEADER || (int8_t)chunk[0] == -1 || size < SIZE(chunk[1], chunk[2], chunk[3]))
		return NULL;
	struct gfx_ninepatch *ninepatch = calloc(1, sizeof(*ninepatch));
	ninepatch->n_x_divs = chunk[1];
	ninepatch->n_y_divs = chunk[2];
	ninepatch->n_colors = chunk[3];
	ninepatch->x_divs = malloc(4 * (ninepatch->n_x_divs + 1));
	ninepatch->y_divs = malloc(4 * (ninepatch->n_y_divs + 1));
	ninepatch->colors = malloc(4 * (ninepatch->n_colors + 1));
	const uint8_t *p = chunk + HEADER;
	for (int i = 0; i < ninepatch->n_x_divs; i++, p += 4)
		ninepatch->x_divs[i] = get32(p);
	for (int i = 0; i < ninepatch->n_y_divs; i++, p += 4)
		ninepatch->y_divs[i] = get32(p);
	for (int i = 0; i < ninepatch->n_colors; i++, p += 4)
		ninepatch->colors[i] = get32(p);
	return ninepatch;
}

void ninepatch_free(struct gfx_ninepatch *ninepatch)
{
	if (!ninepatch)
		return;
	free(ninepatch->x_divs);
	free(ninepatch->y_divs);
	free(ninepatch->colors);
	free(ninepatch);
}

/* The edges in dst of the n_divs + 1 sections, and in src those in the bitmap, both n_divs + 2 long:
 * even sections are fixed, odd ones stretch. */
static void place_sections(const int32_t *divs, int n_divs, int size, float dst_size, int *src, float *dst)
{
	int stretched = 0;
	src[0] = 0;
	for (int i = 0; i <= n_divs; i++) {
		int end = i < n_divs ? divs[i] : size;
		src[i + 1] = end < src[i] ? src[i] : end > size ? size : end;
		if (i & 1)
			stretched += src[i + 1] - src[i];
	}
	int fixed = size - stretched;
	double fixed_scale = 1, stretched_scale = 0;
	if (!stretched || dst_size < fixed)
		fixed_scale = (double)dst_size / fixed;
	else
		stretched_scale = ((double)dst_size - fixed) / stretched;
	int fixed_before = 0;
	dst[0] = 0;
	for (int i = 0; i <= n_divs; i++) {
		if (!(i & 1))
			fixed_before += src[i + 1] - src[i];
		dst[i + 1] = fixed_before * fixed_scale + (src[i + 1] - fixed_before) * stretched_scale;
	}
}

size_t ninepatch_slices(const struct gfx_ninepatch *ninepatch, int width, int height, float dst_width, float dst_height, struct ninepatch_slice **slices)
{
	*slices = NULL;
	if (width <= 0 || height <= 0 || !(dst_width > 0) || !(dst_height > 0))
		return 0;
	int columns = ninepatch->n_x_divs + 1, rows = ninepatch->n_y_divs + 1;
	int *src_x = malloc((columns + 1) * sizeof(*src_x)), *src_y = malloc((rows + 1) * sizeof(*src_y));
	float *dst_x = malloc((columns + 1) * sizeof(*dst_x)), *dst_y = malloc((rows + 1) * sizeof(*dst_y));
	place_sections(ninepatch->x_divs, ninepatch->n_x_divs, width, dst_width, src_x, dst_x);
	place_sections(ninepatch->y_divs, ninepatch->n_y_divs, height, dst_height, src_y, dst_y);
	*slices = malloc((size_t)columns * rows * sizeof(**slices));
	size_t n = 0;
	int section = 0;
	for (int y = 0; y < rows; y++) {
		for (int x = 0; x < columns; x++) {
			if (src_x[x + 1] == src_x[x] || src_y[y + 1] == src_y[y])
				continue;
			uint32_t color = section < ninepatch->n_colors ? ninepatch->colors[section] : NINEPATCH_NO_COLOR;
			section++;
			if (color == NINEPATCH_TRANSPARENT || dst_x[x + 1] <= dst_x[x] || dst_y[y + 1] <= dst_y[y])
				continue;
			(*slices)[n++] = (struct ninepatch_slice){
				.src = {src_x[x], src_y[y], src_x[x + 1], src_y[y + 1]},
				.dst = {dst_x[x], dst_y[y], dst_x[x + 1], dst_y[y + 1]},
				.color = color,
			};
		}
	}
	free(src_x);
	free(src_y);
	free(dst_x);
	free(dst_y);
	return n;
}
