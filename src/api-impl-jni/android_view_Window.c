// SPDX-License-Identifier: MIT
#include <gtk/gtk.h>

#include "defines.h"
#include "util.h"
#include "jni_calls.h"

#include "generated_headers/android_view_Window.h"

// AInputQueue; src/libandroid/input.c declares the same layout for itself
struct input_queue {
	int fd; // the looper's end, which attachLooper sets
	GtkEventController *controller;
};

static void drop_ref(gpointer ref)
{
	JNIEnv *env = get_jni_env();
	_UNREF(ref);
}

// the queue is never freed: an app thread can read it to the end of the process
JNIEXPORT void JNICALL Java_android_view_Window_take_1input_1queue(JNIEnv *env, jobject this, jlong native_window, jobject callback, jobject queue_obj)
{
	GtkWidget *window = GTK_WIDGET(_PTR(native_window));
	struct input_queue *queue = g_new0(struct input_queue, 1);
	queue->fd = -1;
	queue->controller = gtk_event_controller_legacy_new();
	gtk_widget_add_controller(window, queue->controller);
	jc_set_InputQueue_native_ptr(env, queue_obj, _INTPTR(queue));
	// main.c reads both once the activity is made
	g_object_set_data_full(G_OBJECT(window), "input_queue_callback", callback ? _REF(callback) : NULL, callback ? drop_ref : NULL);
	g_object_set_data_full(G_OBJECT(window), "input_queue", _REF(queue_obj), drop_ref);
}
