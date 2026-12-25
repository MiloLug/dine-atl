/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>
#include <stdlib.h>
#include <string.h>

#include "src/api-impl-jni/graphics/AndroidPaint.h"
#include "src/shared/test_hooks.h"

#include "bitmap.h"
#include "canvas.h"

#define WORDS_FORMAT GDK_MEMORY_DEFAULT // premultiplied ARGB in native order

static GdkTexture *texture_of_words(const uint32_t *words, int width, int height)
{
	GBytes *bytes = g_bytes_new(words, (size_t)width * height * 4);
	GdkTexture *texture = gdk_memory_texture_new(width, height, WORDS_FORMAT, bytes, (size_t)width * 4);
	g_bytes_unref(bytes);
	return texture;
}

GdkTexture *gsk_bitmap_texture(struct gfx_bitmap *bitmap)
{
	pthread_mutex_lock(&bitmap->image_lock);
	unsigned generation = atomic_load(&bitmap->generation); // before the copy: a change during it makes another
	if (!bitmap->image || bitmap->image_generation != generation) {
		if (bitmap->image)
			g_object_unref(bitmap->image);
		bitmap->image = texture_of_words(bitmap->words, bitmap->width, bitmap->height);
		bitmap->image_generation = generation;
	}
	GdkTexture *texture = g_object_ref(bitmap->image);
	pthread_mutex_unlock(&bitmap->image_lock);
	return texture;
}

void gfx_bitmap_image_free(void *image)
{
	if (image)
		g_object_unref(image);
}

uint32_t *gfx_image_decode(const void *data, size_t size, int *width, int *height)
{
	GBytes *bytes = g_bytes_new(data, size);
	GdkTexture *texture = gdk_texture_new_from_bytes(bytes, NULL);
	g_bytes_unref(bytes);
	if (!texture)
		return NULL;
	*width = gdk_texture_get_width(texture);
	*height = gdk_texture_get_height(texture);
	uint32_t *words = malloc((size_t)*width * *height * 4);
	if (words)
		gdk_texture_download(texture, (guchar *)words, (size_t)*width * 4);
	g_object_unref(texture);
	return words;
}

void *gfx_image_encode_png(const uint32_t *words, int width, int height, size_t *size)
{
	GdkTexture *texture = texture_of_words(words, width, height);
	GBytes *png = gdk_texture_save_to_png_bytes(texture);
	g_object_unref(texture);
	if (!png)
		return NULL;
	const void *data = g_bytes_get_data(png, size);
	void *copy = malloc(*size);
	if (copy)
		memcpy(copy, data, *size);
	g_bytes_unref(png);
	return copy;
}

/* A BitmapDrawable's paintable: the bitmap, as its pixels are at each draw, scaled to the size asked
 * for. */

G_DECLARE_FINAL_TYPE(BitmapPaintable, bitmap_paintable, BITMAP, PAINTABLE, GObject)

struct _BitmapPaintable {
	GObject parent_instance;
	struct gfx_bitmap *bitmap; // held
	struct gfx_paint *filter; // only its color filter and its bitmap filtering count
};

static void draw_texture(GtkSnapshot *snapshot, const struct gsk_draw *draw, enum gsk_part part)
{
	if (part == GSK_COVERAGE)
		gtk_snapshot_append_color(snapshot, &(GdkRGBA){1, 1, 1, 1}, draw->bounds);
	else
		gsk_append_bitmap_texture(snapshot, draw->paint->filter_bitmap, (GdkTexture *)draw->data, draw->bounds);
}

static void bitmap_paintable_snapshot(GdkPaintable *paintable, GdkSnapshot *snapshot, double width, double height)
{
	const BitmapPaintable *drawable = BITMAP_PAINTABLE(paintable);
	const struct AndroidPaint *filter = (const struct AndroidPaint *)drawable->filter;
	GdkTexture *texture = gsk_bitmap_texture(drawable->bitmap);
	struct gsk_draw draw = {draw_texture, texture, filter, &GRAPHENE_RECT_INIT(0, 0, width, height)};
	gsk_filtered(GTK_SNAPSHOT(snapshot), filter, &draw, GSK_CONTENT);
	g_object_unref(texture);
}

static int bitmap_paintable_get_intrinsic_width(GdkPaintable *paintable)
{
	return BITMAP_PAINTABLE(paintable)->bitmap->width;
}

static int bitmap_paintable_get_intrinsic_height(GdkPaintable *paintable)
{
	return BITMAP_PAINTABLE(paintable)->bitmap->height;
}

static void bitmap_paintable_paintable_init(GdkPaintableInterface *iface)
{
	iface->snapshot = bitmap_paintable_snapshot;
	iface->get_intrinsic_width = bitmap_paintable_get_intrinsic_width;
	iface->get_intrinsic_height = bitmap_paintable_get_intrinsic_height;
}

G_DEFINE_TYPE_WITH_CODE(BitmapPaintable, bitmap_paintable, G_TYPE_OBJECT,
                        G_IMPLEMENT_INTERFACE(GDK_TYPE_PAINTABLE, bitmap_paintable_paintable_init))

static void bitmap_paintable_init(BitmapPaintable *paintable)
{
	paintable->filter = gfx_paint_new();
}

static void bitmap_paintable_finalize(GObject *object)
{
	BitmapPaintable *paintable = BITMAP_PAINTABLE(object);
	gfx_bitmap_unref(paintable->bitmap);
	gfx_paint_free(paintable->filter);
	atl_test_drawable_freed(G_OBJECT_TYPE_NAME(object));
	G_OBJECT_CLASS(bitmap_paintable_parent_class)->finalize(object);
}

static void bitmap_paintable_class_init(BitmapPaintableClass *class)
{
	G_OBJECT_CLASS(class)->finalize = bitmap_paintable_finalize;
}

struct gfx_drawable *gfx_bitmap_drawable_new(struct gfx_bitmap *bitmap)
{
	BitmapPaintable *paintable = g_object_new(bitmap_paintable_get_type(), NULL);
	gfx_bitmap_ref(bitmap);
	paintable->bitmap = bitmap;
	return (struct gfx_drawable *)paintable;
}

struct gfx_paint *gsk_bitmap_drawable_filter(GdkPaintable *paintable)
{
	return BITMAP_IS_PAINTABLE(paintable) ? BITMAP_PAINTABLE(paintable)->filter : NULL;
}

struct gfx_bitmap *gsk_bitmap_drawable_bitmap(GdkPaintable *paintable)
{
	return BITMAP_IS_PAINTABLE(paintable) ? BITMAP_PAINTABLE(paintable)->bitmap : NULL;
}

#ifdef ATL_TEST_HOOKS
extern GThread *main_thread_id; // backends/loop/glib/loop.c

// the kind of renderer that GTK gives a window
static GskRenderer *display_renderer(void)
{
	static GskRenderer *renderer;
	if (!renderer)
		renderer = gsk_renderer_new_for_surface(gdk_surface_new_toplevel(gdk_display_get_default()));
	return renderer;
}

bool gfx_test_render_view(struct gfx_canvas *canvas, struct gfx_bitmap *target, float scale)
{
	if (scale != 1 || g_thread_self() != main_thread_id) {
		gfx_canvas_free(canvas);
		return false;
	}
	GskRenderNode *node = gsk_canvas_free_to_node(canvas);
	GdkTexture *texture = gsk_renderer_render_texture(display_renderer(), node, &GRAPHENE_RECT_INIT(0, 0, target->width, target->height));
	gdk_texture_download(texture, (guchar *)target->words, (size_t)target->width * 4);
	bitmap_changed(target);
	g_object_unref(texture);
	gsk_render_node_unref(node);
	return true;
}
#endif
