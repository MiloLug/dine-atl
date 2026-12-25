/* SPDX-License-Identifier: MIT */
/* A nine-patch's slice textures: GSK uploads each object once, so a redraw at any size must give it
 * the same ones until the bitmap's pixels change. */

#include <gtk/gtk.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "src/api-impl-jni/graphics/AndroidPaint.h"
#include "src/backends/gfx/gsk/canvas.h"
#include "src/shared/bitmap.h"
#include "src/shared/ninepatch.h"

static GdkTexture *drawn[2]; // held, so that a new texture can't take an old one's address
static int n_drawn, failures;

void gsk_append_bitmap_texture(GtkSnapshot *snapshot, bool filter_bitmap, GdkTexture *texture, const graphene_rect_t *bounds)
{
	if (n_drawn < 2)
		drawn[n_drawn] = g_object_ref(texture);
	n_drawn++;
}

void gsk_filtered(GtkSnapshot *snapshot, const struct AndroidPaint *filter, const struct gsk_draw *draw, enum gsk_part part)
{
	draw->fn(snapshot, draw, part);
}

struct gfx_paint *gsk_bitmap_drawable_filter(GdkPaintable *paintable) { return NULL; }
struct gfx_paint *gfx_paint_new(void) { return NULL; }
void gfx_paint_free(struct gfx_paint *paint) {}
void gfx_paint_set_filter_bitmap(struct gfx_paint *paint, bool filter) {}
void gfx_paint_set_color_filter(struct gfx_paint *paint, const struct gfx_color_filter *filter) {}
void gfx_bitmap_ref(struct gfx_bitmap *bitmap) {}
void gfx_bitmap_unref(struct gfx_bitmap *bitmap) {}
void atl_test_drawable_freed(const char *kind) {}

static void check(bool ok, const char *what)
{
	if (ok)
		return;
	failures++;
	fprintf(stderr, "FAIL: %s\n", what);
}

static void draw(struct gfx_drawable *drawable, double width, GdkTexture *out[2])
{
	n_drawn = 0;
	GtkSnapshot *snapshot = gtk_snapshot_new();
	gdk_paintable_snapshot(GDK_PAINTABLE(drawable), GDK_SNAPSHOT(snapshot), width, 2);
	g_object_unref(snapshot);
	check(n_drawn == 2, "two slices");
	memcpy(out, drawn, sizeof(drawn));
}

static bool shows(GdkTexture *texture, uint32_t upper, uint32_t lower)
{
	uint32_t pixels[2];
	if (gdk_texture_get_width(texture) != 1 || gdk_texture_get_height(texture) != 2)
		return false;
	gdk_texture_download(texture, (guchar *)pixels, 4);
	return pixels[0] == upper && pixels[1] == lower;
}

int main(void)
{
	uint32_t words[] = {0xffff0000, 0xff0000ff, 0xffffffff, 0xff000000}; // a fixed column, a stretched one
	struct gfx_bitmap bitmap = {.width = 2, .height = 2, .words = words, .generation = 1};
	struct gfx_ninepatch *ninepatch = calloc(1, sizeof(*ninepatch));
	ninepatch->n_x_divs = 2;
	ninepatch->x_divs = calloc(3, sizeof(*ninepatch->x_divs)); // one spare each, as ninepatch_parse leaves
	ninepatch->y_divs = calloc(1, sizeof(*ninepatch->y_divs));
	ninepatch->x_divs[0] = 1;
	ninepatch->x_divs[1] = 2;
	struct gfx_drawable *drawable = gfx_ninepatch_drawable_new(&bitmap, ninepatch);

	GdkTexture *first[2], *wider[2], *changed[2];
	draw(drawable, 10, first);
	draw(drawable, 20, wider);
	check(first[0] == wider[0] && first[1] == wider[1], "another size makes no new textures");
	check(shows(first[0], words[0], words[2]) && shows(first[1], words[1], words[3]), "each slice has its own texels");

	words[1] = 0xff00ff00;
	bitmap.generation++;
	draw(drawable, 20, changed);
	check(changed[1] != first[1] && shows(changed[1], words[1], words[3]), "changed pixels show");
	g_object_unref(drawable);
	return failures != 0;
}
