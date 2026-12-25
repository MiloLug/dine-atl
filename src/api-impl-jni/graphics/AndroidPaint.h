/* SPDX-License-Identifier: MIT */
#ifndef ANDROID_PAINT_H
#define ANDROID_PAINT_H

#include <gdk/gdk.h>
#include <gsk/gsk.h>
#include <pango/pango.h>

#include "src/slots/gfx.h"

struct gfx_shader;

/* The gsk backend's struct gfx_paint. Read the fields; gfx_paint_* change them, as some depend on
 * others. A copy by value may live for one draw. */
struct AndroidPaint {
	// what colors a pixel
	GdkRGBA color;             // straight alpha, which counts for a shader and a bitmap too
	struct gfx_shader *shader; // held, or NULL
	enum gfx_blend blend;

	struct gfx_color_filter filter; // as set
	bool use_color_filter : 1;      // false with a filter set: no matrix gives it, its color blends with filter.mode
	bool filter_bitmap : 1;
	bool is_fill : 1;
	bool is_stroke : 1;
	// the filter as a matrix, valid only with use_color_filter
	graphene_matrix_t color_matrix;
	graphene_vec4_t color_offset;

	float stroke_width;    // as set; 0 is a hairline
	GskStroke *gsk_stroke; // has width 1 for a hairline

	PangoFontDescription *font; // an absolute size; no family means GTK's font
	PangoAlignment alignment;
};

#endif
