/* SPDX-License-Identifier: MIT */
#ifndef ANDROID_VIEW_SURFACE_VIEW_H
#define ANDROID_VIEW_SURFACE_VIEW_H

#include <gtk/gtk.h>

/* Shows a SurfaceView's surface. GTK's main thread only, but for the atomic fields and those of a mutex.
 * Its signal "resize" (int width, int height, px) tells each size it gets in a realized window. */
G_DECLARE_FINAL_TYPE(SurfaceViewWidget, surface_view_widget, SURFACE_VIEW, WIDGET, GtkWidget)

struct _SurfaceViewWidget {
	GtkWidget parent_instance;
	GdkTexture *texture;
	gboolean needs_flip;
	/* called once, when the widget is next drawn; whoever sets it clears it before the data goes */
	void (*frame_callback)(SurfaceViewWidget *surface_view_widget);
	gpointer frame_callback_data;
	gint translucent; // atomic; the holder's format has alpha. Without it a surface hides what is behind
	GtkWidget *offload;
	GtkWidget *picture;
	GMutex canvas_mutex; // the canvas's pictures: what follows
	GCond canvas_taken;
	GdkPaintable *posted; // waits until the one before is drawn
	gboolean in_flight; // a picture is shown and not drawn yet
	gboolean show_scheduled;
	gboolean canvas_active; // else nobody waits
};

/* Takes over the reference to the texture and stretches it over the widget; needs_flip: its first row
 * is the bottom one. */
void surface_view_widget_set_texture(SurfaceViewWidget *surface_view_widget, GdkTexture *texture, gboolean needs_flip);

#endif
