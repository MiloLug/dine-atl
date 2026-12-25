/* SPDX-License-Identifier: MIT */
/* ANativeWindow_fromSurface (src/libandroid/native_window.c) over a widget of the test's own on a real
 * display. The Surface is a fake: only its widget field is read. */

#include <errno.h>
#include <gtk/gtk.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>

#include "jni_calls.h"
#include "src/libandroid/native_window.h"

#define WIDTH   64
#define HEIGHT  48
#define TIMEOUT (5 * G_TIME_SPAN_SECOND)

static int failed;
#define CHECK(condition) do { \
		if (!(condition)) { \
			printf("%s:%d: %s\n", __FILE__, __LINE__, #condition); \
			failed = 1; \
		} \
	} while (0)

GThread *main_thread_id;

int32_t ANativeWindow_getWidth(struct ANativeWindow *native_window);
int32_t ANativeWindow_getHeight(struct ANativeWindow *native_window);
int32_t ANativeWindow_setBuffersGeometry(struct ANativeWindow *native_window, int32_t width, int32_t height, int32_t format);

// a widget with the signal that the SurfaceView's one has

typedef GtkWidget TestWidget;
typedef GtkWidgetClass TestWidgetClass;
G_DEFINE_TYPE(TestWidget, test_widget, GTK_TYPE_WIDGET)

static void test_widget_size_allocate(GtkWidget *widget, int width, int height, int baseline)
{
	g_signal_emit_by_name(widget, "resize", width, height);
}

static void test_widget_class_init(TestWidgetClass *class)
{
	class->size_allocate = test_widget_size_allocate;
	g_signal_new("resize", G_TYPE_FROM_CLASS(class), G_SIGNAL_RUN_LAST, 0, NULL, NULL, NULL,
	             G_TYPE_NONE, 2, G_TYPE_INT, G_TYPE_INT);
}

static void test_widget_init(TestWidget *self) {}

// the Surface

static jlong surface_widget;

void *jcrt_find_member(JNIEnv *env, int member) { return NULL; }

static jlong get_long_field(JNIEnv *env, jobject object, jfieldID field)
{
	return surface_widget;
}

static const struct JNINativeInterface_ functions = {.GetLongField = get_long_field};
static JNIEnv env = &functions;

static struct ANativeWindow *result; // atomic

static void *thread_main(void *data)
{
	g_atomic_pointer_set(&result, ANativeWindow_fromSurface(&env, (jobject)1));
	return NULL;
}

static bool is_done(void)
{
	return g_atomic_pointer_get(&result) != NULL;
}

static void run_until(bool (*condition)(void))
{
	gint64 end = g_get_monotonic_time() + TIMEOUT;
	while (!condition() && g_get_monotonic_time() < end) {
		while (g_main_context_iteration(NULL, FALSE)) {
		}
		g_usleep(1000);
	}
	CHECK(condition());
}

static void settle(void)
{
	for (gint64 end = g_get_monotonic_time() + 100 * G_TIME_SPAN_MILLISECOND; g_get_monotonic_time() < end; g_usleep(1000))
		while (g_main_context_iteration(NULL, FALSE)) {
		}
}

static GtkWidget *toplevel, *box, *widget;

// the wrapper that the Surface names, with the surface's widget in it
static void add_widget(int width, int height)
{
	GtkWidget *wrapper = gtk_box_new(GTK_ORIENTATION_HORIZONTAL, 0);
	gtk_widget_set_halign(wrapper, GTK_ALIGN_START); // else the widget may get more than its request
	widget = g_object_new(test_widget_get_type(), NULL);
	gtk_widget_set_size_request(widget, width, height);
	gtk_box_append(GTK_BOX(wrapper), widget);
	gtk_box_append(GTK_BOX(box), wrapper);
	surface_widget = (intptr_t)wrapper;
	result = NULL;
}

static bool is_laid_out(void)
{
	return gtk_widget_get_width(widget) == WIDTH && gtk_widget_get_height(widget) == HEIGHT;
}

static bool has_new_height(void)
{
	return ANativeWindow_getHeight(result) == 2 * HEIGHT;
}

static void remove_widget(void)
{
	g_object_add_weak_pointer(G_OBJECT(widget), (gpointer *)&widget);
	gtk_box_remove(GTK_BOX(box), (GtkWidget *)(intptr_t)surface_widget);
	CHECK(widget); // the window's reference
	ANativeWindow_release(result);
	settle();
	CHECK(!widget);
}

// as GLSurfaceView's GL thread, which the main one waits for in surfaceChanged
static void test_main_thread_waits(void)
{
	add_widget(WIDTH, HEIGHT);
	run_until(is_laid_out);
	pthread_t thread;
	pthread_create(&thread, NULL, thread_main, NULL);
	for (gint64 end = g_get_monotonic_time() + TIMEOUT; !is_done() && g_get_monotonic_time() < end;)
		g_usleep(1000);
	CHECK(is_done());
	run_until(is_done); // lets a thread that does wait go on
	pthread_join(thread, NULL);
	CHECK(result->width == WIDTH && result->height == HEIGHT);
	CHECK(ANativeWindow_getWidth(result) == WIDTH && ANativeWindow_getHeight(result) == HEIGHT);

	CHECK(ANativeWindow_setBuffersGeometry(result, 7, 0, 0) == -EINVAL);
	CHECK(ANativeWindow_setBuffersGeometry(result, -7, 5, 0) == -EINVAL);
	CHECK(result->buffer_width == 0);
	CHECK(ANativeWindow_setBuffersGeometry(result, 7, 5, 0) == 0);
	CHECK(result->buffer_width == 7 && result->buffer_height == 5);
	CHECK(ANativeWindow_getWidth(result) == WIDTH); // Android's too stays the window's
	CHECK(ANativeWindow_setBuffersGeometry(result, 0, 0, 0) == 0);
	CHECK(result->buffer_width == 0 && result->buffer_height == 0);

	// before the main loop turned
	gtk_widget_allocate(widget, 2 * WIDTH, HEIGHT, -1, NULL);
	g_main_context_iteration(NULL, FALSE);
	CHECK(ANativeWindow_getWidth(result) == 2 * WIDTH);
	CHECK(result->width == WIDTH);
	gtk_widget_set_size_request(widget, WIDTH, 2 * HEIGHT);
	run_until(has_new_height);
	CHECK(ANativeWindow_getWidth(result) == WIDTH);
	remove_widget();
}

// released before the main loop turned
static void test_short_life(void)
{
	add_widget(WIDTH, HEIGHT);
	run_until(is_laid_out);
	pthread_t thread;
	pthread_create(&thread, NULL, thread_main, NULL);
	pthread_join(thread, NULL);
	remove_widget();
}

static gboolean show_widget(gpointer data)
{
	gtk_widget_set_visible(widget, TRUE);
	return G_SOURCE_REMOVE;
}

static void test_size_comes_later(bool main_thread)
{
	add_widget(WIDTH, HEIGHT);
	gtk_widget_set_visible(widget, FALSE);
	settle();
	CHECK(gtk_widget_get_width(widget) == 0);
	g_timeout_add(100, show_widget, NULL);
	if (main_thread) {
		thread_main(NULL);
	} else {
		pthread_t thread;
		pthread_create(&thread, NULL, thread_main, NULL);
		run_until(is_done);
		pthread_join(thread, NULL);
	}
	CHECK(result->width == WIDTH && result->height == HEIGHT);
	remove_widget();
}

int main(void)
{
	main_thread_id = g_thread_self();
	g_main_context_acquire(NULL); // as the running application does, or other threads would run its sources
	if (!gtk_init_check()) {
		printf("no display\n");
		return 77; // meson's skip
	}
	toplevel = gtk_window_new();
	box = gtk_box_new(GTK_ORIENTATION_VERTICAL, 0);
	gtk_widget_set_size_request(box, 4 * WIDTH, 4 * HEIGHT);
	gtk_window_set_child(GTK_WINDOW(toplevel), box);
	gtk_window_present(GTK_WINDOW(toplevel));
	settle();

	test_main_thread_waits();
	test_short_life();
	test_size_comes_later(false);
	test_size_comes_later(true);
	surface_widget = 0;
	CHECK(!ANativeWindow_fromSurface(&env, (jobject)1));

	gtk_window_destroy(GTK_WINDOW(toplevel));
	settle();
	return failed;
}
