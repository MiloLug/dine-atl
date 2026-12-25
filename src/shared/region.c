/* Portions Copyright (C) 2011 The Android Open Source Project, from
 * core/jni/android/graphics/Region.cpp at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md. */
#include <limits.h>
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "src/slots/gfx.h"

#include "path.h"
#include "region.h"

struct band {
	int top, bottom;
	size_t first, count; // spans first .. first + count - 1 in xs
};

struct region {
	struct band *bands;
	size_t n_bands, bands_size;
	int *xs; // each span's left and right
	size_t n_spans, spans_size;
};

static void *grow(void *array, size_t *size, size_t needed, size_t item)
{
	if (needed <= *size)
		return array;
	*size = needed > *size * 2 ? needed : *size * 2;
	return realloc(array, *size * item);
}

static void clear(struct region *region)
{
	region->n_bands = region->n_spans = 0;
}

/* xs: count spans; a band equal to the last one and touching it extends it */
static void append_band(struct region *region, int top, int bottom, const int *xs, size_t count)
{
	if (!count || bottom <= top)
		return;
	if (region->n_bands) {
		struct band *last = &region->bands[region->n_bands - 1];
		if (last->bottom == top && last->count == count &&
		    !memcmp(&region->xs[last->first * 2], xs, count * 2 * sizeof(*xs))) {
			last->bottom = bottom;
			return;
		}
	}
	region->bands = grow(region->bands, &region->bands_size, region->n_bands + 1, sizeof(*region->bands));
	region->xs = grow(region->xs, &region->spans_size, region->n_spans + count, 2 * sizeof(*region->xs));
	memcpy(&region->xs[region->n_spans * 2], xs, count * 2 * sizeof(*xs));
	region->bands[region->n_bands++] = (struct band){top, bottom, region->n_spans, count};
	region->n_spans += count;
}

static void swap(struct region *a, struct region *b)
{
	struct region tmp = *a;
	*a = *b;
	*b = tmp;
}

struct region *region_new(void)
{
	return calloc(1, sizeof(struct region));
}

void region_free(struct region *region)
{
	free(region->bands);
	free(region->xs);
	free(region);
}

void region_set(struct region *dst, const struct region *src)
{
	if (dst == src)
		return;
	clear(dst);
	for (size_t i = 0; i < src->n_bands; i++) {
		const struct band *band = &src->bands[i];
		append_band(dst, band->top, band->bottom, &src->xs[band->first * 2], band->count);
	}
}

void region_set_rect(struct region *region, int left, int top, int right, int bottom)
{
	clear(region);
	if (right > left)
		append_band(region, top, bottom, (int[]){left, right}, 1);
}

static bool op_inside(enum region_op op, bool a, bool b)
{
	switch (op) {
		case REGION_DIFFERENCE:
			return a && !b;
		case REGION_INTERSECT:
			return a && b;
		case REGION_UNION:
			return a || b;
		case REGION_XOR:
			return a != b;
		case REGION_REVERSE_DIFFERENCE:
			return b && !a;
		case REGION_REPLACE:
			return b;
	}
	return false;
}

// out: room for n_a + n_b spans
static size_t merge_spans(const int *a, size_t n_a, const int *b, size_t n_b, enum region_op op, int *out)
{
	size_t i = 0, j = 0, n = 0;
	bool in = false;
	n_a *= 2;
	n_b *= 2;
	while (i < n_a || j < n_b) {
		int x = i < n_a && (j >= n_b || a[i] <= b[j]) ? a[i] : b[j];
		// an edge at an even index starts a span
		while (i < n_a && a[i] == x)
			i++;
		while (j < n_b && b[j] == x)
			j++;
		bool now = op_inside(op, i & 1, j & 1);
		if (now != in) {
			out[n++] = x;
			in = now;
		}
	}
	return n / 2;
}

static int compare_int(const void *a, const void *b)
{
	int x = *(const int *)a, y = *(const int *)b;
	return (x > y) - (x < y);
}

/* the band of region covering y, from index *i on; y only grows between calls */
static const struct band *band_at(const struct region *region, size_t *i, int y)
{
	while (*i < region->n_bands && region->bands[*i].bottom <= y)
		(*i)++;
	return *i < region->n_bands && region->bands[*i].top <= y ? &region->bands[*i] : NULL;
}

void region_op(struct region *dst, const struct region *a, const struct region *b, enum region_op op)
{
	struct region out = {0};
	size_t n_ys = 0;
	int *ys = malloc((a->n_bands + b->n_bands) * 2 * sizeof(*ys) + 1);
	for (size_t i = 0; i < a->n_bands; i++) {
		ys[n_ys++] = a->bands[i].top;
		ys[n_ys++] = a->bands[i].bottom;
	}
	for (size_t i = 0; i < b->n_bands; i++) {
		ys[n_ys++] = b->bands[i].top;
		ys[n_ys++] = b->bands[i].bottom;
	}
	qsort(ys, n_ys, sizeof(*ys), compare_int);

	int *spans = malloc((a->n_spans + b->n_spans) * 2 * sizeof(*spans) + 1);
	size_t ia = 0, ib = 0;
	for (size_t k = 0; k + 1 < n_ys; k++) {
		if (ys[k] == ys[k + 1])
			continue;
		const struct band *band_a = band_at(a, &ia, ys[k]);
		const struct band *band_b = band_at(b, &ib, ys[k]);
		size_t n = merge_spans(band_a ? &a->xs[band_a->first * 2] : NULL, band_a ? band_a->count : 0,
		                       band_b ? &b->xs[band_b->first * 2] : NULL, band_b ? band_b->count : 0, op, spans);
		append_band(&out, ys[k], ys[k + 1], spans, n);
	}
	free(spans);
	free(ys);

	swap(dst, &out);
	free(out.bands);
	free(out.xs);
}

// an edge of the outline over the rows whose centres it crosses
struct edge {
	int top, bottom;
	double cross, dx, dy; // x at y is (cross + y * dx) / dy: no end point, which may be far away, loses the digits near the clip
	int winding;
};

// from row y on, everything in the area has this much more winding
struct step {
	int y, winding;
};

struct outline {
	struct region_rect area;
	struct edge *edges;
	size_t n_edges, edges_size;
	struct step *steps;
	size_t n_steps, steps_size;
};

/* Skia's non-antialiased rounding: a pixel row or column is in when its centre is past the start
 * edge and not past the end one. Clamped before the cast: v may lie beyond an int's range. */
static int round_edge(double v, int min, int max)
{
	return (int)fmax(min, fmin(max, floor(v + 0.5)));
}

static double edge_x(const struct edge *edge, int row)
{
	return (edge->cross + (row + 0.5) * edge->dx) / edge->dy;
}

// down the rows
static bool goes_right(const struct edge *edge)
{
	return edge->dx * edge->dy >= 0;
}

// the edge's first row at or past x, in the direction it goes; its bottom when none is
static int row_past(const struct edge *edge, double x)
{
	bool rightwards = goes_right(edge);
	int low = edge->top, high = edge->bottom;
	while (low < high) {
		int row = low + (int)(((int64_t)high - low) / 2);
		double at = edge_x(edge, row);
		if (rightwards ? at >= x : at <= x)
			high = row;
		else
			low = row + 1;
	}
	return low;
}

// Only the rows where the edge is between the area's sides stay an edge: left of them it is a step, right of them nothing.
static void add_edge(void *data, float x0, float y0, float x1, float y1)
{
	struct outline *outline = data;
	const struct region_rect *area = &outline->area;
	int top = round_edge(fminf(y0, y1), area->top, area->bottom), bottom = round_edge(fmaxf(y0, y1), area->top, area->bottom);
	if (top >= bottom)
		return;
	struct edge edge = {top, bottom, x0, 0, 1, y1 > y0 ? 1 : -1};
	if (x0 != x1) {
		edge.cross = (double)x0 * y1 - (double)x1 * y0;
		edge.dx = (double)x1 - x0;
		edge.dy = (double)y1 - y0;
	}
	int past_left = row_past(&edge, area->left), past_right = row_past(&edge, area->right);
	bool rightwards = goes_right(&edge);
	int step_top = rightwards ? top : past_left, step_bottom = rightwards ? past_left : bottom;
	if (step_top < step_bottom) {
		outline->steps = grow(outline->steps, &outline->steps_size, outline->n_steps + 2, sizeof(*outline->steps));
		outline->steps[outline->n_steps++] = (struct step){step_top, edge.winding};
		outline->steps[outline->n_steps++] = (struct step){step_bottom, -edge.winding};
	}
	edge.top = rightwards ? past_left : past_right;
	edge.bottom = rightwards ? past_right : past_left;
	if (edge.top < edge.bottom) {
		outline->edges = grow(outline->edges, &outline->edges_size, outline->n_edges + 1, sizeof(*outline->edges));
		outline->edges[outline->n_edges++] = edge;
	}
}

static int compare_edge(const void *a, const void *b)
{
	return compare_int(&((const struct edge *)a)->top, &((const struct edge *)b)->top);
}

static int compare_step(const void *a, const void *b)
{
	return compare_int(&((const struct step *)a)->y, &((const struct step *)b)->y);
}

struct crossing {
	double x;
	int winding;
};

static int compare_crossing(const void *a, const void *b)
{
	double x = ((const struct crossing *)a)->x, y = ((const struct crossing *)b)->x;
	return (x > y) - (x < y);
}

// the spans of a row that these crossings cut; returns their count
static size_t row_spans(const struct crossing *crossings, size_t n, int winding, const struct region_rect *area, bool even_odd, bool inverse, int *spans)
{
	size_t n_spans = 0;
	double start = area->left;
	for (size_t i = 0; i <= n; i++) {
		double end = i < n ? crossings[i].x : area->right;
		if ((even_odd ? winding & 1 : winding != 0) != inverse) {
			int left = round_edge(start, area->left, area->right), right = round_edge(end, area->left, area->right);
			if (right > left && n_spans && spans[n_spans * 2 - 1] >= left) { // touches the last one
				spans[n_spans * 2 - 1] = right;
			} else if (right > left) {
				spans[n_spans * 2] = left;
				spans[n_spans * 2 + 1] = right;
				n_spans++;
			}
		}
		if (i < n)
			winding += crossings[i].winding;
		start = end;
	}
	return n_spans;
}

// a scan down the area with the edges of the current row; rows between two events are one band when no edge slants
static void rasterize(struct region *dst, struct outline *outline, bool even_odd, bool inverse)
{
	const struct region_rect *area = &outline->area;
	struct edge *edges = outline->edges;
	size_t n_edges = outline->n_edges, next_edge = 0, next_step = 0, n_active = 0;
	if (n_edges)
		qsort(edges, n_edges, sizeof(*edges), compare_edge);
	if (outline->n_steps)
		qsort(outline->steps, outline->n_steps, sizeof(*outline->steps), compare_step);
	size_t *active = malloc((n_edges + 1) * sizeof(*active));
	struct crossing *crossings = malloc((n_edges + 1) * sizeof(*crossings));
	int *spans = malloc((n_edges + 1) * 2 * sizeof(*spans));
	int winding = 0;
	for (int y = area->top, next; y < area->bottom; y = next) {
		for (; next_step < outline->n_steps && outline->steps[next_step].y <= y; next_step++)
			winding += outline->steps[next_step].winding;
		for (; next_edge < n_edges && edges[next_edge].top <= y; next_edge++)
			active[n_active++] = next_edge;
		next = area->bottom;
		if (next_step < outline->n_steps && outline->steps[next_step].y < next)
			next = outline->steps[next_step].y;
		if (next_edge < n_edges && edges[next_edge].top < next)
			next = edges[next_edge].top;
		size_t n = 0;
		for (size_t i = 0; i < n_active; i++) {
			const struct edge *e = &edges[active[i]];
			if (e->bottom <= y)
				continue;
			active[n] = active[i];
			crossings[n++] = (struct crossing){edge_x(e, y), e->winding};
			int constant_to = e->dx ? y + 1 : e->bottom;
			if (constant_to < next)
				next = constant_to;
		}
		n_active = n;
		qsort(crossings, n, sizeof(*crossings), compare_crossing);
		append_band(dst, y, next, spans, row_spans(crossings, n, winding, area, even_odd, inverse, spans));
	}
	free(spans);
	free(crossings);
	free(active);
}

#define FAR 1e30f // beyond any clip, with room for a curve's sums

/* A copy with finite points only: an infinite one is far out, a NaN stays where the last point was. */
static struct gfx_path *finite_path(const struct gfx_path *path)
{
	struct gfx_path *copy = path_new();
	path_add_path(copy, path, NULL);
	for (size_t i = 0; i < copy->n_points; i++) {
		float *v = &copy->points[i];
		if (isnan(*v))
			*v = i >= 2 ? v[-2] : 0;
		*v = fmaxf(-FAR, fminf(FAR, *v));
	}
	return copy;
}

#define SLANT_ROWS (1 << 20)

// *data: whether a slanted edge crosses rows outside [-SLANT_ROWS, SLANT_ROWS)
static void find_far_slant(void *data, float x0, float y0, float x1, float y1)
{
	bool *far = data;
	int top = round_edge(fminf(y0, y1), INT_MIN, INT_MAX), bottom = round_edge(fmaxf(y0, y1), INT_MIN, INT_MAX);
	if (x0 != x1 && top < bottom && (top < -SLANT_ROWS || bottom > SLANT_ROWS))
		*far = true;
}

static struct region_rect area_without_clip(const struct gfx_path *path)
{
	bool far = false;
	path_flatten(path, find_far_slant, &far);
	return far ? (struct region_rect){INT_MIN, -SLANT_ROWS, INT_MAX, SLANT_ROWS} : (struct region_rect){INT_MIN, INT_MIN, INT_MAX, INT_MAX};
}

void region_set_path(struct region *dst, const struct gfx_path *path, const struct region *clip, bool even_odd, bool inverse)
{
	struct region out = {0};
	if (clip || !inverse) {
		struct gfx_path *finite = finite_path(path);
		struct outline outline = {.area = clip ? region_bounds(clip) : area_without_clip(finite)};
		path_flatten(finite, add_edge, &outline);
		path_unref(finite);
		rasterize(&out, &outline, even_odd, inverse);
		free(outline.edges);
		free(outline.steps);
		if (clip)
			region_op(&out, &out, clip, REGION_INTERSECT);
	}
	swap(dst, &out);
	free(out.bands);
	free(out.xs);
}

void region_translate(struct region *region, int dx, int dy)
{
	for (size_t i = 0; i < region->n_bands; i++) {
		region->bands[i].top += dy;
		region->bands[i].bottom += dy;
	}
	for (size_t i = 0; i < region->n_spans * 2; i++)
		region->xs[i] += dx;
}

/* Copyright (C) 2011 The Android Open Source Project: Region.cpp's scale_rgn */
void region_scale(struct region *dst, const struct region *src, float scale)
{
	struct region out = {0}, rect = {0};
	for (size_t i = 0, band = 0; scale > 0 && i < region_rect_count(src); i++) {
		struct region_rect r = region_rect_at(src, i, &band);
		region_set_rect(&rect, roundf(r.left * scale), roundf(r.top * scale), roundf(r.right * scale), roundf(r.bottom * scale));
		region_op(&out, &out, &rect, REGION_UNION);
	}
	swap(dst, &out);
	free(out.bands);
	free(out.xs);
	free(rect.bands);
	free(rect.xs);
}

bool region_is_empty(const struct region *region)
{
	return !region->n_bands;
}

size_t region_rect_count(const struct region *region)
{
	return region->n_spans;
}

struct region_rect region_rect_at(const struct region *region, size_t i, size_t *band)
{
	while (i >= region->bands[*band].first + region->bands[*band].count)
		(*band)++;
	return (struct region_rect){region->xs[i * 2], region->bands[*band].top, region->xs[i * 2 + 1], region->bands[*band].bottom};
}

struct region_rect region_bounds(const struct region *region)
{
	if (region_is_empty(region))
		return (struct region_rect){0};
	struct region_rect bounds = {region->xs[0], region->bands[0].top, region->xs[1], region->bands[region->n_bands - 1].bottom};
	for (size_t i = 0; i < region->n_bands; i++) {
		const struct band *band = &region->bands[i];
		if (region->xs[band->first * 2] < bounds.left)
			bounds.left = region->xs[band->first * 2];
		if (region->xs[(band->first + band->count) * 2 - 1] > bounds.right)
			bounds.right = region->xs[(band->first + band->count) * 2 - 1];
	}
	return bounds;
}

bool region_contains(const struct region *region, int x, int y)
{
	size_t b = 0;
	const struct band *band = band_at(region, &b, y);
	for (size_t i = 0; band && i < band->count; i++) {
		const int *span = &region->xs[(band->first + i) * 2];
		if (x >= span[0] && x < span[1])
			return true;
	}
	return false;
}

static bool rect_op_empty(const struct region *region, int left, int top, int right, int bottom, enum region_op op)
{
	struct region rect = {0}, out = {0};
	region_set_rect(&rect, left, top, right, bottom);
	region_op(&out, &rect, region, op);
	bool empty = region_is_empty(&out);
	free(rect.bands);
	free(rect.xs);
	free(out.bands);
	free(out.xs);
	return empty;
}

bool region_contains_rect(const struct region *region, int left, int top, int right, int bottom)
{
	return right > left && bottom > top && rect_op_empty(region, left, top, right, bottom, REGION_DIFFERENCE);
}

bool region_intersects_rect(const struct region *region, int left, int top, int right, int bottom)
{
	return right > left && bottom > top && !rect_op_empty(region, left, top, right, bottom, REGION_INTERSECT);
}

bool region_equal(const struct region *a, const struct region *b)
{
	if (a->n_bands != b->n_bands || a->n_spans != b->n_spans)
		return false;
	if (!a->n_spans)
		return true;
	for (size_t i = 0; i < a->n_bands; i++)
		if (a->bands[i].top != b->bands[i].top || a->bands[i].bottom != b->bands[i].bottom || a->bands[i].count != b->bands[i].count)
			return false;
	return !memcmp(a->xs, b->xs, a->n_spans * 2 * sizeof(*a->xs));
}
