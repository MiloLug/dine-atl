#include <gsk/gsk.h>

#include "src/api-impl-jni/graphics/AndroidPaint.h"
#include "src/api-impl-jni/graphics/java_paintable.h"
#include "src/shared/blend.h"
#include "src/shared/shader.h"
#include "src/slots/gfx.h"

struct gfx_paint *gfx_paint_new(void)
{
	struct AndroidPaint *paint = g_new0(struct AndroidPaint, 1);
	paint->color.alpha = 1.f;
	paint->gsk_stroke = gsk_stroke_new(1);
	paint->font = pango_font_description_new();
	pango_font_description_set_absolute_size(paint->font, 12 * PANGO_SCALE); // Android's default
	paint->is_fill = true;
	paint->filter_bitmap = true;
	paint->filter = GFX_NO_COLOR_FILTER;
	paint->blend = GFX_BLEND_SRC_OVER;
	return (struct gfx_paint *)paint;
}

void gfx_paint_set_blend(struct gfx_paint *gfx_paint, enum gfx_blend blend)
{
	((struct AndroidPaint *)gfx_paint)->blend = blend;
}

void gfx_paint_set_filter_bitmap(struct gfx_paint *gfx_paint, bool filter)
{
	((struct AndroidPaint *)gfx_paint)->filter_bitmap = filter;
}

bool gfx_paint_get_filter_bitmap(const struct gfx_paint *gfx_paint)
{
	return ((const struct AndroidPaint *)gfx_paint)->filter_bitmap;
}

struct gfx_paint *gfx_paint_clone(const struct gfx_paint *gfx_paint)
{
	const struct AndroidPaint *paint = (const struct AndroidPaint *)gfx_paint;
	struct AndroidPaint *clone = g_memdup2(paint, sizeof(struct AndroidPaint));
	clone->gsk_stroke = gsk_stroke_copy(paint->gsk_stroke);
	clone->font = pango_font_description_copy(paint->font);
	shader_ref(clone->shader);
	return (struct gfx_paint *)clone;
}

void gfx_paint_free(struct gfx_paint *gfx_paint)
{
	struct AndroidPaint *paint = (struct AndroidPaint *)gfx_paint;
	gsk_stroke_free(paint->gsk_stroke);
	pango_font_description_free(paint->font);
	shader_unref(paint->shader);
	g_free(paint);
}

void gfx_paint_set_shader(struct gfx_paint *gfx_paint, struct gfx_shader *shader)
{
	struct AndroidPaint *paint = (struct AndroidPaint *)gfx_paint;
	shader_ref(shader);
	shader_unref(paint->shader);
	paint->shader = shader;
}

void gfx_paint_set_color(struct gfx_paint *gfx_paint, uint32_t color)
{
	struct AndroidPaint *paint = (struct AndroidPaint *)gfx_paint;
	paint->color.red = ((color >> 16) & 0xFF) / 255.f;
	paint->color.green = ((color >> 8) & 0xFF) / 255.f;
	paint->color.blue = ((color >> 0) & 0xFF) / 255.f;
	paint->color.alpha = ((color >> 24) & 0xFF) / 255.f;
}

uint32_t gfx_paint_get_color(const struct gfx_paint *gfx_paint)
{
	const struct AndroidPaint *paint = (const struct AndroidPaint *)gfx_paint;
	return ((uint32_t)(paint->color.red * 0xFF) << 16) + ((uint32_t)(paint->color.green * 0xFF) << 8) + ((uint32_t)(paint->color.blue * 0xFF) << 0) + ((uint32_t)(paint->color.alpha * 0xFF) << 24);
}

void gfx_paint_set_alpha(struct gfx_paint *gfx_paint, uint8_t alpha)
{
	((struct AndroidPaint *)gfx_paint)->color.alpha = alpha / 255.f;
}

uint8_t gfx_paint_get_alpha(const struct gfx_paint *gfx_paint)
{
	return ((const struct AndroidPaint *)gfx_paint)->color.alpha * 0xFF;
}

void gfx_paint_set_style(struct gfx_paint *gfx_paint, enum gfx_paint_style style)
{
	struct AndroidPaint *paint = (struct AndroidPaint *)gfx_paint;
	paint->is_fill = style == GFX_PAINT_FILL || style == GFX_PAINT_FILL_AND_STROKE;
	paint->is_stroke = style == GFX_PAINT_STROKE || style == GFX_PAINT_FILL_AND_STROKE;
}

enum gfx_paint_style gfx_paint_get_style(const struct gfx_paint *gfx_paint)
{
	const struct AndroidPaint *paint = (const struct AndroidPaint *)gfx_paint;
	if (paint->is_fill && paint->is_stroke)
		return GFX_PAINT_FILL_AND_STROKE;
	return paint->is_fill ? GFX_PAINT_FILL : GFX_PAINT_STROKE;
}

void gfx_paint_set_stroke_width(struct gfx_paint *gfx_paint, float width)
{
	struct AndroidPaint *paint = (struct AndroidPaint *)gfx_paint;
	paint->stroke_width = width;
	// gsk_stroke_set_line_width takes no 0: a hairline is 1 user unit, so a canvas scale widens it (:=bug-tracker::ATL-46=:)
	gsk_stroke_set_line_width(paint->gsk_stroke, width > 0 ? width : 1);
}

float gfx_paint_get_stroke_width(const struct gfx_paint *gfx_paint)
{
	return ((const struct AndroidPaint *)gfx_paint)->stroke_width;
}

// GskLineCap and GskLineJoin share Android's ordinals
void gfx_paint_set_stroke_cap(struct gfx_paint *gfx_paint, int cap)
{
	gsk_stroke_set_line_cap(((struct AndroidPaint *)gfx_paint)->gsk_stroke, cap);
}

int gfx_paint_get_stroke_cap(const struct gfx_paint *gfx_paint)
{
	return gsk_stroke_get_line_cap(((const struct AndroidPaint *)gfx_paint)->gsk_stroke);
}

void gfx_paint_set_stroke_join(struct gfx_paint *gfx_paint, int join)
{
	gsk_stroke_set_line_join(((struct AndroidPaint *)gfx_paint)->gsk_stroke, join);
}

int gfx_paint_get_stroke_join(const struct gfx_paint *gfx_paint)
{
	return gsk_stroke_get_line_join(((const struct AndroidPaint *)gfx_paint)->gsk_stroke);
}

void gfx_paint_set_text_size(struct gfx_paint *gfx_paint, float size)
{
	pango_font_description_set_absolute_size(((struct AndroidPaint *)gfx_paint)->font, roundf(size * PANGO_SCALE));
}

float gfx_paint_get_text_size(const struct gfx_paint *gfx_paint)
{
	return (float)pango_font_description_get_size(((const struct AndroidPaint *)gfx_paint)->font) / PANGO_SCALE;
}

// PangoAlignment shares Android's ordinals
void gfx_paint_set_text_align(struct gfx_paint *gfx_paint, int align)
{
	((struct AndroidPaint *)gfx_paint)->alignment = align;
}

// sans: the context's, GTK's font
void gfx_paint_set_typeface(struct gfx_paint *gfx_paint, enum gfx_font_family family, int style)
{
	PangoFontDescription *font = ((struct AndroidPaint *)gfx_paint)->font;
	if (family == GFX_FONT_SANS)
		pango_font_description_unset_fields(font, PANGO_FONT_MASK_FAMILY);
	else
		pango_font_description_set_family(font, family == GFX_FONT_SERIF ? "Serif" : "Monospace");
	pango_font_description_set_weight(font, style & GFX_FONT_BOLD ? PANGO_WEIGHT_BOLD : PANGO_WEIGHT_NORMAL);
	pango_font_description_set_style(font, style & GFX_FONT_ITALIC ? PANGO_STYLE_ITALIC : PANGO_STYLE_NORMAL);
}

void gfx_paint_set_color_filter(struct gfx_paint *gfx_paint, const struct gfx_color_filter *filter)
{
	struct AndroidPaint *paint = (struct AndroidPaint *)gfx_paint;
	paint->filter = filter ? *filter : GFX_NO_COLOR_FILTER;
	float color_matrix[20], m[4][4], offset[4];
	paint->use_color_filter = blend_filter_matrix(&paint->filter, color_matrix);
	if (!paint->use_color_filter)
		return;
	for (int out = 0; out < 4; out++) {
		for (int in = 0; in < 4; in++)
			m[in][out] = color_matrix[out * 5 + in];
		offset[out] = color_matrix[out * 5 + 4] / 255.f;
	}
	graphene_matrix_init_from_float(&paint->color_matrix, *m);
	graphene_vec4_init(&paint->color_offset, offset[0], offset[1], offset[2], offset[3]);
}

struct gfx_drawable *gfx_drawable_new(struct atl_ref *drawable_ref)
{
	return (struct gfx_drawable *)java_paintable_new((jweak)drawable_ref);
}

// any GdkPaintable: the gtk-only Drawable natives make the others
void gfx_drawable_ref(struct gfx_drawable *drawable)
{
	g_object_ref(drawable);
}

static gboolean unref_on_main(gpointer drawable)
{
	g_object_unref(drawable);
	return G_SOURCE_REMOVE;
}

// GTK objects are the main thread's: finalizers unref from theirs
void gfx_drawable_unref(struct gfx_drawable *drawable)
{
	g_idle_add(unref_on_main, drawable);
}

static gboolean queue_invalidate_contents(GdkPaintable *paintable)
{
	gdk_paintable_invalidate_contents(paintable);
	g_object_unref(paintable);
	return G_SOURCE_REMOVE;
}

void gfx_drawable_invalidate(struct gfx_drawable *drawable)
{
	// GTK doesn't allow invalidating a paintable while it's being drawn, so we need to queue it up
	g_idle_add_full(G_PRIORITY_HIGH_IDLE + 20, G_SOURCE_FUNC(queue_invalidate_contents), g_object_ref(GDK_PAINTABLE(drawable)), NULL);
}
