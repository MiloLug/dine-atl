// SPDX-License-Identifier: MIT
#include <gtk/gtk.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/util.h"
#include "src/api-impl-jni/widgets/WrapperWidget.h"
#include "src/backends/ui/gtk/gtk_ui.h"
#include "src/shared/input.h"
#include "jni_calls.h"

#define SOURCE_MOUSE 0x2002 // InputDevice.SOURCE_MOUSE

// android.view.MotionEvent
#define ACTION_HOVER_MOVE  7
#define ACTION_SCROLL      8
#define ACTION_HOVER_ENTER 9
#define ACTION_HOVER_EXIT  10

#define NOTCH_PX 64 // com.android.internal.R.dimen.config_verticalScrollFactor, at 160 dpi

#define HOVERING_KEY "atl-hovering"

// the event's position in the app's window, which Java calls raw
static graphene_point_t raw_position(WrapperWidget *wrapper, double x, double y)
{
	graphene_point_t raw = GRAPHENE_POINT_INIT(x, y);
	GtkRoot *root = gtk_widget_get_root(GTK_WIDGET(wrapper));
	GtkWidget *content = GTK_IS_WINDOW(root) ? gtk_window_get_child(GTK_WINDOW(root)) : NULL;
	if (content && !gtk_widget_compute_point(GTK_WIDGET(wrapper), content, &GRAPHENE_POINT_INIT(x, y), &raw))
		raw = GRAPHENE_POINT_INIT(x, y);
	return raw;
}

#define WHEEL_KEY "atl-wheel"

// an ancestor that hears the wheel gives it to its children itself, but a native scroller between would take it first
static bool heard_above(WrapperWidget *wrapper)
{
	for (GtkWidget *widget = gtk_widget_get_parent(GTK_WIDGET(wrapper)); widget && !GTK_IS_SCROLLED_WINDOW(widget); widget = gtk_widget_get_parent(widget)) {
		if (g_object_get_data(G_OBJECT(widget), WHEEL_KEY))
			return true;
	}
	return false;
}

static gboolean on_scroll(GtkEventControllerScroll *controller, double dx, double dy, WrapperWidget *wrapper)
{
	if (heard_above(wrapper))
		return FALSE;
	if (gtk_event_controller_scroll_get_unit(controller) == GDK_SCROLL_UNIT_SURFACE) {
		dx /= NOTCH_PX;
		dy /= NOTCH_PX;
	}
	JNIEnv *env = get_jni_env();
	jobject view = (*env)->NewLocalRef(env, wrapper->jobj);
	if (!view)
		return FALSE;
	// a scroll event carries no position of its own
	graphene_point_t raw = raw_position(wrapper, wrapper->hover_x, wrapper->hover_y);
	jobject event = jc_MotionEvent_new_scroll(env, SOURCE_MOUSE, ACTION_SCROLL, atl_uptime_ms(), wrapper->hover_x, wrapper->hover_y, raw.x, raw.y, dx, 0 - dy);
	bool taken = jc_View_dispatchGenericMotionEvent(env, view, event);
	if (clear_app_exception(env))
		taken = false;
	(*env)->DeleteLocalRef(env, event);
	(*env)->DeleteLocalRef(env, view);
	return taken;
}

static void send_hover(WrapperWidget *wrapper, int action)
{
	JNIEnv *env = get_jni_env();
	jobject view = (*env)->NewLocalRef(env, wrapper->jobj);
	if (!view)
		return;
	graphene_point_t raw = raw_position(wrapper, wrapper->hover_x, wrapper->hover_y);
	jobject event = jc_MotionEvent_new_single(env, SOURCE_MOUSE, action, atl_uptime_ms(), wrapper->hover_x, wrapper->hover_y, raw.x, raw.y);
	jc_View_dispatchHoverEvent(env, view, event);
	clear_app_exception(env);
	(*env)->DeleteLocalRef(env, event);
	(*env)->DeleteLocalRef(env, view);
}

static bool hovering(WrapperWidget *wrapper)
{
	return g_object_get_data(G_OBJECT(wrapper), HOVERING_KEY);
}

static void set_hovering(WrapperWidget *wrapper, bool hovers)
{
	g_object_set_data(G_OBJECT(wrapper), HOVERING_KEY, hovers ? wrapper : NULL);
}

static void on_motion(GtkEventControllerMotion *controller, double x, double y, WrapperWidget *wrapper)
{
	wrapper->hover_x = x;
	wrapper->hover_y = y;
}

static void on_hover(GtkEventControllerMotion *controller, double x, double y, WrapperWidget *wrapper)
{
	wrapper->hover_exit_pending = FALSE;
	if (!input_pointers_up())
		return;
	bool was = hovering(wrapper);
	set_hovering(wrapper, true);
	send_hover(wrapper, was ? ACTION_HOVER_MOVE : ACTION_HOVER_ENTER);
}

static GPtrArray *pending; // the wrappers that wait for their exit, held

static void on_leave(GtkEventControllerMotion *controller, WrapperWidget *wrapper)
{
	if (!hovering(wrapper))
		return;
	if (input_pointers_up()) {
		set_hovering(wrapper, false);
		send_hover(wrapper, ACTION_HOVER_EXIT);
		return;
	}
	wrapper->hover_exit_pending = TRUE;
	if (!pending)
		pending = g_ptr_array_new_with_free_func(g_object_unref);
	if (!g_ptr_array_find(pending, wrapper, NULL))
		g_ptr_array_add(pending, g_object_ref(wrapper));
}

void view_flush_hover_exits(void)
{
	GPtrArray *waiting = g_steal_pointer(&pending);
	if (!waiting)
		return;
	for (guint i = 0; i < waiting->len; i++) {
		WrapperWidget *wrapper = waiting->pdata[i];
		if (!wrapper->hover_exit_pending) // the pointer is back
			continue;
		wrapper->hover_exit_pending = FALSE;
		set_hovering(wrapper, false);
		send_hover(wrapper, ACTION_HOVER_EXIT);
	}
	g_ptr_array_unref(waiting);
}

void view_attach_motion_controllers(WrapperWidget *wrapper, const struct ui_view_traits *traits)
{
	if (traits->generic_motion) {
		g_object_set_data(G_OBJECT(wrapper), WHEEL_KEY, wrapper);
		GtkEventController *scroll = gtk_event_controller_scroll_new(GTK_EVENT_CONTROLLER_SCROLL_BOTH_AXES);
		g_signal_connect(scroll, "scroll", G_CALLBACK(on_scroll), wrapper);
		gtk_widget_add_controller(GTK_WIDGET(wrapper), scroll);
	}
	if (!traits->generic_motion && !traits->hovers)
		return;
	GtkEventController *motion = gtk_event_controller_motion_new();
	g_signal_connect(motion, "enter", G_CALLBACK(on_motion), wrapper);
	g_signal_connect(motion, "motion", G_CALLBACK(on_motion), wrapper);
	if (traits->hovers) {
		g_signal_connect(motion, "enter", G_CALLBACK(on_hover), wrapper);
		g_signal_connect(motion, "motion", G_CALLBACK(on_hover), wrapper);
		g_signal_connect(motion, "leave", G_CALLBACK(on_leave), wrapper);
	}
	gtk_widget_add_controller(GTK_WIDGET(wrapper), motion);
}
