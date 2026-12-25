/* SPDX-License-Identifier: MIT */
#ifndef API_IMPL_GTK_UTIL_H
#define API_IMPL_GTK_UTIL_H

#include <gtk/gtk.h>

#include "util.h"

/* Java's onDraw runs inside GTK's snapshot, where a layout request would drop the widgets it reaches
 * from the frame. With no snapshot running, the atl_safe_* calls are GTK's own. */

/* During a snapshot: lays out what waits in the widget's window, so that GTK draws the widget in this
 * frame. */
void atl_ensure_widget_snapshotability(GtkWidget *widget);
/* At once in both cases; during a snapshot, the ancestors still draw in this frame. */
void atl_safe_gtk_widget_set_visible(GtkWidget *widget, gboolean visible);
/* During a snapshot, the request is made in the next frame, before its layout. */
void atl_safe_gtk_widget_queue_allocate(GtkWidget *widget);
void atl_safe_gtk_widget_queue_resize(GtkWidget *widget);

/* For an allocate: 0x0, which our own parents give, becomes the size Java laid the widget out at. */
void atl_allocated_size(int *width, int *height, int real_width, int real_height);

#endif
