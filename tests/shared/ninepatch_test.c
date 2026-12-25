/* SPDX-License-Identifier: MIT */
#include <math.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>

#include "src/shared/ninepatch.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (ok)
		return;
	failures++;
	printf("FAIL: %s\n", what);
}

#define N NINEPATCH_NO_COLOR
#define DIVS(...) (int32_t[]){__VA_ARGS__}, sizeof((int32_t[]){__VA_ARGS__}) / sizeof(int32_t)
#define COLORS(...) (uint32_t[]){__VA_ARGS__}, sizeof((uint32_t[]){__VA_ARGS__}) / sizeof(uint32_t)

static size_t slices_of(int32_t *x_divs, int n_x, int32_t *y_divs, int n_y, uint32_t *colors, int n_colors, int width, int height,
                        float dst_width, float dst_height, struct ninepatch_slice **slices)
{
	struct gfx_ninepatch ninepatch = {n_x, n_y, n_colors, x_divs, y_divs, colors};
	return ninepatch_slices(&ninepatch, width, height, dst_width, dst_height, slices);
}

static bool rect_is(struct gfx_rect r, float left, float top, float right, float bottom)
{
	return fabsf(r.left - left) < 1e-4f && fabsf(r.top - top) < 1e-4f && fabsf(r.right - right) < 1e-4f && fabsf(r.bottom - bottom) < 1e-4f;
}

int main(void)
{
	struct ninepatch_slice *s;
	size_t n = slices_of(DIVS(2, 4, 5, 9), DIVS(1, 2), COLORS(N, 0xff000001, N), 10, 3, 30, 5, &s);
	check(n == 15 && s[1].color == 0xff000001 && s[14].color == N, "a section past the colors draws the bitmap");
	check(n == 15 && rect_is(s[0].dst, 0, 0, 2, 1) && rect_is(s[1].dst, 2, 0, 2 + 26 / 3.f, 1) && rect_is(s[3].dst, 3 + 26 / 3.f, 0, 29, 1)
	              && rect_is(s[14].dst, 29, 4, 30, 5),
	      "stretched sections share the room by their size");
	check(n == 15 && s[0].dst.right == s[1].dst.left && s[1].dst.right == s[2].dst.left && s[0].dst.bottom == s[5].dst.top, "neighbours share an edge");
	free(s);

	n = slices_of(DIVS(0, 2), DIVS(0, 1), COLORS(0xff000001, NINEPATCH_TRANSPARENT, 0xff000003, 0xff000004), 4, 2, 10, 4, &s);
	check(n == 3 && s[0].color == 0xff000001 && s[1].color == 0xff000003 && s[2].color == 0xff000004,
	      "an empty section has no color, a transparent one no slice");
	check(n == 3 && rect_is(s[0].dst, 0, 0, 8, 3) && rect_is(s[2].dst, 8, 3, 10, 4) && rect_is(s[2].src, 2, 1, 4, 2), "a first section that stretches");
	free(s);

	n = slices_of(NULL, 0, DIVS(1, 2), NULL, 0, 4, 3, 10, 6, &s);
	check(n == 3 && rect_is(s[0].dst, 0, 0, 10, 1) && rect_is(s[0].src, 0, 0, 4, 1), "nothing to stretch: the axis scales");
	free(s);

	n = slices_of(DIVS(3, 9), NULL, 0, COLORS(N, 0xff000001, 0xff000002), 10, 1, 2, 1, &s);
	check(n == 2 && rect_is(s[0].dst, 0, 0, 1.5f, 1) && rect_is(s[1].dst, 1.5f, 0, 2, 1) && s[1].color == 0xff000002,
	      "too little room: the fixed sections shrink alike, the stretched one goes");
	free(s);

	n = slices_of(DIVS(-5, 8, 3, INT32_MAX, INT32_MIN), DIVS(INT32_MAX, INT32_MIN), NULL, 0, 10, 2, 20, 4, &s);
	bool inside = n > 0;
	for (size_t i = 0; i < n; i++) {
		struct gfx_rect a = s[i].src, b = s[i].dst;
		inside = inside && a.left >= 0 && a.top >= 0 && a.right <= 10 && a.bottom <= 2 && a.left < a.right && a.top < a.bottom
		         && b.left >= 0 && b.top >= 0 && b.right <= 20 && b.bottom <= 4 && b.left < b.right && b.top < b.bottom;
	}
	check(inside, "divs out of order or outside stay in the bitmap");
	free(s);

	check(slices_of(DIVS(1, 2), NULL, 0, NULL, 0, 4, 4, 0, 4, &s) == 0, "no room at all");
	free(s);
	return failures != 0;
}
