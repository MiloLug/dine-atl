/* SPDX-License-Identifier: MIT */
#ifndef WRAPPER_WIDGET_H
#define WRAPPER_WIDGET_H

#include <gtk/gtk.h>
#include <jni.h>

#include "src/slots/ui.h"

/* The outer GTK widget of a view: a view's handle in Java is the child. No function takes a NULL
 * wrapper. */

G_DECLARE_FINAL_TYPE(WrapperWidget, wrapper_widget, WRAPPER, WIDGET, GtkWidget)

struct _WrapperWidget {
	GtkWidget parent_instance;
	GtkWidget *child;
	GtkWidget *background;       // a GtkPicture, or NULL
	jobject jobj;                // weak: it may name a collected view
	int real_width, real_height; // px as Java laid the view out (view.c), 0 before
	gboolean hover_exit_pending; // these three are android_view_View.c's
	int hover_x, hover_y;

	// WrapperWidget.c's own
	bool draws, scrolls;
	int layout_width, layout_height;       // ViewGroup.LayoutParams
	int allocated_width, allocated_height; // px the content was last placed for
	int scroll_x, scroll_y;                // px the content was last shifted by
	guint scroll_tick, draw_tick;
	bool reports_frames;
	GdkFrameClock *frame_clock; // while mapped with reports_frames
};

GtkWidget *wrapper_widget_new(void);
/* Once, before either of the next two. */
void wrapper_widget_set_child(WrapperWidget *parent, GtkWidget *child);
void wrapper_widget_set_jobject(WrapperWidget *wrapper, JNIEnv *env, jobject jobj);
/* Takes over view_ref, a weak global reference. */
void wrapper_widget_setup(WrapperWidget *wrapper, struct atl_ref *view_ref, const struct ui_view_traits *traits);
void wrapper_widget_queue_draw(WrapperWidget *wrapper);
/* px; -1 and -2 leave the axis to the content. */
void wrapper_widget_set_layout_params(WrapperWidget *wrapper, int width, int height);
void wrapper_widget_set_background(WrapperWidget *wrapper, GdkPaintable *paintable);
void wrapper_widget_register_invalidation_listener(WrapperWidget *wrapper);
/* A local ref to the view whose handle this is, NULL once it has no wrapper or was collected. */
jobject wrapper_widget_view_of(GtkWidget *handle, JNIEnv *env);

/* Borrowed: valid as long as the wrapper. */
static inline struct atl_ref *wrapper_widget_ref(WrapperWidget *wrapper)
{
	return (struct atl_ref *)wrapper->jobj;
}

// android_view_View.c
void view_attach_motion_controllers(WrapperWidget *wrapper, const struct ui_view_traits *traits);
void view_flush_hover_exits(void);

#endif
