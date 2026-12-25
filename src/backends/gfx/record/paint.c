/* SPDX-License-Identifier: MIT */
#include <stdatomic.h>
#include <stdlib.h>

#include "src/shared/ninepatch.h"
#include "src/shared/shader.h"
#include "src/shared/test_hooks.h"
#include "src/shared/upcall.h"
#include "src/slots/gfx.h"

#include "record.h"

struct gfx_paint *gfx_paint_new(void)
{
	struct gfx_paint *paint = calloc(1, sizeof(*paint));
	paint->color = 0xFF000000;
	paint->text_size = 12;
	paint->filter = GFX_NO_COLOR_FILTER;
	paint->blend = GFX_BLEND_SRC_OVER;
	paint->filter_bitmap = true;
	return paint;
}

void gfx_paint_set_filter_bitmap(struct gfx_paint *paint, bool filter)
{
	paint->filter_bitmap = filter;
}

bool gfx_paint_get_filter_bitmap(const struct gfx_paint *paint)
{
	return paint->filter_bitmap;
}

void gfx_paint_set_blend(struct gfx_paint *paint, enum gfx_blend blend)
{
	paint->blend = blend;
}

void record_paint_copy(struct gfx_paint *dst, const struct gfx_paint *src)
{
	*dst = *src;
	shader_ref(dst->shader);
}

struct gfx_paint *gfx_paint_clone(const struct gfx_paint *paint)
{
	struct gfx_paint *clone = malloc(sizeof(*clone));
	record_paint_copy(clone, paint);
	return clone;
}

void gfx_paint_free(struct gfx_paint *paint)
{
	shader_unref(paint->shader);
	free(paint);
}

void gfx_paint_set_shader(struct gfx_paint *paint, struct gfx_shader *shader)
{
	shader_ref(shader);
	shader_unref(paint->shader);
	paint->shader = shader;
}

void gfx_paint_set_color(struct gfx_paint *paint, uint32_t argb)
{
	paint->color = argb;
}

uint32_t gfx_paint_get_color(const struct gfx_paint *paint)
{
	return paint->color;
}

void gfx_paint_set_alpha(struct gfx_paint *paint, uint8_t alpha)
{
	paint->color = (paint->color & 0x00FFFFFF) | (uint32_t)alpha << 24;
}

uint8_t gfx_paint_get_alpha(const struct gfx_paint *paint)
{
	return paint->color >> 24;
}

void gfx_paint_set_style(struct gfx_paint *paint, enum gfx_paint_style style)
{
	paint->style = style;
}

enum gfx_paint_style gfx_paint_get_style(const struct gfx_paint *paint)
{
	return paint->style;
}

void gfx_paint_set_stroke_width(struct gfx_paint *paint, float width)
{
	paint->stroke_width = width;
}

float gfx_paint_get_stroke_width(const struct gfx_paint *paint)
{
	return paint->stroke_width;
}

void gfx_paint_set_stroke_cap(struct gfx_paint *paint, int cap)
{
	paint->stroke_cap = cap;
}

int gfx_paint_get_stroke_cap(const struct gfx_paint *paint)
{
	return paint->stroke_cap;
}

void gfx_paint_set_stroke_join(struct gfx_paint *paint, int join)
{
	paint->stroke_join = join;
}

int gfx_paint_get_stroke_join(const struct gfx_paint *paint)
{
	return paint->stroke_join;
}

void gfx_paint_set_text_size(struct gfx_paint *paint, float size)
{
	paint->text_size = size;
}

float gfx_paint_get_text_size(const struct gfx_paint *paint)
{
	return paint->text_size;
}

void gfx_paint_set_text_align(struct gfx_paint *paint, int align)
{
	paint->text_align = align;
}

void gfx_paint_set_typeface(struct gfx_paint *paint, enum gfx_font_family family, int style)
{
	paint->font_family = family;
	paint->font_style = style;
}

void gfx_paint_set_color_filter(struct gfx_paint *paint, const struct gfx_color_filter *filter)
{
	paint->filter = filter ? *filter : GFX_NO_COLOR_FILTER;
}

struct gfx_drawable *gfx_drawable_new(struct atl_ref *drawable_ref)
{
	struct gfx_drawable *drawable = calloc(1, sizeof(*drawable));
	drawable->drawable_ref = drawable_ref;
	drawable->filter = GFX_NO_COLOR_FILTER;
	drawable->filter_bitmap = true;
	drawable->refs = 1;
	return drawable;
}

void gfx_drawable_ref(struct gfx_drawable *drawable)
{
	atomic_fetch_add(&drawable->refs, 1);
}

void gfx_drawable_unref(struct gfx_drawable *drawable)
{
	if (atomic_fetch_sub(&drawable->refs, 1) != 1)
		return;
	atl_test_drawable_freed("record");
	if (drawable->selected)
		gfx_drawable_unref(drawable->selected);
	if (drawable->bitmap)
		gfx_bitmap_unref(drawable->bitmap);
	ninepatch_free(drawable->ninepatch);
	if (drawable->drawable_ref)
		atl_ref_free(drawable->drawable_ref);
	free(drawable);
}

void gfx_drawable_invalidate(struct gfx_drawable *drawable) {}

struct gfx_drawable *gfx_container_new(void)
{
	return gfx_drawable_new(NULL);
}

struct gfx_drawable *gfx_bitmap_drawable_new(struct gfx_bitmap *bitmap)
{
	struct gfx_drawable *drawable = gfx_drawable_new(NULL);
	gfx_bitmap_ref(bitmap);
	drawable->bitmap = bitmap;
	return drawable;
}

struct gfx_drawable *gfx_ninepatch_drawable_new(struct gfx_bitmap *bitmap, struct gfx_ninepatch *ninepatch)
{
	struct gfx_drawable *drawable = gfx_bitmap_drawable_new(bitmap);
	drawable->ninepatch = ninepatch;
	return drawable;
}

void gfx_drawable_set_filter_bitmap(struct gfx_drawable *drawable, bool filter)
{
	drawable->filter_bitmap = filter;
}

void gfx_drawable_set_color_filter(struct gfx_drawable *drawable, const struct gfx_color_filter *filter)
{
	drawable->filter = filter ? *filter : GFX_NO_COLOR_FILTER;
}

// a container's draw() records its child; gfx_canvas_draw_drawable reaches it otherwise
void gfx_container_select(struct gfx_drawable *container, struct gfx_drawable *child)
{
	if (child)
		gfx_drawable_ref(child);
	if (container->selected)
		gfx_drawable_unref(container->selected);
	container->selected = child;
}
