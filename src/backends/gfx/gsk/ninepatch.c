/* SPDX-License-Identifier: MIT */
#include "src/shared/ninepatch.h"

#include <gtk/gtk.h>
#include <math.h>
#include <stdlib.h>
#include <string.h>

#include "src/api-impl-jni/graphics/AndroidPaint.h"
#include "src/shared/bitmap.h"
#include "src/shared/test_hooks.h"

#include "canvas.h"

// GSK uploads a texture once per object, so each slice keeps its own.
struct part {
	struct gfx_rect src;
	GdkTexture *texture;
};

struct _NinePatchPaintable {
	GObject parent_instance;
	struct gfx_bitmap *bitmap; // held
	struct gfx_ninepatch *ninepatch;
	struct gfx_paint *filter; // carries only the color filter
	GMutex lock; // of what follows: a canvas draws on any thread
	struct part *parts; // one per slice drawn so far
	size_t n_parts;
	unsigned generation; // the bitmap's when its parts were copied
};
G_DECLARE_FINAL_TYPE(NinePatchPaintable, nine_patch_paintable, NINE_PATCH, PAINTABLE, GObject)

struct slices {
	NinePatchPaintable *paintable;
	struct ninepatch_slice *slice;
	size_t n;
};

// Only src's texels: a filtered sample of the whole bitmap would mix in the slice's neighbours.
static GdkTexture *copy_slice(const struct gfx_bitmap *bitmap, const struct gfx_rect *src)
{
	int width = src->right - src->left, height = src->bottom - src->top;
	const uint32_t *words = bitmap->words + (size_t)src->top * bitmap->width + (size_t)src->left;
	size_t stride = (size_t)width * 4;
	uint8_t *rows = g_malloc_n(height, stride);
	for (int y = 0; y < height; y++)
		memcpy(rows + y * stride, words + (size_t)y * bitmap->width, stride);
	GBytes *bytes = g_bytes_new_take(rows, stride * height);
	GdkTexture *texture = gdk_memory_texture_new(width, height, GDK_MEMORY_B8G8R8A8_PREMULTIPLIED, bytes, stride);
	g_bytes_unref(bytes);
	return texture;
}

static void drop_parts(NinePatchPaintable *self)
{
	for (size_t i = 0; i < self->n_parts; i++)
		g_object_unref(self->parts[i].texture);
	self->n_parts = 0;
}

static GdkTexture *slice_texture(NinePatchPaintable *self, const struct gfx_rect *src)
{
	g_mutex_lock(&self->lock);
	unsigned generation = atomic_load(&self->bitmap->generation); // before the copy: a change during it makes another
	if (generation != self->generation) {
		drop_parts(self);
		self->generation = generation;
	}
	size_t i = 0;
	while (i < self->n_parts && (self->parts[i].src.left != src->left || self->parts[i].src.top != src->top || self->parts[i].src.right != src->right || self->parts[i].src.bottom != src->bottom))
		i++;
	if (i == self->n_parts) {
		self->parts = g_renew(struct part, self->parts, i + 1);
		self->parts[self->n_parts++] = (struct part){*src, copy_slice(self->bitmap, src)};
	}
	GdkTexture *texture = g_object_ref(self->parts[i].texture);
	g_mutex_unlock(&self->lock);
	return texture;
}

static GdkRGBA rgba(uint32_t argb)
{
	return (GdkRGBA){(argb >> 16 & 0xff) / 255.f, (argb >> 8 & 0xff) / 255.f, (argb & 0xff) / 255.f, (argb >> 24) / 255.f};
}

static void draw_slices(GtkSnapshot *snapshot, const struct gsk_draw *draw, enum gsk_part part)
{
	const struct slices *slices = draw->data;
	for (size_t i = 0; i < slices->n; i++) {
		const struct ninepatch_slice *slice = &slices->slice[i];
		// on whole pixels, or antialiased edges would show a seam between two slices
		float left = roundf(slice->dst.left), top = roundf(slice->dst.top);
		float width = roundf(slice->dst.right) - left, height = roundf(slice->dst.bottom) - top;
		if (width <= 0 || height <= 0)
			continue;
		graphene_rect_t bounds = GRAPHENE_RECT_INIT(left, top, width, height);
		if (part == GSK_COVERAGE) {
			gtk_snapshot_append_color(snapshot, &(GdkRGBA){1, 1, 1, 1}, &bounds);
		} else if (slice->color != NINEPATCH_NO_COLOR) {
			GdkRGBA color = rgba(slice->color);
			gtk_snapshot_append_color(snapshot, &color, &bounds);
		} else {
			GdkTexture *texture = slice_texture(slices->paintable, &slice->src);
			gsk_append_bitmap_texture(snapshot, true, texture, &bounds);
			g_object_unref(texture);
		}
	}
}

static void nine_patch_paintable_snapshot(GdkPaintable *paintable, GdkSnapshot *snapshot, double width, double height)
{
	NinePatchPaintable *self = NINE_PATCH_PAINTABLE(paintable);
	const struct AndroidPaint *filter = (const struct AndroidPaint *)self->filter;
	struct slices slices = {.paintable = self};
	slices.n = ninepatch_slices(self->ninepatch, self->bitmap->width, self->bitmap->height, width, height, &slices.slice);
	if (slices.n)
		gsk_filtered(GTK_SNAPSHOT(snapshot), filter, &(struct gsk_draw){draw_slices, &slices, filter, &GRAPHENE_RECT_INIT(0, 0, width, height)}, GSK_CONTENT);
	free(slices.slice);
}

static void nine_patch_paintable_paintable_init(GdkPaintableInterface *iface)
{
	iface->snapshot = nine_patch_paintable_snapshot;
}

G_DEFINE_TYPE_WITH_CODE(NinePatchPaintable, nine_patch_paintable, G_TYPE_OBJECT,
                        G_IMPLEMENT_INTERFACE(GDK_TYPE_PAINTABLE, nine_patch_paintable_paintable_init))

static void nine_patch_paintable_finalize(GObject *object)
{
	NinePatchPaintable *self = NINE_PATCH_PAINTABLE(object);
	drop_parts(self);
	g_free(self->parts);
	g_mutex_clear(&self->lock);
	gfx_bitmap_unref(self->bitmap);
	ninepatch_free(self->ninepatch);
	gfx_paint_free(self->filter);
	atl_test_drawable_freed(G_OBJECT_TYPE_NAME(object));
	G_OBJECT_CLASS(nine_patch_paintable_parent_class)->finalize(object);
}

static void nine_patch_paintable_class_init(NinePatchPaintableClass *class)
{
	G_OBJECT_CLASS(class)->finalize = nine_patch_paintable_finalize;
}

static void nine_patch_paintable_init(NinePatchPaintable *self)
{
	self->filter = gfx_paint_new();
	g_mutex_init(&self->lock);
}

struct gfx_drawable *gfx_ninepatch_drawable_new(struct gfx_bitmap *bitmap, struct gfx_ninepatch *ninepatch)
{
	NinePatchPaintable *self = g_object_new(nine_patch_paintable_get_type(), NULL);
	gfx_bitmap_ref(bitmap);
	self->bitmap = bitmap;
	self->ninepatch = ninepatch;
	return (struct gfx_drawable *)self;
}

void gfx_drawable_set_filter_bitmap(struct gfx_drawable *drawable, bool filter)
{
	struct gfx_paint *paint = gsk_bitmap_drawable_filter(GDK_PAINTABLE(drawable));
	if (paint)
		gfx_paint_set_filter_bitmap(paint, filter);
}

void gfx_drawable_set_color_filter(struct gfx_drawable *drawable, const struct gfx_color_filter *filter)
{
	GdkPaintable *paintable = GDK_PAINTABLE(drawable);
	struct gfx_paint *paint = NINE_PATCH_IS_PAINTABLE(paintable) ? NINE_PATCH_PAINTABLE(paintable)->filter
	                                                             : gsk_bitmap_drawable_filter(paintable);
	if (paint)
		gfx_paint_set_color_filter(paint, filter ? filter : &GFX_NO_COLOR_FILTER);
}
