/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>
#include <math.h>

#include "src/api-impl-jni/graphics/AndroidPaint.h"
#include "src/api-impl-jni/graphics/java_paintable.h"
#include "src/shared/blend.h"
#include "src/shared/shader.h"

static struct AndroidPaint *body(struct gfx_paint *paint)
{
	return (struct AndroidPaint *)paint;
}

static const struct AndroidPaint *const_body(const struct gfx_paint *paint)
{
	return (const struct AndroidPaint *)paint;
}

struct gfx_paint *gfx_paint_new(void)
{
	struct AndroidPaint *paint = g_new0(struct AndroidPaint, 1);
	paint->color.alpha = 1;
	paint->gsk_stroke = gsk_stroke_new(1);
	gsk_stroke_set_miter_limit(paint->gsk_stroke, 4); // Skia's
	paint->font = pango_font_description_new();
	pango_font_description_set_absolute_size(paint->font, 12 * PANGO_SCALE);
	paint->filter = GFX_NO_COLOR_FILTER;
	paint->blend = GFX_BLEND_SRC_OVER;
	paint->filter_bitmap = true;
	paint->is_fill = true;
	return (struct gfx_paint *)paint;
}

struct gfx_paint *gfx_paint_clone(const struct gfx_paint *paint)
{
	struct AndroidPaint *clone = g_memdup2(paint, sizeof(*clone));
	clone->gsk_stroke = gsk_stroke_copy(clone->gsk_stroke);
	clone->font = pango_font_description_copy(clone->font);
	if (clone->shader)
		shader_ref(clone->shader);
	return (struct gfx_paint *)clone;
}

void gfx_paint_free(struct gfx_paint *paint)
{
	if (!paint)
		return;
	gsk_stroke_free(body(paint)->gsk_stroke);
	pango_font_description_free(body(paint)->font);
	if (body(paint)->shader)
		shader_unref(body(paint)->shader);
	g_free(paint);
}

void gfx_paint_set_color(struct gfx_paint *paint, uint32_t argb)
{
	body(paint)->color = (GdkRGBA){((argb >> 16) & 0xff) / 255.f, ((argb >> 8) & 0xff) / 255.f, (argb & 0xff) / 255.f, (argb >> 24) / 255.f};
}

static uint32_t channel(float value)
{
	return (uint32_t)lroundf(value * 255);
}

uint32_t gfx_paint_get_color(const struct gfx_paint *paint)
{
	const GdkRGBA *color = &const_body(paint)->color;
	return channel(color->alpha) << 24 | channel(color->red) << 16 | channel(color->green) << 8 | channel(color->blue);
}

void gfx_paint_set_alpha(struct gfx_paint *paint, uint8_t alpha)
{
	body(paint)->color.alpha = alpha / 255.f;
}

uint8_t gfx_paint_get_alpha(const struct gfx_paint *paint)
{
	return channel(const_body(paint)->color.alpha);
}

void gfx_paint_set_style(struct gfx_paint *paint, enum gfx_paint_style style)
{
	body(paint)->is_fill = style != GFX_PAINT_STROKE;
	body(paint)->is_stroke = style != GFX_PAINT_FILL;
}

enum gfx_paint_style gfx_paint_get_style(const struct gfx_paint *paint)
{
	if (!const_body(paint)->is_stroke)
		return GFX_PAINT_FILL;
	return const_body(paint)->is_fill ? GFX_PAINT_FILL_AND_STROKE : GFX_PAINT_STROKE;
}

void gfx_paint_set_stroke_width(struct gfx_paint *paint, float width)
{
	body(paint)->stroke_width = width;
	gsk_stroke_set_line_width(body(paint)->gsk_stroke, width > 0 ? width : 1);
}

float gfx_paint_get_stroke_width(const struct gfx_paint *paint)
{
	return const_body(paint)->stroke_width;
}

// Paint.Cap and Join have GSK's order
void gfx_paint_set_stroke_cap(struct gfx_paint *paint, int cap)
{
	gsk_stroke_set_line_cap(body(paint)->gsk_stroke, (GskLineCap)cap);
}

int gfx_paint_get_stroke_cap(const struct gfx_paint *paint)
{
	return gsk_stroke_get_line_cap(const_body(paint)->gsk_stroke);
}

void gfx_paint_set_stroke_join(struct gfx_paint *paint, int join)
{
	gsk_stroke_set_line_join(body(paint)->gsk_stroke, (GskLineJoin)join);
}

int gfx_paint_get_stroke_join(const struct gfx_paint *paint)
{
	return gsk_stroke_get_line_join(const_body(paint)->gsk_stroke);
}

void gfx_paint_set_text_size(struct gfx_paint *paint, float size)
{
	pango_font_description_set_absolute_size(body(paint)->font, size > 0 ? roundf(size * PANGO_SCALE) : 0);
}

float gfx_paint_get_text_size(const struct gfx_paint *paint)
{
	return (float)pango_font_description_get_size(const_body(paint)->font) / PANGO_SCALE;
}

void gfx_paint_set_text_align(struct gfx_paint *paint, int align)
{
	body(paint)->alignment = (PangoAlignment)align;
}

void gfx_paint_set_typeface(struct gfx_paint *paint, enum gfx_font_family family, int style)
{
	PangoFontDescription *font = body(paint)->font;
	if (family == GFX_FONT_SANS)
		pango_font_description_unset_fields(font, PANGO_FONT_MASK_FAMILY);
	else
		pango_font_description_set_family_static(font, family == GFX_FONT_SERIF ? "serif" : "monospace");
	pango_font_description_set_weight(font, style & GFX_FONT_BOLD ? PANGO_WEIGHT_BOLD : PANGO_WEIGHT_NORMAL);
	pango_font_description_set_style(font, style & GFX_FONT_ITALIC ? PANGO_STYLE_ITALIC : PANGO_STYLE_NORMAL);
}

void gfx_paint_set_shader(struct gfx_paint *paint, struct gfx_shader *shader)
{
	struct gfx_shader *old = body(paint)->shader;
	body(paint)->shader = shader ? shader_ref(shader) : NULL;
	if (old)
		shader_unref(old);
}

void gfx_paint_set_blend(struct gfx_paint *paint, enum gfx_blend blend)
{
	body(paint)->blend = blend;
}

void gfx_paint_set_filter_bitmap(struct gfx_paint *paint, bool filter)
{
	body(paint)->filter_bitmap = filter;
}

bool gfx_paint_get_filter_bitmap(const struct gfx_paint *paint)
{
	return const_body(paint)->filter_bitmap;
}

void gfx_paint_set_color_filter(struct gfx_paint *paint, const struct gfx_color_filter *filter)
{
	struct AndroidPaint *android_paint = body(paint);
	android_paint->filter = *filter;
	float m[20];
	android_paint->use_color_filter = gfx_color_filter_is_set(filter) && blend_filter_matrix(filter, m);
	if (!android_paint->use_color_filter)
		return;
	// graphene's vectors are rows: a color comes in by the row and goes out by the column
	float matrix[16], offset[4];
	for (int out = 0; out < 4; out++) {
		for (int in = 0; in < 4; in++)
			matrix[in * 4 + out] = m[out * 5 + in];
		offset[out] = m[out * 5 + 4] / 255;
	}
	graphene_matrix_init_from_float(&android_paint->color_matrix, matrix);
	graphene_vec4_init_from_float(&android_paint->color_offset, offset);
}

// a gfx drawable is a GdkPaintable

struct gfx_drawable *gfx_drawable_new(struct atl_ref *drawable_ref)
{
	return (struct gfx_drawable *)java_paintable_new((jweak)drawable_ref);
}

void gfx_drawable_ref(struct gfx_drawable *drawable)
{
	g_object_ref(drawable);
}

static gboolean unref_paintable(gpointer paintable)
{
	g_object_unref(paintable);
	return G_SOURCE_REMOVE;
}

// GTK may hold signal handlers on it, so it goes on GTK's thread
void gfx_drawable_unref(struct gfx_drawable *drawable)
{
	g_idle_add_full(G_PRIORITY_DEFAULT, unref_paintable, drawable, NULL);
}

static gboolean invalidate_paintable(gpointer paintable)
{
	gdk_paintable_invalidate_contents(GDK_PAINTABLE(paintable));
	return G_SOURCE_REMOVE;
}

// later, as the paintable may be drawing now
void gfx_drawable_invalidate(struct gfx_drawable *drawable)
{
	g_idle_add_full(G_PRIORITY_DEFAULT, invalidate_paintable, g_object_ref(drawable), g_object_unref);
}
