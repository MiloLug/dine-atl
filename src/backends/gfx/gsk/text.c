/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>
#include <limits.h>
#include <math.h>
#include <pango/pangocairo.h>
#include <stdlib.h>

#include "src/api-impl-jni/graphics/AndroidPaint.h"

#include "text.h"

/* Each thread measures in a Pango context of its own, with GTK's text settings: a context can't be
 * shared, and GTK's belongs to its thread. */

struct text_settings {
	PangoFontDescription *font;
	cairo_font_options_t *options;
	PangoLanguage *language;
	double resolution;
	gboolean round_positions;
};

static GMutex settings_lock;
static struct text_settings settings; // font is NULL until GTK's are known
static unsigned settings_generation = 1;

struct thread_context {
	PangoContext *context;
	unsigned generation; // of the settings in context
};

static void thread_context_free(gpointer data)
{
	struct thread_context *thread = data;
	g_object_unref(thread->context);
	g_free(thread);
}

static GPrivate thread_context_key = G_PRIVATE_INIT(thread_context_free);

static PangoContext *text_context(void)
{
	struct thread_context *thread = g_private_get(&thread_context_key);
	if (!thread) {
		thread = g_new0(struct thread_context, 1);
		thread->context = pango_font_map_create_context(pango_cairo_font_map_get_default()); // one per thread
		g_private_set(&thread_context_key, thread);
	}
	g_mutex_lock(&settings_lock);
	if (thread->generation != settings_generation && settings.font) {
		pango_context_set_font_description(thread->context, settings.font);
		pango_cairo_context_set_font_options(thread->context, settings.options);
		pango_cairo_context_set_resolution(thread->context, settings.resolution);
		pango_context_set_language(thread->context, settings.language);
		pango_context_set_round_glyph_positions(thread->context, settings.round_positions);
		thread->generation = settings_generation;
	}
	g_mutex_unlock(&settings_lock);
	return thread->context;
}

static void copy_gtk_settings(void)
{
	GtkWidget *label = g_object_ref_sink(gtk_label_new(NULL));
	PangoContext *context = gtk_widget_get_pango_context(label);
	const cairo_font_options_t *options = pango_cairo_context_get_font_options(context);
	g_mutex_lock(&settings_lock);
	if (settings.font) {
		pango_font_description_free(settings.font);
		cairo_font_options_destroy(settings.options);
	}
	settings.font = pango_font_description_copy(pango_context_get_font_description(context));
	settings.options = options ? cairo_font_options_copy(options) : cairo_font_options_create();
	settings.language = pango_context_get_language(context);
	settings.resolution = pango_cairo_context_get_resolution(context);
	settings.round_positions = pango_context_get_round_glyph_positions(context);
	settings_generation++;
	g_mutex_unlock(&settings_lock);
	g_object_unref(label);
}

static guint pending_copy;

static gboolean copy_settings_later(gpointer data)
{
	pending_copy = 0;
	copy_gtk_settings();
	return G_SOURCE_REMOVE;
}

// after GTK's own handlers have taken the change
static void settings_changed(GtkSettings *gtk_settings, GParamSpec *property, gpointer data)
{
	if (!pending_copy)
		pending_copy = g_idle_add_full(G_PRIORITY_HIGH_IDLE, copy_settings_later, NULL, NULL);
}

void gsk_text_follow_gtk(void)
{
	static bool following;
	copy_gtk_settings();
	if (following)
		return;
	following = true;
	g_signal_connect(gtk_settings_get_default(), "notify", G_CALLBACK(settings_changed), NULL);
}

// separators would break the line: they take no width instead
static gunichar on_one_line(gunichar c)
{
	return c == '\n' || c == '\r' || c == 0x2028 || c == 0x2029 || c == 0 ? 0x200B : c;
}

static bool is_high_surrogate(uint16_t unit)
{
	return unit >= 0xD800 && unit < 0xDC00;
}

static bool is_low_surrogate(uint16_t unit)
{
	return unit >= 0xDC00 && unit < 0xE000;
}

PangoLayout *gsk_text_layout(const struct gfx_paint *paint, const uint16_t *text, size_t len, int *byte_of)
{
	GString *utf8 = g_string_sized_new(len + 1);
	for (size_t i = 0; i < len; i++) {
		if (byte_of)
			byte_of[i] = utf8->len;
		gunichar c = text[i];
		if (is_high_surrogate(c) && i + 1 < len && is_low_surrogate(text[i + 1])) {
			i++;
			if (byte_of)
				byte_of[i] = utf8->len;
			c = 0x10000 + ((c - 0xD800) << 10) + (text[i] - 0xDC00);
		} else if (is_high_surrogate(c) || is_low_surrogate(c)) {
			c = 0xFFFD;
		}
		g_string_append_unichar(utf8, on_one_line(c));
	}
	if (byte_of)
		byte_of[len] = utf8->len;

	PangoLayout *layout = pango_layout_new(text_context());
	pango_layout_set_font_description(layout, ((const struct AndroidPaint *)paint)->font);
	PangoAttrList *attributes = pango_attr_list_new();
	pango_attr_list_insert(attributes, pango_attr_font_features_new("tnum")); // as our labels
	pango_layout_set_attributes(layout, attributes);
	pango_attr_list_unref(attributes);
	pango_layout_set_text(layout, utf8->str, utf8->len);
	g_string_free(utf8, TRUE);
	return layout;
}

static float pixels(int units)
{
	return (float)units / PANGO_SCALE;
}

// Pango takes size 0 as none set; Android draws nothing
static bool no_text(const struct gfx_paint *paint)
{
	return gfx_paint_get_text_size(paint) <= 0;
}

void gfx_text_font_metrics(const struct gfx_paint *paint, struct gfx_font_metrics *metrics)
{
	*metrics = (struct gfx_font_metrics){0};
	if (no_text(paint))
		return;
	PangoLayout *layout = gsk_text_layout(paint, (const uint16_t[]){'X'}, 1, NULL);
	int height, baseline = pango_layout_get_baseline(layout);
	pango_layout_get_size(layout, NULL, &height);
	g_object_unref(layout);
	metrics->top = metrics->ascent = -pixels(baseline);
	metrics->bottom = metrics->descent = pixels(height - baseline);
}

static float layout_width(PangoLayout *layout)
{
	int width;
	pango_layout_get_size(layout, &width, NULL);
	return pixels(width);
}

float gfx_text_measure(const struct gfx_paint *paint, const uint16_t *text, size_t len)
{
	if (no_text(paint))
		return 0;
	PangoLayout *layout = gsk_text_layout(paint, text, len, NULL);
	float width = layout_width(layout);
	g_object_unref(layout);
	return width;
}

void gfx_text_carets(const struct gfx_paint *paint, const uint16_t *text, size_t len, float *x)
{
	if (no_text(paint)) {
		for (size_t i = 0; i <= len; i++)
			x[i] = 0;
		return;
	}
	int *byte_of = g_new(int, len + 1);
	PangoLayout *layout = gsk_text_layout(paint, text, len, byte_of);
	float *caret_at = g_new(float, byte_of[len] + 1); // by byte, for a cluster's first; NAN elsewhere
	for (int i = 0; i <= byte_of[len]; i++)
		caret_at[i] = NAN;
	/* Not pango_layout_line_index_to_x, which divides a ligature among its letters, nor PangoLayoutIter,
	 * whose index is a right-to-left cluster's last character. */
	int left = 0;
	for (GSList *run = pango_layout_get_line_readonly(layout, 0)->runs; run; run = run->next) {
		PangoGlyphItem *item = run->data;
		bool right_to_left = item->item->analysis.level % 2;
		int width = pango_glyph_string_get_width(item->glyphs), at = right_to_left ? left + width : left;
		PangoGlyphItemIter cluster; // in the text's order
		for (bool more = pango_glyph_item_iter_init_start(&cluster, item, pango_layout_get_text(layout)); more; more = pango_glyph_item_iter_next_cluster(&cluster)) {
			caret_at[cluster.start_index] = pixels(at);
			int step = right_to_left ? -1 : 1;
			for (int glyph = cluster.start_glyph; glyph != cluster.end_glyph; glyph += step)
				at += step * item->glyphs->glyphs[glyph].geometry.width;
		}
		left += width;
	}
	float caret = 0;
	for (size_t i = 0; i < len; i++) {
		if (!isnan(caret_at[byte_of[i]]))
			caret = caret_at[byte_of[i]];
		x[i] = caret;
	}
	x[len] = layout_width(layout);
	g_free(caret_at);
	g_object_unref(layout);
	g_free(byte_of);
}

void gfx_text_bounds(const struct gfx_paint *paint, const uint16_t *text, size_t len, struct gfx_rect *bounds)
{
	*bounds = (struct gfx_rect){0};
	if (!len || no_text(paint))
		return;
	PangoLayout *layout = gsk_text_layout(paint, text, len, NULL);
	PangoRectangle ink;
	pango_layout_get_extents(layout, &ink, NULL);
	int baseline = pango_layout_get_baseline(layout);
	g_object_unref(layout);
	if (ink.width > 0 && ink.height > 0)
		*bounds = (struct gfx_rect){pixels(ink.x), pixels(ink.y - baseline), pixels(ink.x + ink.width), pixels(ink.y + ink.height - baseline)};
}

size_t gfx_text_break_lines(const struct gfx_paint *paint, const uint16_t *text, size_t len, float width, size_t **ends)
{
	if (!len || no_text(paint) || !(width >= 0) || width >= (float)(INT_MAX / PANGO_SCALE)) {
		*ends = malloc(sizeof(**ends));
		(*ends)[0] = len;
		return 1;
	}
	int *byte_of = g_new(int, len + 1);
	PangoLayout *layout = gsk_text_layout(paint, text, len, byte_of);
	pango_layout_set_wrap(layout, PANGO_WRAP_WORD_CHAR);
	pango_layout_set_width(layout, (int)(width * PANGO_SCALE));
	size_t n = pango_layout_get_line_count(layout), unit = 0;
	*ends = malloc(n * sizeof(**ends));
	for (size_t i = 0; i < n; i++) {
		PangoLayoutLine *line = pango_layout_get_line_readonly(layout, i);
		int end = pango_layout_line_get_start_index(line) + pango_layout_line_get_length(line);
		while (unit < len && byte_of[unit] < end)
			unit++;
		(*ends)[i] = unit;
	}
	(*ends)[n - 1] = len;
	g_object_unref(layout);
	g_free(byte_of);
	return n;
}
