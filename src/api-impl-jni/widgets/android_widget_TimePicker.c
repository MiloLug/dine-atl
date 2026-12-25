/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_widget_TimePicker.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "WrapperWidget.h"
#include "src/backends/ui/gtk/gtk_ui.h"

struct time_picker {
	GtkSpinButton *hour, *minute;
	bool quiet; // Java sets the time, or is being told of one
};

static struct time_picker *picker_of(GtkWidget *box)
{
	return g_object_get_data(G_OBJECT(box), "atl-timepicker");
}

static void on_value_changed(GtkSpinButton *spin, GtkWidget *box)
{
	struct time_picker *picker = picker_of(box);
	JNIEnv *env = get_jni_env();
	jobject this = picker->quiet ? NULL : wrapper_widget_view_of(box, env);
	if (!this)
		return;
	picker->quiet = true;
	jc_TimePicker_onTimeChange(env, this, gtk_spin_button_get_value_as_int(picker->hour), gtk_spin_button_get_value_as_int(picker->minute));
	exit_on_exception(env);
	picker->quiet = false;
	(*env)->DeleteLocalRef(env, this);
}

static gboolean on_output(GtkSpinButton *spin, gpointer data)
{
	char text[4];
	snprintf(text, sizeof(text), "%02d", CLAMP(gtk_spin_button_get_value_as_int(spin), 0, 99));
	if (strcmp(gtk_editable_get_text(GTK_EDITABLE(spin)), text))
		gtk_editable_set_text(GTK_EDITABLE(spin), text);
	return TRUE;
}

static GtkSpinButton *add_spin(GtkWidget *box, int max)
{
	GtkWidget *spin = gtk_spin_button_new_with_range(0, max, 1);
	gtk_orientable_set_orientation(GTK_ORIENTABLE(spin), GTK_ORIENTATION_VERTICAL);
	gtk_spin_button_set_wrap(GTK_SPIN_BUTTON(spin), TRUE);
	gtk_spin_button_set_numeric(GTK_SPIN_BUTTON(spin), TRUE);
	gtk_editable_set_width_chars(GTK_EDITABLE(spin), 2);
	g_signal_connect(spin, "output", G_CALLBACK(on_output), NULL);
	g_signal_connect(spin, "value-changed", G_CALLBACK(on_value_changed), box);
	on_output(GTK_SPIN_BUTTON(spin), NULL);
	gtk_box_append(GTK_BOX(box), spin);
	return GTK_SPIN_BUTTON(spin);
}

JNIEXPORT jlong JNICALL Java_android_widget_TimePicker_native_1constructor(JNIEnv *env, jobject this, jobject context, jobject attrs)
{
	GtkWidget *wrapper = g_object_ref(wrapper_widget_new());
	GtkWidget *box = gtk_box_new(GTK_ORIENTATION_HORIZONTAL, 6);
	gtk_widget_set_name(box, "TimePicker");
	struct time_picker *picker = g_new0(struct time_picker, 1);
	g_object_set_data_full(G_OBJECT(box), "atl-timepicker", picker, g_free);
	picker->hour = add_spin(box, 23);
	picker->minute = add_spin(box, 59);
	wrapper_widget_set_child(WRAPPER_WIDGET(wrapper), box);
	wrapper_widget_set_jobject(WRAPPER_WIDGET(wrapper), env, this);
	input_take_native(box);
	return _INTPTR(box);
}

JNIEXPORT void JNICALL Java_android_widget_TimePicker_native_1setTime(JNIEnv *env, jobject this, jlong widget, jint hour, jint minute)
{
	struct time_picker *picker = picker_of(_PTR(widget));
	bool quiet = picker->quiet;
	picker->quiet = true;
	gtk_spin_button_set_value(picker->hour, hour);
	gtk_spin_button_set_value(picker->minute, minute);
	picker->quiet = quiet;
}

JNIEXPORT void JNICALL Java_android_widget_TimePicker_native_1commit(JNIEnv *env, jobject this, jlong widget)
{
	struct time_picker *picker = picker_of(_PTR(widget));
	if (picker->quiet)
		return;
	gtk_spin_button_update(picker->hour);
	gtk_spin_button_update(picker->minute);
}
