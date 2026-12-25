/* SPDX-License-Identifier: MIT */
#ifndef ANDROID_VIEW_SURFACE_VIEW_H
#define ANDROID_VIEW_SURFACE_VIEW_H

#include <gtk/gtk.h>

/* Shows a SurfaceView's surface. GTK's main thread only, but for the atomic fields and those of a mutex.
 * Its signal "resize" (int width, int height, px) tells each size it gets in a realized window. */
G_DECLARE_FINAL_TYPE(SurfaceViewWidget, surface_view_widget, SURFACE_VIEW, WIDGET, GtkWidget)

struct _SurfaceViewWidget {
	GtkWidget parent_instance;

	GtkWidget *offload; // the child, a GtkGraphicsOffload
	GtkWidget *picture; // in offload

	GdkTexture *texture;  // held: surface_view_widget_set_texture's last, NULL after a canvas picture
	gboolean needs_flip;  // the texture's first row is the bottom one
	gint translucent;     // atomic: the holder's format has alpha, else the surface hides what is behind it

	// called once at the next draw; whoever sets it clears it before its data goes
	void (*frame_callback)(SurfaceViewWidget *surface_view_widget);
	gpointer frame_callback_data;

	// the canvas's pictures
	GMutex canvas_mutex;     // guards the fields below
	GCond canvas_taken;      // a posted picture was taken
	gboolean canvas_active;  // a producer may wait only while it is set
	GdkPaintable *posted;    // held: waits until the one before is drawn
	gboolean show_scheduled; // an idle call will show it
	gboolean in_flight;      // a picture is shown and not drawn yet
};

/* Takes over the reference to the texture and stretches it over the widget; needs_flip: its first row
 * is the bottom one. */
void surface_view_widget_set_texture(SurfaceViewWidget *surface_view_widget, GdkTexture *texture, gboolean needs_flip);

#endif
