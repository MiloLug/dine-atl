/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>
#include <math.h>
#include <stdlib.h>
#include <string.h>

#include "src/api-impl-jni/graphics/AndroidPaint.h"
#include "src/api-impl-jni/graphics/java_paintable.h"
#include "src/shared/blend.h"
#include "src/shared/matrix.h"
#include "src/shared/path.h"
#include "src/shared/shader.h"

#include "bitmap.h"
#include "canvas.h"
#include "text.h"

static const GdkRGBA white = {1, 1, 1, 1}, transparent = {0, 0, 0, 0};

static const struct AndroidPaint *paint_body(const struct gfx_paint *paint)
{
	return (const struct AndroidPaint *)paint;
}

static graphene_rect_t rect_from_edges(float left, float top, float right, float bottom)
{
	return GRAPHENE_RECT_INIT(fminf(left, right), fminf(top, bottom), fabsf(right - left), fabsf(bottom - top));
}

static graphene_rect_t rect_from_gfx(const struct gfx_rect *rect)
{
	return rect_from_edges(rect->left, rect->top, rect->right, rect->bottom);
}

static bool all_finite(const float *values, size_t n)
{
	for (size_t i = 0; i < n; i++)
		if (!isfinite(values[i]))
			return false;
	return true;
}

static uint32_t argb_of(const GdkRGBA *c)
{
	return (uint32_t)lroundf(c->alpha * 255) << 24 | (uint32_t)lroundf(c->red * 255) << 16 | (uint32_t)lroundf(c->green * 255) << 8 | (uint32_t)lroundf(c->blue * 255);
}

static GdkRGBA rgba_of(uint32_t argb)
{
	return (GdkRGBA){((argb >> 16) & 0xff) / 255.f, ((argb >> 8) & 0xff) / 255.f, (argb & 0xff) / 255.f, (argb >> 24) / 255.f};
}

/* GtkSnapshot can't undo a push by a restore, nor tell its transform, so both are kept here per
 * save. They hang on the snapshot, which may be GTK's own. */

struct level {
	int pushes;
	int below; // a layer blended at its restore: the pushes that stay open for it, 0: any other level
	enum gfx_blend mode;
	graphene_matrix_t matrix; // since the first call on the snapshot
};

static GArray *levels_of(GtkSnapshot *snapshot)
{
	GArray *levels = g_object_get_data(G_OBJECT(snapshot), "atl-levels");
	if (!levels) {
		levels = g_array_new(FALSE, TRUE, sizeof(struct level));
		g_array_set_size(levels, 1); // before any save
		graphene_matrix_init_identity(&g_array_index(levels, struct level, 0).matrix);
		g_object_set_data_full(G_OBJECT(snapshot), "atl-levels", levels, (GDestroyNotify)g_array_unref);
	}
	return levels;
}

static struct level *current_level(GtkSnapshot *snapshot)
{
	GArray *levels = levels_of(snapshot);
	return &g_array_index(levels, struct level, levels->len - 1);
}

static struct level *push_level(GtkSnapshot *snapshot)
{
	GArray *levels = levels_of(snapshot);
	struct level level = {.matrix = current_level(snapshot)->matrix};
	g_array_append_val(levels, level);
	return current_level(snapshot);
}

graphene_rect_t gsk_everywhere(GtkSnapshot *snapshot)
{
	const graphene_matrix_t *m = &current_level(snapshot)->matrix;
	const graphene_rect_t device = GRAPHENE_RECT_INIT(-1e5, -1e5, 2e5, 2e5);
	graphene_matrix_t inverse;
	if (graphene_matrix_get_value(m, 0, 3) != 0 || graphene_matrix_get_value(m, 1, 3) != 0 || !graphene_matrix_inverse(m, &inverse))
		return device;
	graphene_rect_t local;
	graphene_matrix_transform_bounds(&inverse, &device, &local);
	return isfinite(local.size.width) && isfinite(local.size.height) ? local : device;
}

// how far past an antialiased edge a color must reach to be whole there: 2 device pixels
static float edge_reach(GtkSnapshot *snapshot)
{
	const graphene_matrix_t *m = &current_level(snapshot)->matrix;
	float a = graphene_matrix_get_value(m, 0, 0), b = graphene_matrix_get_value(m, 0, 1);
	float c = graphene_matrix_get_value(m, 1, 0), d = graphene_matrix_get_value(m, 1, 1);
	float x2 = a * a + b * b, y2 = c * c + d * d;
	float least = sqrtf(fmaxf(0, (x2 + y2 - hypotf(x2 - y2, 2 * (a * c + b * d))) / 2)); // the smaller singular value
	return least > 2e-4f ? fmaxf(1, 2 / least) : 1e4f;
}

static bool is_whole(float v)
{
	return fabsf(v - roundf(v)) < 1e-3f;
}

// rect covers whole pixels: it has no antialiased edge
static bool on_pixels(GtkSnapshot *snapshot, const graphene_rect_t *rect)
{
	const graphene_matrix_t *m = &current_level(snapshot)->matrix;
	if (graphene_matrix_get_value(m, 0, 1) != 0 || graphene_matrix_get_value(m, 1, 0) != 0)
		return false;
	graphene_rect_t device;
	graphene_matrix_transform_bounds(m, rect, &device);
	return is_whole(device.origin.x) && is_whole(device.origin.y) && is_whole(device.size.width) && is_whole(device.size.height);
}

static bool porter_duff(enum gfx_blend mode, GskPorterDuff *op)
{
	static const GskPorterDuff ops[] = {
		[GFX_BLEND_CLEAR] = GSK_PORTER_DUFF_CLEAR, [GFX_BLEND_SRC] = GSK_PORTER_DUFF_SOURCE, [GFX_BLEND_DST] = GSK_PORTER_DUFF_DEST,
		[GFX_BLEND_SRC_OVER] = GSK_PORTER_DUFF_SOURCE_OVER_DEST, [GFX_BLEND_DST_OVER] = GSK_PORTER_DUFF_DEST_OVER_SOURCE,
		[GFX_BLEND_SRC_IN] = GSK_PORTER_DUFF_SOURCE_IN_DEST, [GFX_BLEND_DST_IN] = GSK_PORTER_DUFF_DEST_IN_SOURCE,
		[GFX_BLEND_SRC_OUT] = GSK_PORTER_DUFF_SOURCE_OUT_DEST, [GFX_BLEND_DST_OUT] = GSK_PORTER_DUFF_DEST_OUT_SOURCE,
		[GFX_BLEND_SRC_ATOP] = GSK_PORTER_DUFF_SOURCE_ATOP_DEST, [GFX_BLEND_DST_ATOP] = GSK_PORTER_DUFF_DEST_ATOP_SOURCE,
		[GFX_BLEND_XOR] = GSK_PORTER_DUFF_XOR,
	};
	if (mode > GFX_BLEND_XOR)
		return false;
	*op = ops[mode];
	return true;
}

// false: PLUS and MODULATE, which are arithmetic nodes
static bool gsk_blend(enum gfx_blend mode, GskBlendMode *blend)
{
	switch (mode) {
	case GFX_BLEND_SCREEN: *blend = GSK_BLEND_MODE_SCREEN; return true;
	case GFX_BLEND_OVERLAY: *blend = GSK_BLEND_MODE_OVERLAY; return true;
	case GFX_BLEND_DARKEN: *blend = GSK_BLEND_MODE_DARKEN; return true;
	case GFX_BLEND_LIGHTEN: *blend = GSK_BLEND_MODE_LIGHTEN; return true;
	case GFX_BLEND_COLOR_DODGE: *blend = GSK_BLEND_MODE_COLOR_DODGE; return true;
	case GFX_BLEND_COLOR_BURN: *blend = GSK_BLEND_MODE_COLOR_BURN; return true;
	case GFX_BLEND_HARD_LIGHT: *blend = GSK_BLEND_MODE_HARD_LIGHT; return true;
	case GFX_BLEND_SOFT_LIGHT: *blend = GSK_BLEND_MODE_SOFT_LIGHT; return true;
	case GFX_BLEND_DIFFERENCE: *blend = GSK_BLEND_MODE_DIFFERENCE; return true;
	case GFX_BLEND_EXCLUSION: *blend = GSK_BLEND_MODE_EXCLUSION; return true;
	case GFX_BLEND_MULTIPLY: *blend = GSK_BLEND_MODE_MULTIPLY; return true;
	case GFX_BLEND_HUE: *blend = GSK_BLEND_MODE_HUE; return true;
	case GFX_BLEND_SATURATION: *blend = GSK_BLEND_MODE_SATURATION; return true;
	case GFX_BLEND_COLOR: *blend = GSK_BLEND_MODE_COLOR; return true;
	case GFX_BLEND_LUMINOSITY: *blend = GSK_BLEND_MODE_LUMINOSITY; return true;
	default: return false;
	}
}

static GskRenderNode *end_node(GtkSnapshot *scratch)
{
	GskRenderNode *node = gtk_snapshot_free_to_node(scratch);
	return node ? node : gsk_container_node_new(NULL, 0);
}

struct operands {
	GskRenderNode *first, *second;
};

static GskRenderNode *swap_operands(GskRenderReplay *replay, GskRenderNode *node, gpointer data)
{
	const struct operands *operands = data;
	if (gsk_render_node_get_node_type(node) != GSK_COLOR_NODE)
		return gsk_render_replay_default(replay, node);
	return gsk_render_node_ref(gsk_color_node_get_color(node)->red > 0 ? operands->first : operands->second);
}

/* k1 * first * second + k2 * first + k3 * second, premultiplied and clamped. GTK makes the node only
 * by its parser: parse one over two marker colors, then put the operands in their place. */
static GskRenderNode *arithmetic_node(const graphene_rect_t *bounds, enum gfx_blend mode, GskRenderNode *first, GskRenderNode *second)
{
	char box[4][G_ASCII_DTOSTR_BUF_SIZE];
	g_ascii_dtostr(box[0], sizeof(box[0]), bounds->origin.x);
	g_ascii_dtostr(box[1], sizeof(box[1]), bounds->origin.y);
	g_ascii_dtostr(box[2], sizeof(box[2]), bounds->size.width);
	g_ascii_dtostr(box[3], sizeof(box[3]), bounds->size.height);
	char *text = g_strdup_printf("arithmetic { bounds: %1$s %2$s %3$s %4$s; k: %5$s;"
	                             " first: color { bounds: %1$s %2$s %3$s %4$s; color: rgb(255,0,0); }"
	                             " second: color { bounds: %1$s %2$s %3$s %4$s; color: rgb(0,0,0); } }",
	                             box[0], box[1], box[2], box[3], mode == GFX_BLEND_PLUS ? "0 1 1 0" : "1 0 0 0");
	GBytes *bytes = g_bytes_new_take(text, strlen(text));
	GskRenderNode *template = gsk_render_node_deserialize(bytes, NULL, NULL);
	g_bytes_unref(bytes);
	if (!template) {
		g_warning_once("GTK doesn't parse the arithmetic node: PLUS and MODULATE draw nothing");
		return NULL;
	}
	GskRenderReplay *replay = gsk_render_replay_new();
	gsk_render_replay_set_node_filter(replay, swap_operands, &(struct operands){first, second}, NULL);
	GskRenderNode *node = gsk_render_replay_filter_node(replay, template);
	gsk_render_replay_free(replay);
	gsk_render_node_unref(template);
	return node;
}

// src blended onto dst within bounds, apart from what is below; takes both nodes
static void append_blend(GtkSnapshot *snapshot, enum gfx_blend mode, GskRenderNode *dst, GskRenderNode *src, const graphene_rect_t *bounds)
{
	GskPorterDuff op;
	GskBlendMode blend;
	if (mode == GFX_BLEND_DST) {
		gtk_snapshot_append_node(snapshot, dst);
	} else if (mode == GFX_BLEND_SRC) {
		gtk_snapshot_append_node(snapshot, src);
	} else if (porter_duff(mode, &op)) {
		gtk_snapshot_push_isolation(snapshot, GSK_ISOLATION_BACKGROUND);
		gtk_snapshot_append_node(snapshot, dst);
		gtk_snapshot_push_composite(snapshot, op);
		gtk_snapshot_append_color(snapshot, &white, bounds);
		gtk_snapshot_pop(snapshot);
		gtk_snapshot_append_node(snapshot, src);
		gtk_snapshot_pop(snapshot);
		gtk_snapshot_pop(snapshot);
	} else if (gsk_blend(mode, &blend)) {
		gtk_snapshot_push_blend(snapshot, blend);
		gtk_snapshot_append_node(snapshot, dst);
		gtk_snapshot_pop(snapshot);
		gtk_snapshot_append_node(snapshot, src);
		gtk_snapshot_pop(snapshot);
	} else {
		GskRenderNode *node = arithmetic_node(bounds, mode, dst, src);
		if (node) {
			gtk_snapshot_append_node(snapshot, node);
			gsk_render_node_unref(node);
		}
	}
	gsk_render_node_unref(dst);
	gsk_render_node_unref(src);
}

static GskRenderNode *draw_node(const struct gsk_draw *draw, enum gsk_part part)
{
	GtkSnapshot *scratch = gtk_snapshot_new();
	draw->fn(scratch, draw, part);
	return end_node(scratch);
}

static void composite(GtkSnapshot *snapshot, const struct gsk_draw *draw)
{
	enum gfx_blend mode = draw->paint->blend;
	struct gsk_painter *painter = gsk_painter_of(snapshot);
	GskPorterDuff op;
	if (painter) {
		gsk_painter_composite(painter, mode, draw);
	} else if (mode == GFX_BLEND_SRC_OVER) {
		draw->fn(snapshot, draw, GSK_CONTENT);
	} else if (mode == GFX_BLEND_DST) {
		return;
	} else if (porter_duff(mode, &op)) {
		gtk_snapshot_push_composite(snapshot, op);
		draw->fn(snapshot, draw, GSK_COVERAGE);
		gtk_snapshot_pop(snapshot);
		draw->fn(snapshot, draw, GSK_SOURCE);
		gtk_snapshot_pop(snapshot);
	} else {
		gtk_snapshot_push_copy(snapshot);
		gtk_snapshot_push_composite(snapshot, GSK_PORTER_DUFF_SOURCE);
		draw->fn(snapshot, draw, GSK_COVERAGE);
		gtk_snapshot_pop(snapshot);
		append_blend(snapshot, mode, gsk_paste_node_new(draw->bounds, 0), draw_node(draw, GSK_SOURCE), draw->bounds);
		gtk_snapshot_pop(snapshot);
		gtk_snapshot_pop(snapshot);
	}
}

void gsk_filtered(GtkSnapshot *snapshot, const struct AndroidPaint *filter, const struct gsk_draw *draw, enum gsk_part part)
{
	if (!gfx_color_filter_is_set(&filter->filter) || filter->filter.mode == GFX_BLEND_DST) {
		draw->fn(snapshot, draw, part);
	} else if (filter->use_color_filter) {
		gtk_snapshot_push_color_matrix(snapshot, &filter->color_matrix, &filter->color_offset);
		if (graphene_vec4_get_w(&filter->color_offset) != 0) // it colors transparent pixels too: a node must hold them
			gtk_snapshot_append_color(snapshot, &transparent, draw->bounds);
		draw->fn(snapshot, draw, part);
		gtk_snapshot_pop(snapshot);
	} else {
		GdkRGBA color = rgba_of(filter->filter.color);
		append_blend(snapshot, filter->filter.mode, draw_node(draw, part), gsk_color_node_new(&color, draw->bounds), draw->bounds);
	}
}

void gsk_append_bitmap_texture(GtkSnapshot *snapshot, bool filter_bitmap, GdkTexture *texture, const graphene_rect_t *bounds)
{
	if (filter_bitmap)
		gtk_snapshot_append_texture(snapshot, texture, bounds);
	else
		gtk_snapshot_append_scaled_texture(snapshot, texture, GSK_SCALING_FILTER_NEAREST, bounds);
}

static void append_shader(GtkSnapshot *snapshot, const struct gfx_shader *shader, const graphene_rect_t *bounds, bool filter_bitmap, float alpha);

static void append_gradient(GtkSnapshot *snapshot, const struct gfx_shader *shader, const graphene_rect_t *bounds, float alpha)
{
	float t_min, t_max;
	shader_t_range(shader, &(struct gfx_rect){bounds->origin.x, bounds->origin.y, bounds->origin.x + bounds->size.width, bounds->origin.y + bounds->size.height}, &t_min, &t_max);
	int k0, k1;
	uint32_t *colors;
	float *positions;
	size_t n = shader_stops(shader, t_min, t_max, &k0, &k1, &colors, &positions);
	GskColorStop *stops = g_new(GskColorStop, n);
	float last = 0;
	for (size_t i = 0; i < n; i++) {
		last = fminf(1, fmaxf(last, positions[i])); // GSK insists on their order
		stops[i] = (GskColorStop){last, rgba_of(colors[i])};
		stops[i].color.alpha *= alpha;
	}
	float dx = shader->x1 - shader->x0, dy = shader->y1 - shader->y0;
	graphene_point_t center = {shader->x0, shader->y0};
	if (shader->kind == SHADER_SWEEP) {
		gtk_snapshot_append_conic_gradient(snapshot, bounds, &center, 90, stops, n); // GSK starts at the top
	} else if (shader->kind == SHADER_RADIAL) {
		gtk_snapshot_append_radial_gradient(snapshot, bounds, &center, shader->radius, shader->radius, k0, k1, stops, n);
	} else if (dx == 0 && dy == 0) {
		gtk_snapshot_append_color(snapshot, &stops[n - 1].color, bounds);
	} else {
		gtk_snapshot_append_linear_gradient(snapshot, bounds, &GRAPHENE_POINT_INIT(center.x + dx * k0, center.y + dy * k0),
		                                    &GRAPHENE_POINT_INIT(center.x + dx * k1, center.y + dy * k1), stops, n);
	}
	g_free(stops);
	free(positions);
	free(colors);
}

/* One axis of a tiled bitmap, as a run of its texels to draw once or over and over */
struct tiling {
	int start, step, n; // n texels, each step wide, from start
	enum shader_tile mode;
	bool repeats;
};

#define MAX_TILE 4096 // texels an axis

// the texels needed past the bitmap's edge, one more for the filter
static int texels_past(float needed)
{
	return (int)fminf(1e6, ceilf(fmaxf(0, needed))) + 1;
}

// in steps, or an animated scale would need a new texture for each frame
static int round_up(int texels)
{
	int step = 4;
	while (step * 8 <= texels)
		step *= 2;
	return (texels + step - 1) / step * step;
}

// the texels that min to max need, or a period of them
static struct tiling tile_axis(enum shader_tile tile, int size, float min, float max)
{
	struct tiling tiling = {0, 1, size, SHADER_CLAMP, false};
	if (min >= -0.01f && max <= size + 0.01f) // the rounding of a rectangle that is the bitmap's
		return tiling;
	const int most = MAX(MAX_TILE, size * 2);
	int before = texels_past(-min), after = texels_past(max - size);
	bool only_exact_fits = before + size + after <= most && round_up(before) + size + round_up(after) > most;
	if (!only_exact_fits) {
		before = round_up(before);
		after = round_up(after);
	}
	int n = before + size + after;
	tiling.mode = tile;
	if (tile == SHADER_CLAMP || (tile == SHADER_MIRROR && n < size * 2)) {
		tiling.start = -before;
		tiling.n = n;
	} else {
		tiling.repeats = true;
		tiling.n = tile == SHADER_MIRROR ? size * 2 : size;
	}
	if (tiling.n > most) { // the bitmap is drawn far smaller than it is
		tiling.step = (tiling.n + MAX_TILE - 1) / MAX_TILE;
		tiling.n = (tiling.n + tiling.step - 1) / tiling.step;
	}
	return tiling;
}

static bool is_whole_bitmap(const struct tiling *tiling, int size)
{
	return tiling->start == 0 && tiling->step == 1 && tiling->n == size;
}

static int texel(const struct tiling *tiling, int i, int size)
{
	int at = tiling->start + i * tiling->step;
	if (tiling->mode == SHADER_CLAMP)
		return CLAMP(at, 0, size - 1);
	int period = tiling->mode == SHADER_MIRROR ? size * 2 : size;
	at = (at % period + period) % period;
	return at < size ? at : period - 1 - at;
}

struct tiled {
	struct tiling x, y;
	GdkTexture *texture; // held
};

static void tiled_free(gpointer data)
{
	g_object_unref(((struct tiled *)data)->texture);
	g_free(data);
}

static bool same_tiling(const struct tiling *a, const struct tiling *b)
{
	return a->start == b->start && a->step == b->step && a->n == b->n && a->mode == b->mode;
}

static GdkTexture *make_tiled_texture(const struct gfx_bitmap *bitmap, const struct tiling *x, const struct tiling *y)
{
	size_t stride = (size_t)x->n * 4;
	uint32_t *words = g_malloc_n(y->n, stride);
	int *columns = g_new(int, x->n);
	for (int i = 0; i < x->n; i++)
		columns[i] = texel(x, i, bitmap->width);
	for (int j = 0; j < y->n; j++) {
		const uint32_t *row = bitmap->words + (size_t)texel(y, j, bitmap->height) * bitmap->width;
		for (int i = 0; i < x->n; i++)
			words[(size_t)j * x->n + i] = row[columns[i]];
	}
	g_free(columns);
	GBytes *bytes = g_bytes_new_take(words, y->n * stride);
	GdkTexture *texture = gdk_memory_texture_new(x->n, y->n, GDK_MEMORY_DEFAULT, bytes, stride);
	g_bytes_unref(bytes);
	return texture;
}

/* The texture last made hangs on the bitmap's own, which goes when the pixels change: a view draws
 * the same one each frame. */
static GdkTexture *tiled_texture(struct gfx_bitmap *bitmap, const struct tiling *x, const struct tiling *y)
{
	GdkTexture *own = gsk_bitmap_texture(bitmap), *texture = NULL;
	pthread_mutex_lock(&bitmap->image_lock);
	struct tiled *last = g_object_get_data(G_OBJECT(own), "atl-tiled");
	if (last && same_tiling(&last->x, x) && same_tiling(&last->y, y))
		texture = g_object_ref(last->texture);
	pthread_mutex_unlock(&bitmap->image_lock);
	if (!texture) {
		texture = make_tiled_texture(bitmap, x, y);
		struct tiled *tiled = g_new(struct tiled, 1);
		*tiled = (struct tiled){*x, *y, g_object_ref(texture)};
		pthread_mutex_lock(&bitmap->image_lock);
		g_object_set_data_full(G_OBJECT(own), "atl-tiled", tiled, tiled_free);
		pthread_mutex_unlock(&bitmap->image_lock);
	}
	g_object_unref(own);
	return texture;
}

// scale and offset: from the bitmap's pixels to the space of bounds
static void append_bitmap_shader(GtkSnapshot *snapshot, const struct gfx_shader *shader, const graphene_rect_t *bounds,
                                 float sx, float sy, float dx, float dy, bool filter_bitmap)
{
	struct gfx_bitmap *bitmap = shader->bitmap;
	float left = (bounds->origin.x - dx) / sx, top = (bounds->origin.y - dy) / sy;
	struct tiling x = tile_axis(shader->tile, bitmap->width, left, left + bounds->size.width / sx);
	struct tiling y = tile_axis(shader->tile_y, bitmap->height, top, top + bounds->size.height / sy);
	bool whole = is_whole_bitmap(&x, bitmap->width) && is_whole_bitmap(&y, bitmap->height);
	GdkTexture *texture = whole ? gsk_bitmap_texture(bitmap) : tiled_texture(bitmap, &x, &y);
	graphene_rect_t tile = GRAPHENE_RECT_INIT(dx + x.start * sx, dy + y.start * sy, (float)x.n * x.step * sx, (float)y.n * y.step * sy);
	if (x.repeats || y.repeats)
		gtk_snapshot_push_repeat(snapshot, bounds, &tile);
	else
		gtk_snapshot_push_clip(snapshot, bounds);
	gsk_append_bitmap_texture(snapshot, filter_bitmap, texture, &tile);
	gtk_snapshot_pop(snapshot);
	g_object_unref(texture);
}

static GskRenderNode *shader_node(const struct gfx_shader *shader, const graphene_rect_t *bounds, bool filter_bitmap)
{
	GtkSnapshot *scratch = gtk_snapshot_new();
	if (shader)
		append_shader(scratch, shader, bounds, filter_bitmap, 1);
	return end_node(scratch);
}

static void append_local_shader(GtkSnapshot *snapshot, const struct gfx_shader *shader, const graphene_rect_t *bounds, bool filter_bitmap, float alpha)
{
	if (shader->kind == SHADER_BITMAP)
		append_bitmap_shader(snapshot, shader, bounds, 1, 1, 0, 0, filter_bitmap);
	else if (shader->kind == SHADER_COMPOSE)
		append_blend(snapshot, shader->mode, shader_node(shader->dst, bounds, filter_bitmap), shader_node(shader->src, bounds, filter_bitmap), bounds);
	else
		append_gradient(snapshot, shader, bounds, alpha);
}

/* The shader's colors all over bounds; a local matrix counts without its perspective. A gradient
 * takes alpha, any other shader is drawn opaque. */
static void append_shader(GtkSnapshot *snapshot, const struct gfx_shader *shader, const graphene_rect_t *bounds, bool filter_bitmap, float alpha)
{
	const graphene_matrix_t *m = &shader->matrix;
	float xx = graphene_matrix_get_value(m, 0, 0), yx = graphene_matrix_get_value(m, 0, 1);
	float xy = graphene_matrix_get_value(m, 1, 0), yy = graphene_matrix_get_value(m, 1, 1);
	float dx = graphene_matrix_get_value(m, 3, 0), dy = graphene_matrix_get_value(m, 3, 1);
	if (xx == 1 && yx == 0 && xy == 0 && yy == 1 && dx == 0 && dy == 0) {
		append_local_shader(snapshot, shader, bounds, filter_bitmap, alpha);
		return;
	}
	float determinant = xx * yy - xy * yx;
	if (!isfinite(determinant) || determinant == 0 || !isfinite(dx) || !isfinite(dy))
		return; // as Skia: no shader without an inverse
	// in place of a transform: cairo would sample a scaled texture twice
	if (shader->kind == SHADER_BITMAP && yx == 0 && xy == 0 && xx > 0 && yy > 0) {
		append_bitmap_shader(snapshot, shader, bounds, xx, yy, dx, dy, filter_bitmap);
		return;
	}
	GskTransform *transform = gsk_transform_matrix_2d(NULL, xx, yx, xy, yy, dx, dy);
	GskTransform *inverse = gsk_transform_invert(gsk_transform_ref(transform));
	if (inverse) {
		graphene_rect_t local;
		gsk_transform_transform_bounds(inverse, bounds, &local);
		gtk_snapshot_push_clip(snapshot, bounds);
		gtk_snapshot_transform(snapshot, transform);
		append_local_shader(snapshot, shader, &local, filter_bitmap, alpha);
		gtk_snapshot_pop(snapshot);
		gsk_transform_unref(inverse);
	}
	gsk_transform_unref(transform);
}

static void draw_shader_at_alpha(GtkSnapshot *snapshot, const struct gsk_draw *draw, enum gsk_part part)
{
	const struct gfx_shader *shader = draw->paint->shader;
	float alpha = draw->paint->color.alpha;
	bool in_a_node = alpha < 1 && (shader->kind == SHADER_BITMAP || shader->kind == SHADER_COMPOSE);
	if (in_a_node)
		gtk_snapshot_push_opacity(snapshot, alpha);
	append_shader(snapshot, shader, draw->bounds, draw->paint->filter_bitmap, alpha);
	if (in_a_node)
		gtk_snapshot_pop(snapshot);
}

static GdkRGBA filtered_color(const struct AndroidPaint *paint)
{
	struct blend_color c = blend_filter_word(&paint->filter, argb_of(&paint->color));
	if (c.a <= 0)
		return transparent;
	return (GdkRGBA){fminf(1, c.r / c.a), fminf(1, c.g / c.a), fminf(1, c.b / c.a), c.a};
}

// the paint's color or shader through its filter, all over bounds
static void append_source(GtkSnapshot *snapshot, const struct AndroidPaint *paint, const graphene_rect_t *bounds)
{
	if (!paint->shader) {
		GdkRGBA color = filtered_color(paint);
		gtk_snapshot_append_color(snapshot, &color, bounds);
		return;
	}
	struct gsk_draw draw = {draw_shader_at_alpha, NULL, paint, bounds};
	gsk_filtered(snapshot, paint, &draw, GSK_SOURCE);
}

struct shape {
	const graphene_rect_t *rect; // else rounded, else path
	const GskRoundedRect *rounded;
	GskPath *path; // what is stroked; NULL when only filled
	PangoLayout *layout; // what is filled in path's place, or NULL
	graphene_point_t origin; // path's and layout's
	GskFillRule rule;
	bool fill, stroke;
};

static void append_shape(GtkSnapshot *snapshot, const struct shape *shape, const GskStroke *stroke, const GdkRGBA *color)
{
	bool moved = shape->origin.x != 0 || shape->origin.y != 0;
	if (moved) {
		gtk_snapshot_save(snapshot);
		gtk_snapshot_translate(snapshot, &shape->origin);
	}
	if (!shape->fill) {
	} else if (shape->rect) {
		gtk_snapshot_append_color(snapshot, color, shape->rect);
	} else if (shape->rounded) {
		gtk_snapshot_push_rounded_clip(snapshot, shape->rounded);
		gtk_snapshot_append_color(snapshot, color, &shape->rounded->bounds);
		gtk_snapshot_pop(snapshot);
	} else if (shape->layout) {
		gtk_snapshot_append_layout(snapshot, shape->layout, color);
	} else {
		gtk_snapshot_append_fill(snapshot, shape->path, shape->rule, color);
	}
	if (shape->stroke)
		gtk_snapshot_append_stroke(snapshot, shape->path, stroke, color);
	if (moved)
		gtk_snapshot_restore(snapshot);
}

static void draw_shape_part(GtkSnapshot *snapshot, const struct gsk_draw *draw, enum gsk_part part)
{
	const struct shape *shape = draw->data;
	const struct AndroidPaint *paint = draw->paint;
	if (part == GSK_COVERAGE) {
		append_shape(snapshot, shape, paint->gsk_stroke, &white);
	} else if (part == GSK_SOURCE) {
		append_source(snapshot, paint, draw->bounds);
	} else if (!paint->shader) {
		GdkRGBA color = filtered_color(paint);
		bool covers_twice = shape->fill && shape->stroke && color.alpha < 1;
		if (covers_twice) {
			gtk_snapshot_push_opacity(snapshot, color.alpha);
			color.alpha = 1;
		}
		append_shape(snapshot, shape, paint->gsk_stroke, &color);
		if (covers_twice)
			gtk_snapshot_pop(snapshot);
	} else if (!shape->stroke && (shape->rect || shape->rounded)) {
		if (shape->rect)
			gtk_snapshot_push_clip(snapshot, shape->rect);
		else
			gtk_snapshot_push_rounded_clip(snapshot, shape->rounded);
		append_source(snapshot, paint, draw->bounds);
		gtk_snapshot_pop(snapshot);
	} else if (shape->path && shape->fill != shape->stroke && shape->origin.x == 0 && shape->origin.y == 0) {
		if (shape->fill)
			gtk_snapshot_push_fill(snapshot, shape->path, shape->rule);
		else
			gtk_snapshot_push_stroke(snapshot, shape->path, paint->gsk_stroke);
		append_source(snapshot, paint, draw->bounds);
		gtk_snapshot_pop(snapshot);
	} else {
		gtk_snapshot_push_mask(snapshot, GSK_MASK_MODE_ALPHA);
		append_shape(snapshot, shape, paint->gsk_stroke, &white);
		gtk_snapshot_pop(snapshot);
		append_source(snapshot, paint, draw->bounds);
		gtk_snapshot_pop(snapshot);
	}
}

static graphene_rect_t outset(const graphene_rect_t *rect, float by)
{
	return GRAPHENE_RECT_INIT(rect->origin.x - by, rect->origin.y - by, rect->size.width + 2 * by, rect->size.height + 2 * by);
}

static void draw_shape(GtkSnapshot *snapshot, const struct shape *shape, const graphene_rect_t *fill_bounds, const struct AndroidPaint *paint)
{
	graphene_rect_t bounds = *fill_bounds, stroke_bounds;
	if (shape->stroke && gsk_path_get_stroke_bounds(shape->path, paint->gsk_stroke, &stroke_bounds)) {
		graphene_rect_offset(&stroke_bounds, shape->origin.x, shape->origin.y);
		if (shape->fill)
			graphene_rect_union(&bounds, &stroke_bounds, &bounds);
		else
			bounds = stroke_bounds;
	}
	// a shape that is its bitmap shader's bitmap takes the bitmap's own texture; a soft edge may fade when its view is off the pixels
	bool is_bitmap = paint->shader && paint->shader->kind == SHADER_BITMAP && !shape->layout && on_pixels(snapshot, &bounds);
	if (!is_bitmap)
		bounds = outset(&bounds, edge_reach(snapshot));
	composite(snapshot, &(struct gsk_draw){draw_shape_part, shape, paint, &bounds});
}

void gfx_canvas_draw_path(struct gfx_canvas *canvas, struct gfx_path *path, bool even_odd, const struct gfx_paint *gfx_paint)
{
	const struct AndroidPaint *paint = paint_body(gfx_paint);
	if (!all_finite(path->points, path->n_points)) // SkCanvas draws none of it
		return;
	struct gfx_rect edges;
	path_bounds(path, &edges);
	graphene_rect_t bounds = rect_from_gfx(&edges);
	struct shape shape = {.rule = even_odd ? GSK_FILL_RULE_EVEN_ODD : GSK_FILL_RULE_WINDING, .fill = paint->is_fill, .stroke = paint->is_stroke};
	struct gfx_rect as_rect;
	graphene_rect_t rect;
	if (!paint->is_stroke && path_is_rect(path, &as_rect)) {
		rect = rect_from_gfx(&as_rect);
		shape.rect = &rect;
		draw_shape(GTK_SNAPSHOT(canvas), &shape, &bounds, paint);
		return;
	}
	shape.path = gsk_path_from_gfx(path);
	draw_shape(GTK_SNAPSHOT(canvas), &shape, &bounds, paint);
	gsk_path_unref(shape.path);
}

// takes the path
static void draw_own_path(struct gfx_canvas *canvas, struct gfx_path *path, const struct gfx_paint *paint)
{
	gfx_canvas_draw_path(canvas, path, false, paint);
	path_unref(path);
}

void gfx_canvas_draw_rect(struct gfx_canvas *canvas, float left, float top, float right, float bottom, const struct gfx_paint *paint)
{
	if (!all_finite((float[]){left, top, right, bottom}, 4))
		return;
	if (paint_body(paint)->is_stroke) {
		struct gfx_path *path = path_new();
		path_add_rect(path, fminf(left, right), fminf(top, bottom), fmaxf(left, right), fmaxf(top, bottom), false);
		draw_own_path(canvas, path, paint);
		return;
	}
	graphene_rect_t rect = rect_from_edges(left, top, right, bottom);
	if (rect.size.width > 0 && rect.size.height > 0)
		draw_shape(GTK_SNAPSHOT(canvas), &(struct shape){.rect = &rect, .fill = true}, &rect, paint_body(paint));
}

void gfx_canvas_draw_round_rect(struct gfx_canvas *canvas, float left, float top, float right, float bottom, float rx, float ry, const struct gfx_paint *paint)
{
	if (!all_finite((float[]){left, top, right, bottom, rx, ry}, 6))
		return;
	float radii[8] = {rx, ry, rx, ry, rx, ry, rx, ry};
	if (paint_body(paint)->is_stroke) {
		struct gfx_path *path = path_new();
		path_add_round_rect(path, left, top, right, bottom, radii, false);
		draw_own_path(canvas, path, paint);
		return;
	}
	graphene_rect_t rect = rect_from_edges(left, top, right, bottom);
	if (rect.size.width <= 0 || rect.size.height <= 0)
		return;
	path_fit_round_rect_radii(rect.size.width, rect.size.height, radii);
	graphene_size_t corners[4];
	for (int i = 0; i < 4; i++)
		corners[i] = GRAPHENE_SIZE_INIT(radii[i * 2], radii[i * 2 + 1]);
	GskRoundedRect rounded;
	gsk_rounded_rect_init(&rounded, &rect, &corners[0], &corners[1], &corners[2], &corners[3]);
	draw_shape(GTK_SNAPSHOT(canvas), &(struct shape){.rounded = &rounded, .fill = true}, &rect, paint_body(paint));
}

void gfx_canvas_draw_arc(struct gfx_canvas *canvas, float left, float top, float right, float bottom, float start, float sweep, bool use_center, const struct gfx_paint *paint)
{
	if (!all_finite((float[]){left, top, right, bottom, start, sweep}, 6))
		return;
	struct gfx_path *path = path_new();
	path_add_draw_arc(path, left, top, right, bottom, start, sweep, use_center);
	draw_own_path(canvas, path, paint);
}

void gfx_canvas_draw_line(struct gfx_canvas *canvas, float x0, float y0, float x1, float y1, const struct gfx_paint *paint)
{
	struct AndroidPaint stroked = *paint_body(paint);
	stroked.is_fill = false;
	stroked.is_stroke = true;
	struct gfx_path *path = path_new();
	path_move_to(path, x0, y0);
	path_line_to(path, x1, y1);
	draw_own_path(canvas, path, (const struct gfx_paint *)&stroked);
}

void gfx_canvas_draw_text(struct gfx_canvas *canvas, const uint16_t *text, size_t len, float x, float y, const struct gfx_paint *gfx_paint)
{
	const struct AndroidPaint *paint = paint_body(gfx_paint);
	if (!len || gfx_paint_get_text_size(gfx_paint) <= 0 || !isfinite(x) || !isfinite(y))
		return;
	PangoLayout *layout = gsk_text_layout(gfx_paint, text, len, NULL);
	int width;
	pango_layout_get_size(layout, &width, NULL);
	if (paint->alignment != PANGO_ALIGN_LEFT)
		x -= (float)width / PANGO_SCALE / (paint->alignment == PANGO_ALIGN_CENTER ? 2 : 1);
	PangoRectangle ink;
	pango_layout_get_pixel_extents(layout, &ink, NULL);
	struct shape shape = {
		.layout = layout,
		.origin = {x, y - (float)pango_layout_get_baseline(layout) / PANGO_SCALE},
		.fill = paint->is_fill,
		.stroke = paint->is_stroke,
	};
	if (shape.stroke) {
		GskPathBuilder *builder = gsk_path_builder_new();
		gsk_path_builder_add_layout(builder, layout);
		shape.path = gsk_path_builder_free_to_path(builder);
	}
	graphene_rect_t bounds = GRAPHENE_RECT_INIT(shape.origin.x + ink.x, shape.origin.y + ink.y, ink.width, ink.height);
	draw_shape(GTK_SNAPSHOT(canvas), &shape, &bounds, paint);
	if (shape.path)
		gsk_path_unref(shape.path);
	g_object_unref(layout);
}

struct bitmap_draw {
	struct gfx_bitmap *bitmap;
	graphene_rect_t dst;    // where it shows; the draw's bounds reach past its antialiased edge
	graphene_rect_t placed; // the whole bitmap's rectangle
	bool is_mask;
};

static void draw_texture_at_alpha(GtkSnapshot *snapshot, const struct gsk_draw *draw, enum gsk_part part)
{
	const struct bitmap_draw *bitmap = draw->data;
	const graphene_rect_t *placed = &bitmap->placed;
	float alpha = bitmap->is_mask ? 1 : draw->paint->color.alpha;
	if (alpha < 1)
		gtk_snapshot_push_opacity(snapshot, alpha);
	if (graphene_rect_equal(placed, draw->bounds)) {
		GdkTexture *texture = gsk_bitmap_texture(bitmap->bitmap);
		gsk_append_bitmap_texture(snapshot, draw->paint->filter_bitmap, texture, placed);
		g_object_unref(texture);
	} else { // a part of it, or more: its edges go on
		const struct gfx_shader shader = {.kind = SHADER_BITMAP, .tile = SHADER_CLAMP, .tile_y = SHADER_CLAMP, .bitmap = bitmap->bitmap};
		append_bitmap_shader(snapshot, &shader, draw->bounds, placed->size.width / bitmap->bitmap->width, placed->size.height / bitmap->bitmap->height,
		                     placed->origin.x, placed->origin.y, draw->paint->filter_bitmap);
	}
	if (alpha < 1)
		gtk_snapshot_pop(snapshot);
}

static void draw_bitmap_part(GtkSnapshot *snapshot, const struct gsk_draw *draw, enum gsk_part part)
{
	const struct bitmap_draw *bitmap = draw->data;
	struct gsk_draw texture = {draw_texture_at_alpha, bitmap, draw->paint, part == GSK_SOURCE ? draw->bounds : &bitmap->dst};
	if (part == GSK_COVERAGE) {
		gtk_snapshot_append_color(snapshot, &white, &bitmap->dst);
	} else if (bitmap->is_mask) {
		gtk_snapshot_push_mask(snapshot, GSK_MASK_MODE_ALPHA);
		texture.fn(snapshot, &texture, part);
		gtk_snapshot_pop(snapshot);
		append_source(snapshot, draw->paint, draw->bounds);
		gtk_snapshot_pop(snapshot);
	} else {
		gsk_filtered(snapshot, draw->paint, &texture, part);
	}
}

void gfx_canvas_draw_bitmap(struct gfx_canvas *canvas, struct gfx_bitmap *bitmap, const struct gfx_rect *src, const struct gfx_rect *dst, const struct gfx_paint *gfx_paint)
{
	GtkSnapshot *snapshot = GTK_SNAPSHOT(canvas);
	const struct AndroidPaint *paint = paint_body(gfx_paint);
	struct gsk_painter *painter = gsk_painter_of(snapshot);
	bool is_mask = bitmap->config == GFX_BITMAP_ALPHA_8;
	if (painter && !(is_mask && paint->shader)) {
		gsk_painter_draw_bitmap(painter, bitmap, src, dst, paint);
		return;
	}
	struct bitmap_draw draw = {bitmap, rect_from_gfx(dst), rect_from_gfx(dst), is_mask};
	if (src) {
		float sx = draw.dst.size.width / (src->right - src->left), sy = draw.dst.size.height / (src->bottom - src->top);
		draw.placed = GRAPHENE_RECT_INIT(draw.dst.origin.x - src->left * sx, draw.dst.origin.y - src->top * sy, bitmap->width * sx, bitmap->height * sy);
		if (!graphene_rect_intersection(&draw.dst, &draw.placed, &draw.dst))
			return;
	}
	graphene_rect_t bounds = on_pixels(snapshot, &draw.dst) ? draw.dst : outset(&draw.dst, edge_reach(snapshot));
	composite(snapshot, &(struct gsk_draw){draw_bitmap_part, &draw, paint, &bounds});
}

void gfx_canvas_draw_drawable(struct gfx_canvas *canvas, struct gfx_drawable *drawable, int width, int height)
{
	if (JAVA_IS_PAINTABLE(drawable))
		return;
	struct gsk_painter *painter = gsk_painter_of(GTK_SNAPSHOT(canvas));
	if (painter)
		gsk_painter_draw_paintable(painter, GDK_PAINTABLE(drawable), width, height);
	else
		gdk_paintable_snapshot(GDK_PAINTABLE(drawable), GDK_SNAPSHOT(canvas), width, height);
}

struct gfx_canvas *gfx_canvas_new(void)
{
	return (struct gfx_canvas *)gtk_snapshot_new();
}

static void end_levels(GtkSnapshot *snapshot)
{
	GArray *levels = levels_of(snapshot);
	while (levels->len > 1)
		gfx_canvas_restore((struct gfx_canvas *)snapshot);
	struct level *base = current_level(snapshot);
	for (; base->pushes; base->pushes--)
		gtk_snapshot_pop(snapshot);
}

GskRenderNode *gsk_canvas_free_to_node(struct gfx_canvas *canvas)
{
	end_levels(GTK_SNAPSHOT(canvas));
	return end_node(GTK_SNAPSHOT(canvas));
}

void gfx_canvas_free(struct gfx_canvas *canvas)
{
	if (!gsk_painter_of(GTK_SNAPSHOT(canvas)))
		end_levels(GTK_SNAPSHOT(canvas));
	g_object_unref(canvas);
}

void gfx_canvas_save(struct gfx_canvas *canvas)
{
	struct gsk_painter *painter = gsk_painter_of(GTK_SNAPSHOT(canvas));
	if (painter)
		gsk_painter_save(painter);
	else
		gtk_snapshot_save(GTK_SNAPSHOT(canvas));
	push_level(GTK_SNAPSHOT(canvas));
}

static void push_composite_everywhere(GtkSnapshot *snapshot, GskPorterDuff op)
{
	gtk_snapshot_push_composite(snapshot, op);
	graphene_rect_t everywhere = gsk_everywhere(snapshot);
	gtk_snapshot_append_color(snapshot, &white, &everywhere);
	gtk_snapshot_pop(snapshot);
}

void gfx_canvas_save_layer(struct gfx_canvas *canvas, const struct gfx_rect *bounds, uint8_t alpha, enum gfx_blend mode)
{
	GtkSnapshot *snapshot = GTK_SNAPSHOT(canvas);
	struct gsk_painter *painter = gsk_painter_of(snapshot);
	struct level *level = push_level(snapshot);
	if (painter) {
		gsk_painter_save_layer(painter, bounds, alpha, mode);
		return;
	}
	gtk_snapshot_save(snapshot);
	level->mode = mode;
	if (bounds) {
		graphene_rect_t rect = rect_from_gfx(bounds);
		gtk_snapshot_push_clip(snapshot, &rect);
		level->pushes++;
	}
	GskPorterDuff op;
	GskBlendMode blend;
	if (mode == GFX_BLEND_DST) {
		alpha = 0;
	} else if (mode == GFX_BLEND_SRC_OVER) {
	} else if (porter_duff(mode, &op)) {
		push_composite_everywhere(snapshot, op);
		level->pushes++;
	} else {
		gtk_snapshot_push_copy(snapshot);
		push_composite_everywhere(snapshot, GSK_PORTER_DUFF_SOURCE);
		level->pushes += 2;
		if (gsk_blend(mode, &blend)) {
			gtk_snapshot_push_blend(snapshot, blend);
			graphene_rect_t everywhere = gsk_everywhere(snapshot);
			gtk_snapshot_append_paste(snapshot, &everywhere, 0);
			gtk_snapshot_pop(snapshot);
			level->pushes++;
		} else {
			level->below = level->pushes - 1;
		}
	}
	if (alpha < 255) {
		gtk_snapshot_push_opacity(snapshot, alpha / 255.);
		level->pushes++;
	}
	gtk_snapshot_push_isolation(snapshot, GSK_ISOLATION_BACKGROUND);
	level->pushes++;
}

// the layer lies in the place of what was below it, whose copy is still at hand: blend the two there
static void blend_layer(GtkSnapshot *snapshot, const struct level *level)
{
	graphene_rect_t everywhere = gsk_everywhere(snapshot);
	gtk_snapshot_push_copy(snapshot);
	push_composite_everywhere(snapshot, GSK_PORTER_DUFF_SOURCE);
	append_blend(snapshot, level->mode, gsk_paste_node_new(&everywhere, 1), gsk_paste_node_new(&everywhere, 0), &everywhere);
	gtk_snapshot_pop(snapshot);
	gtk_snapshot_pop(snapshot);
}

void gfx_canvas_restore(struct gfx_canvas *canvas)
{
	GtkSnapshot *snapshot = GTK_SNAPSHOT(canvas);
	GArray *levels = levels_of(snapshot);
	if (levels->len == 1)
		return;
	struct level level = *current_level(snapshot);
	g_array_set_size(levels, levels->len - 1);
	struct gsk_painter *painter = gsk_painter_of(snapshot);
	if (painter) {
		gsk_painter_restore(painter);
		return;
	}
	for (; level.pushes > level.below; level.pushes--)
		gtk_snapshot_pop(snapshot);
	if (level.below)
		blend_layer(snapshot, &level);
	for (; level.pushes; level.pushes--)
		gtk_snapshot_pop(snapshot);
	gtk_snapshot_restore(snapshot);
}

// matrix applies first
static void note_transform(GtkSnapshot *snapshot, const graphene_matrix_t *matrix)
{
	graphene_matrix_t *current = &current_level(snapshot)->matrix;
	graphene_matrix_multiply(matrix, current, current);
}

void gfx_canvas_concat(struct gfx_canvas *canvas, const graphene_matrix_t *matrix)
{
	GtkSnapshot *snapshot = GTK_SNAPSHOT(canvas);
	note_transform(snapshot, matrix);
	struct gsk_painter *painter = gsk_painter_of(snapshot);
	if (painter) {
		gsk_painter_concat(painter, matrix);
		return;
	}
	float persp_x = graphene_matrix_get_value(matrix, 0, 3), persp_y = graphene_matrix_get_value(matrix, 1, 3), w = graphene_matrix_get_value(matrix, 3, 3);
	if (persp_x != 0 || persp_y != 0 || w == 0) {
		gtk_snapshot_transform_matrix(snapshot, matrix);
		return;
	}
	GskTransform *transform = gsk_transform_matrix_2d(NULL, graphene_matrix_get_value(matrix, 0, 0) / w, graphene_matrix_get_value(matrix, 0, 1) / w,
	                                                  graphene_matrix_get_value(matrix, 1, 0) / w, graphene_matrix_get_value(matrix, 1, 1) / w,
	                                                  graphene_matrix_get_value(matrix, 3, 0) / w, graphene_matrix_get_value(matrix, 3, 1) / w);
	gtk_snapshot_transform(snapshot, transform);
	gsk_transform_unref(transform);
}

void gfx_canvas_translate(struct gfx_canvas *canvas, float dx, float dy)
{
	graphene_matrix_t matrix;
	graphene_matrix_init_translate(&matrix, &GRAPHENE_POINT3D_INIT(dx, dy, 0));
	struct gsk_painter *painter = gsk_painter_of(GTK_SNAPSHOT(canvas));
	note_transform(GTK_SNAPSHOT(canvas), &matrix);
	if (painter)
		gsk_painter_concat(painter, &matrix);
	else
		gtk_snapshot_translate(GTK_SNAPSHOT(canvas), &GRAPHENE_POINT_INIT(dx, dy));
}

void gfx_canvas_rotate(struct gfx_canvas *canvas, float degrees)
{
	graphene_matrix_t matrix;
	gfx_canvas_concat(canvas, matrix_init_rotate(&matrix, degrees, 0, 0));
}

void gfx_canvas_scale(struct gfx_canvas *canvas, float sx, float sy)
{
	graphene_matrix_t matrix;
	graphene_matrix_init_scale(&matrix, sx, sy, 1);
	struct gsk_painter *painter = gsk_painter_of(GTK_SNAPSHOT(canvas));
	note_transform(GTK_SNAPSHOT(canvas), &matrix);
	if (painter)
		gsk_painter_concat(painter, &matrix);
	else
		gtk_snapshot_scale(GTK_SNAPSHOT(canvas), sx, sy);
}

// what is drawn from now on shows outside the shape
static void push_outside(GtkSnapshot *snapshot, const struct shape *shape)
{
	gtk_snapshot_push_mask(snapshot, GSK_MASK_MODE_INVERTED_ALPHA);
	append_shape(snapshot, shape, NULL, &white);
	gtk_snapshot_pop(snapshot);
}

void gfx_canvas_clip_rect(struct gfx_canvas *canvas, float left, float top, float right, float bottom, enum gfx_clip_op op)
{
	GtkSnapshot *snapshot = GTK_SNAPSHOT(canvas);
	struct gsk_painter *painter = gsk_painter_of(snapshot);
	if (painter) {
		gsk_painter_clip_rect(painter, &(struct gfx_rect){left, top, right, bottom}, op);
		return;
	}
	graphene_rect_t rect = rect_from_edges(left, top, right, bottom);
	if (op == GFX_CLIP_DIFFERENCE)
		push_outside(snapshot, &(struct shape){.rect = &rect, .fill = true});
	else
		gtk_snapshot_push_clip(snapshot, &rect);
	current_level(snapshot)->pushes++;
}

void gfx_canvas_clip_path(struct gfx_canvas *canvas, struct gfx_path *path, bool even_odd, enum gfx_clip_op op)
{
	GtkSnapshot *snapshot = GTK_SNAPSHOT(canvas);
	struct gsk_painter *painter = gsk_painter_of(snapshot);
	if (painter) {
		gsk_painter_clip_path(painter, path, even_odd, op);
		return;
	}
	struct gfx_rect rect;
	if (path_is_rect(path, &rect)) {
		gfx_canvas_clip_rect(canvas, rect.left, rect.top, rect.right, rect.bottom, op);
		return;
	}
	struct shape shape = {.path = gsk_path_from_gfx(path), .rule = even_odd ? GSK_FILL_RULE_EVEN_ODD : GSK_FILL_RULE_WINDING, .fill = true};
	if (op == GFX_CLIP_DIFFERENCE)
		push_outside(snapshot, &shape);
	else
		gtk_snapshot_push_fill(snapshot, shape.path, shape.rule);
	current_level(snapshot)->pushes++;
	gsk_path_unref(shape.path);
}

#ifdef ATL_TEST_HOOKS
void gfx_canvas_dump(const struct gfx_canvas *canvas, FILE *out) {}
#endif
