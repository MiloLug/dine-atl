/* SPDX-License-Identifier: MIT */
#include "gtk_util.h"

extern int snapshot_in_progress; // WrapperWidget.c

static gboolean allocate_in_tick(GtkWidget *widget, GdkFrameClock *clock, gpointer data)
{
	gtk_widget_queue_allocate(widget);
	return G_SOURCE_REMOVE;
}

static gboolean resize_in_tick(GtkWidget *widget, GdkFrameClock *clock, gpointer data)
{
	gtk_widget_queue_resize(widget);
	return G_SOURCE_REMOVE;
}

void atl_safe_gtk_widget_queue_allocate(GtkWidget *widget)
{
	if (snapshot_in_progress)
		gtk_widget_add_tick_callback(widget, allocate_in_tick, NULL, NULL);
	else
		gtk_widget_queue_allocate(widget);
}

void atl_safe_gtk_widget_queue_resize(GtkWidget *widget)
{
	if (snapshot_in_progress)
		gtk_widget_add_tick_callback(widget, resize_in_tick, NULL, NULL);
	else
		gtk_widget_queue_resize(widget);
}

/* Allocating the window at the size it has is GTK's own layout pass: each widget with a
 * request pending is allocated again, and nothing happens without one. */
void atl_ensure_widget_snapshotability(GtkWidget *widget)
{
	GtkNative *native = gtk_widget_get_native(widget);
	if (!snapshot_in_progress || !native)
		return;
	GtkWidget *top = GTK_WIDGET(native);
	GtkAllocation allocation;
#pragma GCC diagnostic push
#pragma GCC diagnostic ignored "-Wdeprecated-declarations"
	gtk_widget_get_allocation(top, &allocation); // with the CSS box, which the width and height leave out
#pragma GCC diagnostic pop
	gtk_widget_allocate(top, allocation.width, allocation.height, -1, NULL);
}

void atl_safe_gtk_widget_set_visible(GtkWidget *widget, gboolean visible)
{
	bool changes = gtk_widget_get_visible(widget) != !!visible;
	gtk_widget_set_visible(widget, visible);
	GtkWidget *parent = gtk_widget_get_parent(widget);
	if (!snapshot_in_progress || !changes || !parent)
		return;
	atl_ensure_widget_snapshotability(parent);
}

void atl_allocated_size(int *width, int *height, int real_width, int real_height)
{
	if (*width > 0 || *height > 0)
		return;
	*width = real_width;
	*height = real_height;
}
