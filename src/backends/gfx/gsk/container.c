/* SPDX-License-Identifier: MIT */
#include <gdk/gdk.h>

#include "src/shared/test_hooks.h"
#include "src/slots/gfx.h"

/* A DrawableContainer's paintable: the selected child, or nothing. */

G_DECLARE_FINAL_TYPE(ContainerPaintable, container_paintable, CONTAINER, PAINTABLE, GObject)

struct _ContainerPaintable {
	GObject parent_instance;
	GdkPaintable *child; // held
};

static void container_paintable_snapshot(GdkPaintable *paintable, GdkSnapshot *snapshot, double width, double height)
{
	GdkPaintable *child = CONTAINER_PAINTABLE(paintable)->child;
	if (child)
		gdk_paintable_snapshot(child, snapshot, width, height);
}

static int container_paintable_get_intrinsic_width(GdkPaintable *paintable)
{
	GdkPaintable *child = CONTAINER_PAINTABLE(paintable)->child;
	return child ? gdk_paintable_get_intrinsic_width(child) : 0;
}

static int container_paintable_get_intrinsic_height(GdkPaintable *paintable)
{
	GdkPaintable *child = CONTAINER_PAINTABLE(paintable)->child;
	return child ? gdk_paintable_get_intrinsic_height(child) : 0;
}

static double container_paintable_get_intrinsic_aspect_ratio(GdkPaintable *paintable)
{
	GdkPaintable *child = CONTAINER_PAINTABLE(paintable)->child;
	return child ? gdk_paintable_get_intrinsic_aspect_ratio(child) : 0;
}

static void container_paintable_paintable_init(GdkPaintableInterface *iface)
{
	iface->snapshot = container_paintable_snapshot;
	iface->get_intrinsic_width = container_paintable_get_intrinsic_width;
	iface->get_intrinsic_height = container_paintable_get_intrinsic_height;
	iface->get_intrinsic_aspect_ratio = container_paintable_get_intrinsic_aspect_ratio;
}

G_DEFINE_TYPE_WITH_CODE(ContainerPaintable, container_paintable, G_TYPE_OBJECT,
                        G_IMPLEMENT_INTERFACE(GDK_TYPE_PAINTABLE, container_paintable_paintable_init))

static void container_paintable_init(ContainerPaintable *container) {}

static void set_child(ContainerPaintable *container, GdkPaintable *child)
{
	GdkPaintable *old = container->child;
	container->child = child ? g_object_ref(child) : NULL;
	if (child) {
		g_signal_connect_swapped(child, "invalidate-contents", G_CALLBACK(gdk_paintable_invalidate_contents), container);
		g_signal_connect_swapped(child, "invalidate-size", G_CALLBACK(gdk_paintable_invalidate_size), container);
	}
	if (old) {
		g_signal_handlers_disconnect_by_data(old, container);
		g_object_unref(old);
	}
}

static void container_paintable_dispose(GObject *object)
{
	set_child(CONTAINER_PAINTABLE(object), NULL);
	G_OBJECT_CLASS(container_paintable_parent_class)->dispose(object);
}

static void container_paintable_finalize(GObject *object)
{
	atl_test_drawable_freed(G_OBJECT_TYPE_NAME(object));
	G_OBJECT_CLASS(container_paintable_parent_class)->finalize(object);
}

static void container_paintable_class_init(ContainerPaintableClass *class)
{
	G_OBJECT_CLASS(class)->dispose = container_paintable_dispose;
	G_OBJECT_CLASS(class)->finalize = container_paintable_finalize;
}

struct gfx_drawable *gfx_container_new(void)
{
	return g_object_new(container_paintable_get_type(), NULL);
}

void gfx_container_select(struct gfx_drawable *container, struct gfx_drawable *child)
{
	ContainerPaintable *paintable = CONTAINER_PAINTABLE(container);
	if ((GdkPaintable *)child == paintable->child)
		return;
	set_child(paintable, (GdkPaintable *)child);
	gdk_paintable_invalidate_size(GDK_PAINTABLE(paintable));
	gdk_paintable_invalidate_contents(GDK_PAINTABLE(paintable));
}
