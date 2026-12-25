/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>
#include <math.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_widget_SeekBar.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "WrapperWidget.h"
#include "src/backends/ui/gtk/gtk_ui.h"

struct seek_bar {
	int value; // what Java knows
	bool tracking;
};

static struct seek_bar *seek_bar_of(GtkWidget *scale)
{
	return g_object_get_data(G_OBJECT(scale), "atl-seekbar");
}

static void on_value_changed(GtkRange *range, gpointer data)
{
	struct seek_bar *bar = seek_bar_of(GTK_WIDGET(range));
	int value = lround(gtk_range_get_value(range));
	if (value == bar->value)
		return;
	bar->value = value;
	JNIEnv *env = get_jni_env();
	jobject this = wrapper_widget_view_of(GTK_WIDGET(range), env);
	if (!this)
		return;
	jc_SeekBar_atlValueChanged(env, this, value);
	exit_on_exception(env);
	(*env)->DeleteLocalRef(env, this);
}

static void set_tracking(GtkWidget *scale, bool tracking)
{
	struct seek_bar *bar = seek_bar_of(scale);
	if (bar->tracking == tracking)
		return;
	bar->tracking = tracking;
	JNIEnv *env = get_jni_env();
	jobject this = wrapper_widget_view_of(scale, env);
	if (!this)
		return;
	jc_SeekBar_atlTracking(env, this, tracking);
	exit_on_exception(env);
	(*env)->DeleteLocalRef(env, this);
}

// in the capture phase: the start comes before the first change of the scale's own gesture
static gboolean on_event(GtkEventControllerLegacy *controller, GdkEvent *event, gpointer data)
{
	GtkWidget *scale = gtk_event_controller_get_widget(GTK_EVENT_CONTROLLER(controller));
	switch (gdk_event_get_event_type(event)) {
		case GDK_BUTTON_PRESS:
			if (gdk_button_event_get_button(event) != GDK_BUTTON_PRIMARY)
				break;
			// fall through
		case GDK_TOUCH_BEGIN:
			set_tracking(scale, true);
			break;
		case GDK_BUTTON_RELEASE:
			if (gdk_button_event_get_button(event) != GDK_BUTTON_PRIMARY)
				break;
			// fall through
		case GDK_TOUCH_END:
		case GDK_TOUCH_CANCEL:
		case GDK_GRAB_BROKEN:
			set_tracking(scale, false);
			break;
		default:
			break;
	}
	return GDK_EVENT_PROPAGATE;
}

static void on_unmap(GtkWidget *scale, gpointer data)
{
	set_tracking(scale, false);
}

// GTK sends an insensitive widget no release
static void on_state_changed(GtkWidget *scale, GtkStateFlags previous, gpointer data)
{
	if (!gtk_widget_is_sensitive(scale))
		set_tracking(scale, false);
}

JNIEXPORT jlong JNICALL Java_android_widget_SeekBar_native_1constructor(JNIEnv *env, jobject this, jobject context, jobject attrs)
{
	GtkWidget *wrapper = g_object_ref(wrapper_widget_new());
	GtkWidget *scale = gtk_scale_new_with_range(GTK_ORIENTATION_HORIZONTAL, 0, 100, 1);
	gtk_widget_set_name(scale, "SeekBar");
	gtk_scale_set_draw_value(GTK_SCALE(scale), FALSE);
	gtk_widget_set_size_request(scale, 100, -1); // a scale alone asks for its slider's width
	g_object_set_data_full(G_OBJECT(scale), "atl-seekbar", g_new0(struct seek_bar, 1), g_free);
	wrapper_widget_set_child(WRAPPER_WIDGET(wrapper), scale);
	wrapper_widget_set_jobject(WRAPPER_WIDGET(wrapper), env, this);
	input_take_native(scale);

	GtkEventController *events = gtk_event_controller_legacy_new();
	gtk_event_controller_set_propagation_phase(events, GTK_PHASE_CAPTURE);
	g_signal_connect(events, "event", G_CALLBACK(on_event), NULL);
	gtk_widget_add_controller(scale, events);
	g_signal_connect(scale, "value-changed", G_CALLBACK(on_value_changed), NULL);
	g_signal_connect(scale, "unmap", G_CALLBACK(on_unmap), NULL);
	g_signal_connect(scale, "state-flags-changed", G_CALLBACK(on_state_changed), NULL);
	return _INTPTR(scale);
}

JNIEXPORT void JNICALL Java_android_widget_SeekBar_native_1setRange(JNIEnv *env, jobject this, jlong widget, jint max, jint value, jint key_step)
{
	GtkRange *range = GTK_RANGE(_PTR(widget));
	seek_bar_of(GTK_WIDGET(range))->value = value;
	g_signal_handlers_block_by_func(range, on_value_changed, NULL);
	gtk_range_set_range(range, 0, max);
	gtk_range_set_increments(range, key_step, MAX(key_step, max / 10));
	// a drag's own value comes back rounded: the slider would jump under the pointer
	if (lround(gtk_range_get_value(range)) != value)
		gtk_range_set_value(range, value);
	g_signal_handlers_unblock_by_func(range, on_value_changed, NULL);
}
