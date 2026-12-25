/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_widget_DatePicker.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "WrapperWidget.h"
#include "src/backends/ui/gtk/gtk_ui.h"

static void on_date_changed(GtkCalendar *calendar, gpointer data)
{
	JNIEnv *env = get_jni_env();
	jobject this = wrapper_widget_view_of(GTK_WIDGET(calendar), env);
	if (!this)
		return;
	GDateTime *date = gtk_calendar_get_date(calendar);
	jc_DatePicker_onDateChange(env, this, g_date_time_get_year(date), g_date_time_get_month(date) - 1, g_date_time_get_day_of_month(date));
	exit_on_exception(env);
	g_date_time_unref(date);
	(*env)->DeleteLocalRef(env, this);
}

JNIEXPORT jlong JNICALL Java_android_widget_DatePicker_native_1constructor(JNIEnv *env, jobject this, jobject context, jobject attrs)
{
	GtkWidget *wrapper = g_object_ref(wrapper_widget_new());
	GtkWidget *calendar = gtk_calendar_new();
	gtk_widget_set_name(calendar, "DatePicker");
	wrapper_widget_set_child(WRAPPER_WIDGET(wrapper), calendar);
	wrapper_widget_set_jobject(WRAPPER_WIDGET(wrapper), env, this);
	input_take_native(calendar);
	// the arrows change the date without a day-selected; Java drops a report of the date it has
	static const char *const signals[] = {"day-selected", "next-month", "prev-month", "next-year", "prev-year"};
	for (size_t i = 0; i < G_N_ELEMENTS(signals); i++)
		g_signal_connect(calendar, signals[i], G_CALLBACK(on_date_changed), NULL);
	return _INTPTR(calendar);
}

JNIEXPORT void JNICALL Java_android_widget_DatePicker_native_1setDate(JNIEnv *env, jobject this, jlong widget, jint year, jint month, jint day)
{
	GtkCalendar *calendar = GTK_CALENDAR(_PTR(widget));
	GDateTime *date = g_date_time_new_local(year, month + 1, day, 12, 0, 0);
	if (!date) // GDateTime's years are 1 to 9999
		return;
	g_signal_handlers_block_by_func(calendar, on_date_changed, NULL);
	gtk_calendar_set_date(calendar, date);
	g_signal_handlers_unblock_by_func(calendar, on_date_changed, NULL);
	g_date_time_unref(date);
}
