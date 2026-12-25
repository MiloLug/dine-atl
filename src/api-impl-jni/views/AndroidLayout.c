/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>

#include "src/api-impl-jni/gtk_util.h"
#include "src/shared/upcall.h"

#include "AndroidLayout.h"

/* The layout manager of a ui_view_new node (gtk/view.c): Java measures and lays the view out, and
 * each child wrapper goes where ui_view_layout put it, under its "atl-position" data. */

extern int snapshot_in_progress;

typedef struct {
	int width, height; // the size Java was last laid out at
} AndroidLayoutPrivate;

G_DEFINE_TYPE_WITH_PRIVATE(AndroidLayout, android_layout, GTK_TYPE_LAYOUT_MANAGER)

static bool in_java_parent(GtkWidget *node)
{
	GtkWidget *wrapper = gtk_widget_get_parent(node);
	GtkWidget *parent = wrapper ? gtk_widget_get_parent(wrapper) : NULL;
	return parent && ATL_IS_ANDROID_LAYOUT(gtk_widget_get_layout_manager(parent));
}

// Android measures the width first
static GtkSizeRequestMode android_layout_get_request_mode(GtkLayoutManager *manager, GtkWidget *widget)
{
	return GTK_SIZE_REQUEST_HEIGHT_FOR_WIDTH;
}

static void android_layout_measure(GtkLayoutManager *manager, GtkWidget *widget, GtkOrientation orientation, int for_size,
                                   int *minimum, int *natural, int *minimum_baseline, int *natural_baseline)
{
	AndroidLayout *layout = ATL_ANDROID_LAYOUT(manager);
	bool vertical = orientation == GTK_ORIENTATION_VERTICAL;
	if (snapshot_in_progress) {
		*minimum = *natural = vertical ? layout->real_height : layout->real_width;
		return;
	}
	// its Java parent has measured it already
	if (in_java_parent(widget)) {
		*minimum = *natural = atl_upcall_view_get_measured(layout->view, vertical);
		return;
	}
	int width_spec, height_spec;
	atl_upcall_view_get_old_specs(layout->view, &width_spec, &height_spec);
	if (width_spec == -1) // not measured yet
		width_spec = MEASURE_SPEC_UNSPECIFIED;
	if (height_spec == -1)
		height_spec = MEASURE_SPEC_UNSPECIFIED;
	// GTK's size for the other side, given as a parent would for the view's layout params
	if (for_size >= 0) {
		int param = vertical ? layout->width : layout->height;
		int spec = (param == WRAP_CONTENT ? MEASURE_SPEC_AT_MOST : MEASURE_SPEC_EXACTLY) | for_size;
		if (vertical)
			width_spec = spec;
		else
			height_spec = spec;
	}
	atl_upcall_view_measure(layout->view, width_spec, height_spec);
	*natural = atl_upcall_view_get_measured(layout->view, vertical);
	// below the last size, so that a window can shrink
	int least = atl_upcall_view_get_suggested_min(layout->view, vertical);
	*minimum = least < *natural ? least : *natural;
}

// 0x0 is a move only (WrapperWidget.c): the size is the one Java laid out
static void android_layout_allocate(GtkLayoutManager *manager, GtkWidget *widget, int width, int height, int baseline)
{
	AndroidLayout *layout = ATL_ANDROID_LAYOUT(manager);
	AndroidLayoutPrivate *laid = android_layout_get_instance_private(layout);
	if (!width && !height) {
		width = layout->real_width;
		height = layout->real_height;
	}
	if (layout->needs_allocation || width != laid->width || height != laid->height) {
		if (snapshot_in_progress) {
			atl_safe_gtk_widget_queue_allocate(widget);
		} else {
			// cleared first: a requestLayout from inside the layout asks for the next one
			layout->needs_allocation = FALSE;
			laid->width = width;
			laid->height = height;
			atl_upcall_view_layout(layout->view, width, height);
		}
	}
	// each child wrapper takes the size Java gave it from its real_width and real_height
	for (GtkWidget *child = gtk_widget_get_first_child(widget); child; child = gtk_widget_get_next_sibling(child)) {
		if (!gtk_widget_should_layout(child))
			continue;
		gtk_widget_measure(child, GTK_ORIENTATION_HORIZONTAL, -1, NULL, NULL, NULL, NULL);
		gtk_widget_measure(child, GTK_ORIENTATION_VERTICAL, -1, NULL, NULL, NULL, NULL);
		const graphene_point_t *position = g_object_get_data(G_OBJECT(child), "atl-position");
		gtk_widget_allocate(child, 0, 0, -1, position ? gsk_transform_translate(NULL, position) : NULL);
	}
}

static void android_layout_dispose(GObject *object)
{
	AndroidLayout *layout = ATL_ANDROID_LAYOUT(object);
	if (layout->view) {
		atl_ref_free(layout->view);
		layout->view = NULL;
	}
	G_OBJECT_CLASS(android_layout_parent_class)->dispose(object);
}

static void android_layout_class_init(AndroidLayoutClass *class)
{
	GtkLayoutManagerClass *manager_class = GTK_LAYOUT_MANAGER_CLASS(class);
	manager_class->get_request_mode = android_layout_get_request_mode;
	manager_class->measure = android_layout_measure;
	manager_class->allocate = android_layout_allocate;
	G_OBJECT_CLASS(class)->dispose = android_layout_dispose;
}

static void android_layout_init(AndroidLayout *layout) {}

// takes over view_ref
GtkLayoutManager *android_layout_new(struct atl_ref *view_ref)
{
	AndroidLayout *layout = g_object_new(android_layout_get_type(), NULL);
	layout->view = view_ref;
	return GTK_LAYOUT_MANAGER(layout);
}

void android_layout_set_params(AndroidLayout *layout, int width, int height)
{
	layout->width = width;
	layout->height = height;
}

// the next allocate lays the view out through Java; nothing for a widget no AndroidLayout lays out
void widget_set_needs_allocation(GtkWidget *widget)
{
	GtkLayoutManager *manager = gtk_widget_get_layout_manager(widget);
	if (ATL_IS_ANDROID_LAYOUT(manager))
		ATL_ANDROID_LAYOUT(manager)->needs_allocation = TRUE;
}
