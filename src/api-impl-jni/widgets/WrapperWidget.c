/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>

#include "src/api-impl-jni/gtk_util.h"
#include "src/api-impl-jni/util.h"
#include "src/api-impl-jni/views/AndroidLayout.h"
#include "src/shared/upcall.h"
#include "src/shared/view.h"
#include "src/slots/gfx.h"
#include "jni_calls.h"

#include "WrapperWidget.h"

int snapshot_in_progress = 0;

G_DEFINE_FINAL_TYPE(WrapperWidget, wrapper_widget, GTK_TYPE_WIDGET)

// a local ref, NULL for a collected view
static jobject local_view(WrapperWidget *wrapper, JNIEnv *env)
{
	return wrapper->jobj ? (*env)->NewLocalRef(env, wrapper->jobj) : NULL;
}

jobject wrapper_widget_view_of(GtkWidget *handle, JNIEnv *env)
{
	GtkWidget *wrapper = gtk_widget_get_parent(handle);
	return wrapper && WRAPPER_IS_WIDGET(wrapper) ? local_view(WRAPPER_WIDGET(wrapper), env) : NULL;
}

static GtkSizeRequestMode wrapper_widget_get_request_mode(GtkWidget *widget)
{
	WrapperWidget *wrapper = WRAPPER_WIDGET(widget);
	return wrapper->child ? gtk_widget_get_request_mode(wrapper->child) : GTK_SIZE_REQUEST_CONSTANT_SIZE;
}

static void wrapper_widget_measure(GtkWidget *widget, GtkOrientation orientation, int for_size,
                                   int *minimum, int *natural, int *minimum_baseline, int *natural_baseline)
{
	WrapperWidget *wrapper = WRAPPER_WIDGET(widget);
	bool vertical = orientation == GTK_ORIENTATION_VERTICAL;
	int fixed = vertical ? wrapper->layout_height : wrapper->layout_width;
	int other = vertical ? wrapper->layout_width : wrapper->layout_height;
	if (fixed > 0) {
		*minimum = *natural = fixed;
		return;
	}
	if (!wrapper->child)
		return;
	if (other > 0)
		for_size = other;
	if (for_size >= 0) {
		int least;
		gtk_widget_measure(wrapper->child, vertical ? GTK_ORIENTATION_HORIZONTAL : GTK_ORIENTATION_VERTICAL, -1, &least, NULL, NULL, NULL);
		for_size = MAX(for_size, least);
	}
	gtk_widget_measure(wrapper->child, orientation, for_size, minimum, natural, NULL, NULL);
}

// a child's margins are its view's padding, which may be larger than the view
static void place(GtkWidget *child, int width, int height, int x, int y)
{
	gtk_widget_measure(child, GTK_ORIENTATION_HORIZONTAL, -1, NULL, NULL, NULL, NULL);
	gtk_widget_measure(child, GTK_ORIENTATION_VERTICAL, -1, NULL, NULL, NULL, NULL);
	width = MAX(width, gtk_widget_get_margin_start(child) + gtk_widget_get_margin_end(child));
	height = MAX(height, gtk_widget_get_margin_top(child) + gtk_widget_get_margin_bottom(child));
	gtk_widget_allocate(child, width, height, -1, x || y ? gsk_transform_translate(NULL, &GRAPHENE_POINT_INIT(x, y)) : NULL);
}

static void read_scroll(WrapperWidget *wrapper, int *x, int *y)
{
	*x = *y = 0;
	JNIEnv *env = get_jni_env();
	jobject view = local_view(wrapper, env);
	if (!view)
		return;
	*x = jc_View_getScrollX(env, view);
	*y = jc_View_getScrollY(env, view);
	exit_on_exception(env);
	(*env)->DeleteLocalRef(env, view);
}

// GTK scrolls a scroll node's content itself
static bool shifts(const WrapperWidget *wrapper)
{
	return wrapper->scrolls && !GTK_IS_SCROLLED_WINDOW(wrapper->child);
}

// AndroidLayout gives 0x0: the size is the one Java laid out
static void wrapper_widget_size_allocate(GtkWidget *widget, int width, int height, int baseline)
{
	WrapperWidget *wrapper = WRAPPER_WIDGET(widget);
	atl_allocated_size(&width, &height, wrapper->real_width, wrapper->real_height);
	if (width != wrapper->allocated_width || height != wrapper->allocated_height) {
		wrapper->allocated_width = width;
		wrapper->allocated_height = height;
		// GTK sees the same 0x0 as before and would keep the last drawing
		gtk_widget_queue_draw(widget);
	}
	if (wrapper->background)
		place(wrapper->background, width, height, 0, 0);
	if (!wrapper->child || !gtk_widget_should_layout(wrapper->child))
		return;
	if (shifts(wrapper))
		read_scroll(wrapper, &wrapper->scroll_x, &wrapper->scroll_y);
	place(wrapper->child, width, height, -wrapper->scroll_x, -wrapper->scroll_y);
}

/* The view draws itself through Java, on a canvas that starts with no saves. Isolated: a blend mode
 * composites onto what the view drew, not onto what is below it. */
static void draw_view(WrapperWidget *wrapper, GtkSnapshot *snapshot)
{
	JNIEnv *env = get_jni_env();
	jobject view = local_view(wrapper, env);
	if (!view)
		return;
	struct gfx_canvas *canvas = (struct gfx_canvas *)snapshot;
	gtk_snapshot_push_isolation(snapshot, GSK_ISOLATION_BACKGROUND);
	gfx_canvas_save(canvas);
	jc_View_atlDraw(env, view, _INTPTR(canvas));
	exit_on_exception(env);
	gfx_canvas_restore(canvas);
	gtk_snapshot_pop(snapshot);
	(*env)->DeleteLocalRef(env, view);
}

static void wrapper_widget_snapshot(GtkWidget *widget, GtkSnapshot *snapshot)
{
	WrapperWidget *wrapper = WRAPPER_WIDGET(widget);
	bool clips = wrapper->real_width || wrapper->real_height;
	snapshot_in_progress++;
	if (clips)
		gtk_snapshot_push_clip(snapshot, &GRAPHENE_RECT_INIT(0, 0, wrapper->real_width, wrapper->real_height));
	if (wrapper->draws) {
		draw_view(wrapper, snapshot);
	} else {
		if (wrapper->background)
			gtk_widget_snapshot_child(widget, wrapper->background, snapshot);
		if (wrapper->child)
			gtk_widget_snapshot_child(widget, wrapper->child, snapshot);
	}
	if (clips)
		gtk_snapshot_pop(snapshot);
	snapshot_in_progress--;
}

static void report_frame(GdkFrameClock *clock, WrapperWidget *wrapper)
{
	JNIEnv *env = get_jni_env();
	jobject view = local_view(wrapper, env);
	if (!view)
		return;
	jc_View_propagateInvalidation(env, view);
	exit_on_exception(env);
	(*env)->DeleteLocalRef(env, view);
}

static void watch_frames(WrapperWidget *wrapper)
{
	if (!wrapper->reports_frames || wrapper->frame_clock || !gtk_widget_get_mapped(GTK_WIDGET(wrapper)))
		return;
	wrapper->frame_clock = g_object_ref(gtk_widget_get_frame_clock(GTK_WIDGET(wrapper)));
	g_signal_connect(wrapper->frame_clock, "after-paint", G_CALLBACK(report_frame), wrapper);
}

static void unwatch_frames(WrapperWidget *wrapper)
{
	if (!wrapper->frame_clock)
		return;
	g_signal_handlers_disconnect_by_func(wrapper->frame_clock, report_frame, wrapper);
	g_clear_object(&wrapper->frame_clock);
}

static void wrapper_widget_map(GtkWidget *widget)
{
	GTK_WIDGET_CLASS(wrapper_widget_parent_class)->map(widget);
	watch_frames(WRAPPER_WIDGET(widget));
}

static void wrapper_widget_unmap(GtkWidget *widget)
{
	unwatch_frames(WRAPPER_WIDGET(widget));
	GTK_WIDGET_CLASS(wrapper_widget_parent_class)->unmap(widget);
}

static void wrapper_widget_dispose(GObject *object)
{
	WrapperWidget *wrapper = WRAPPER_WIDGET(object);
	unwatch_frames(wrapper);
	g_clear_pointer(&wrapper->child, gtk_widget_unparent);
	g_clear_pointer(&wrapper->background, gtk_widget_unparent);
	if (wrapper->jobj) {
		atl_ref_free(wrapper_widget_ref(wrapper));
		wrapper->jobj = NULL;
	}
	G_OBJECT_CLASS(wrapper_widget_parent_class)->dispose(object);
}

static void wrapper_widget_class_init(WrapperWidgetClass *class)
{
	GObjectClass *object_class = G_OBJECT_CLASS(class);
	object_class->dispose = wrapper_widget_dispose;

	GtkWidgetClass *widget_class = GTK_WIDGET_CLASS(class);
	widget_class->map = wrapper_widget_map;
	widget_class->unmap = wrapper_widget_unmap;
	widget_class->size_allocate = wrapper_widget_size_allocate;
	widget_class->get_request_mode = wrapper_widget_get_request_mode;
	widget_class->measure = wrapper_widget_measure;
	widget_class->snapshot = wrapper_widget_snapshot;
}

static void wrapper_widget_init(WrapperWidget *wrapper)
{
	wrapper->layout_width = wrapper->layout_height = WRAP_CONTENT;
}

GtkWidget *wrapper_widget_new(void)
{
	return g_object_new(wrapper_widget_get_type(), NULL);
}

void wrapper_widget_set_child(WrapperWidget *parent, GtkWidget *child)
{
	parent->child = child;
	gtk_widget_set_parent(child, GTK_WIDGET(parent));
}

// the frame clock's update comes before its layout, which places the content
static gboolean compute_scroll(GtkWidget *widget, GdkFrameClock *clock, gpointer data)
{
	WrapperWidget *wrapper = WRAPPER_WIDGET(widget);
	wrapper->scroll_tick = 0; // first: an invalidate inside asks for the next frame
	if (!wrapper->jobj)
		return G_SOURCE_REMOVE;
	atl_upcall_view_compute_scroll(wrapper_widget_ref(wrapper));
	int x, y;
	read_scroll(wrapper, &x, &y);
	if (shifts(wrapper) && (x != wrapper->scroll_x || y != wrapper->scroll_y))
		gtk_widget_queue_allocate(widget);
	return G_SOURCE_REMOVE;
}

static void queue_compute_scroll(WrapperWidget *wrapper)
{
	if (wrapper->scrolls && !wrapper->scroll_tick)
		wrapper->scroll_tick = gtk_widget_add_tick_callback(GTK_WIDGET(wrapper), compute_scroll, NULL, NULL);
}

void wrapper_widget_setup(WrapperWidget *wrapper, struct atl_ref *view_ref, const struct ui_view_traits *traits)
{
	wrapper->jobj = (jobject)view_ref;
	wrapper->draws = traits->draws;
	wrapper->scrolls = traits->scrolls;
	queue_compute_scroll(wrapper);
}

void wrapper_widget_set_jobject(WrapperWidget *wrapper, JNIEnv *env, jobject jobj)
{
	struct ui_view_traits traits;
	atl_view_traits_get(env, jobj, &traits);
	wrapper_widget_setup(wrapper, (struct atl_ref *)_WEAK_REF(jobj), &traits);
}

static void redraw(WrapperWidget *wrapper)
{
	gtk_widget_queue_draw(GTK_WIDGET(wrapper));
	if (wrapper->child)
		gtk_widget_queue_draw(wrapper->child);
}

static gboolean redraw_in_tick(GtkWidget *widget, GdkFrameClock *clock, gpointer data)
{
	WRAPPER_WIDGET(widget)->draw_tick = 0;
	redraw(WRAPPER_WIDGET(widget));
	return G_SOURCE_REMOVE;
}

// GTK forgets a redraw that is asked for while it draws the widget
void wrapper_widget_queue_draw(WrapperWidget *wrapper)
{
	queue_compute_scroll(wrapper);
	if (!snapshot_in_progress)
		redraw(wrapper);
	else if (!wrapper->draw_tick)
		wrapper->draw_tick = gtk_widget_add_tick_callback(GTK_WIDGET(wrapper), redraw_in_tick, NULL, NULL);
}

void wrapper_widget_set_layout_params(WrapperWidget *wrapper, int width, int height)
{
	if (width == wrapper->layout_width && height == wrapper->layout_height)
		return;
	wrapper->layout_width = width;
	wrapper->layout_height = height;
	atl_safe_gtk_widget_queue_resize(GTK_WIDGET(wrapper));
}

void wrapper_widget_set_background(WrapperWidget *wrapper, GdkPaintable *paintable)
{
	if (!paintable) {
		g_clear_pointer(&wrapper->background, gtk_widget_unparent);
		return;
	}
	if (wrapper->background) {
		gtk_picture_set_paintable(GTK_PICTURE(wrapper->background), paintable);
		return;
	}
	wrapper->background = gtk_picture_new_for_paintable(paintable);
	gtk_widget_set_can_target(wrapper->background, FALSE);
	gtk_widget_insert_after(wrapper->background, GTK_WIDGET(wrapper), NULL);
}

void wrapper_widget_register_invalidation_listener(WrapperWidget *wrapper)
{
	wrapper->reports_frames = true;
	watch_frames(wrapper);
}
