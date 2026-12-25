/* SPDX-License-Identifier: MIT */
#ifndef ANDROID_LAYOUT_H
#define ANDROID_LAYOUT_H

#include <gtk/gtk.h>

/* The layout manager that lets Java measure and lay out a view. GTK's main thread only. */

// View.MeasureSpec: the mode in the top two bits, the size in px below
#define MEASURE_SPEC_UNSPECIFIED (0 << 30)
#define MEASURE_SPEC_EXACTLY     (1 << 30)
#define MEASURE_SPEC_AT_MOST     (-1 - 0x7fffffff)
#define MEASURE_SPEC_MASK        (MEASURE_SPEC_EXACTLY | MEASURE_SPEC_AT_MOST)

// ViewGroup.LayoutParams
#define MATCH_PARENT (-1)
#define WRAP_CONTENT (-2)

struct atl_ref;

/* ATL_IS_ANDROID_LAYOUT tells a widget Java lays out from one GTK does; it takes NULL too. */
G_DECLARE_FINAL_TYPE(AndroidLayout, android_layout, ATL, ANDROID_LAYOUT, GtkLayoutManager)

struct _AndroidLayout {
	GtkLayoutManager parent_instance;
	struct atl_ref *view;         // weak, owned
	int width, height;            // px, MATCH_PARENT or WRAP_CONTENT
	int real_width, real_height;  // px, from Java's last layout: the size when GTK allocates 0x0
	gboolean needs_allocation;    // the next allocate lays out through Java, also at the same size
};

/* Takes over view_ref; returns a full reference. */
GtkLayoutManager *android_layout_new(struct atl_ref *view_ref);
/* Queues nothing. */
void android_layout_set_params(AndroidLayout *layout, int width, int height);
/* Queues nothing; ignores a widget Java doesn't lay out. */
void widget_set_needs_allocation(GtkWidget *widget);

#endif
