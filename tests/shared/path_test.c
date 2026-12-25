/* SPDX-License-Identifier: MIT */
/* Curves as lines, and what a point test and a region fill make of them: an oval of cubics and one of quads. */
#include <math.h>
#include <stdio.h>

#include "src/shared/path.h"
#include "src/shared/region.h"

#define RADIUS 100.0
#define DIAGONAL(radius) (float)((radius) * M_SQRT1_2)

static int failures;

static void check(bool ok, const char *oval, const char *what)
{
	if (!ok)
		failures++;
	printf("%s: %s, %s\n", ok ? "ok" : "FAIL", oval, what);
}

struct outline {
	double area, nearest, farthest;
};

static void add_line(void *data, float x0, float y0, float x1, float y1)
{
	struct outline *outline = data;
	if (x0 == x1 && y0 == y1)
		return;
	outline->area += ((double)x0 * y1 - (double)x1 * y0) / 2;
	outline->nearest = fmin(outline->nearest, hypot(x1, y1));
	outline->farthest = fmax(outline->farthest, hypot(x1, y1));
}

static struct gfx_path *cubic_oval(void)
{
	struct gfx_path *path = path_new();
	float k = RADIUS * 4 / 3 * (M_SQRT2 - 1), r = RADIUS;
	path_move_to(path, r, 0);
	path_cubic_to(path, r, k, k, r, 0, r);
	path_cubic_to(path, -k, r, -r, k, -r, 0);
	path_cubic_to(path, -r, -k, -k, -r, 0, -r);
	path_cubic_to(path, k, -r, r, -k, r, 0);
	path_close(path);
	return path;
}

// turned by half a curve: the diagonal is a curve's middle, not its end
static struct gfx_path *quad_oval(void)
{
	struct gfx_path *path = path_new();
	double control = RADIUS / cos(M_PI / 8);
	path_move_to(path, RADIUS * cos(M_PI / 8), RADIUS * -sin(M_PI / 8));
	for (int i = 0; i < 8; i++) {
		double middle = i * M_PI / 4, end = (i + 0.5) * M_PI / 4;
		path_quad_to(path, control * cos(middle), control * sin(middle), RADIUS * cos(end), RADIUS * sin(end));
	}
	path_close(path);
	return path;
}

static void test(struct gfx_path *path, const char *oval)
{
	struct outline outline = {.nearest = INFINITY};
	path_flatten(path, add_line, &outline);
	check(fabs(fabs(outline.area) / (M_PI * RADIUS * RADIUS) - 1) < 0.01, oval, "its area");
	check(outline.nearest > RADIUS - 0.5 && outline.farthest < RADIUS + 0.5, oval, "every point on the curve");

	check(path_contains(path, false, DIAGONAL(RADIUS - 2), DIAGONAL(RADIUS - 2)), oval, "a point just inside");
	check(!path_contains(path, false, DIAGONAL(RADIUS + 2), DIAGONAL(RADIUS + 2)), oval, "a point just outside");

	struct region *region = region_new(), *clip = region_new();
	region_set_rect(clip, -200, -200, 200, 200);
	region_set_path(region, path, clip, false, false);
	int inside = DIAGONAL(RADIUS - 2), outside = ceilf(DIAGONAL(RADIUS + 2));
	check(region_contains(region, inside, inside), oval, "a pixel just inside the region");
	check(!region_contains(region, outside, outside), oval, "a pixel just outside the region");
	region_free(region);
	region_free(clip);
	path_unref(path);
}

int main(void)
{
	test(cubic_oval(), "cubics");
	test(quad_oval(), "quads");
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
