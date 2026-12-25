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
	GdkRGBA color; // straight; its alpha counts for a shader and a bitmap too
	GskStroke *gsk_stroke; // width 1 for a hairline
	PangoFontDescription *font; // an absolute size; no family: GTK's font
	PangoAlignment alignment;
	struct gfx_color_filter filter;

	graphene_matrix_t color_matrix; // with color_offset the filter, only valid with use_color_filter
	graphene_vec4_t color_offset;
	struct gfx_shader *shader; // held, NULL: none
	enum gfx_blend blend;
	float stroke_width; // as set, 0: a hairline
	bool filter_bitmap : 1;
	bool is_fill : 1;
	bool is_stroke : 1;
	bool use_color_filter : 1; // false with a filter set: no matrix gives it, blend its color
};

#endif
