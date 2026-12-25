/* SPDX-License-Identifier: MIT */
/* AInputQueue (src/libandroid/input.c) on a real window: GDK's events, which nothing outside GDK can
 * make, and the app's ALooper are the test's. */

#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <gtk/gtk.h>
#include <math.h>
#include <poll.h>
#include <stdbool.h>
#include <stdio.h>

#include <android/input.h>

#define WIDTH  200
#define HEIGHT 100

static int failed;
#define CHECK(condition) do { \
		if (!(condition)) { \
			printf("%s:%d: %s\n", __FILE__, __LINE__, #condition); \
			failed = 1; \
		} \
	} while (0)

// as android_view_Window.c declares it
struct AInputQueue {
	int fd;
	GtkEventController *controller;
};

struct _GdkEvent {
	GdkEventType type;
	GdkEventSequence *sequence;
	GdkSurface *surface;
	double x, y;
	guint button;
	GdkModifierType modifiers;
};

GdkEventType gdk_event_get_event_type(GdkEvent *event) { return event->type; }
GdkEventSequence *gdk_event_get_event_sequence(GdkEvent *event) { return event->sequence; }
GdkSurface *gdk_event_get_surface(GdkEvent *event) { return event->surface; }
GdkModifierType gdk_event_get_modifier_state(GdkEvent *event) { return event->modifiers; }
guint gdk_button_event_get_button(GdkEvent *event) { return event->button; }

gboolean gdk_event_get_position(GdkEvent *event, double *x, double *y)
{
	*x = event->x;
	*y = event->y;
	return TRUE;
}

static struct AInputQueue queue = {.fd = -1};

static gboolean (*handler)(GtkEventController *, GdkEvent *, gpointer);
static gpointer handler_data;

gulong g_signal_connect_data(gpointer instance, const char *signal, GCallback callback, gpointer data, GClosureNotify destroy, GConnectFlags flags)
{
	if (instance == queue.controller && !g_strcmp0(signal, "event")) {
		CHECK(!handler);
		handler = (gboolean (*)(GtkEventController *, GdkEvent *, gpointer))callback;
		handler_data = data;
		return 1;
	}
	return ((gulong (*)(gpointer, const char *, GCallback, gpointer, GClosureNotify, GConnectFlags))dlsym(RTLD_NEXT, "g_signal_connect_data"))(instance, signal, callback, data, destroy, flags);
}

void *jcrt_find_member(JNIEnv *env, int member) { return NULL; }

static ALooper *const looper = (ALooper *)&failed;
static int looper_references, looper_fd = -1;

void ALooper_acquire(ALooper *l) { looper_references++; }
void ALooper_release(ALooper *l) { looper_references--; }

int ALooper_addFd(ALooper *l, int fd, int ident, int events, ALooper_callbackFunc callback, void *data)
{
	CHECK(l == looper && ident == 7 && events == ALOOPER_EVENT_INPUT);
	looper_fd = fd;
	return 1;
}

int ALooper_removeFd(ALooper *l, int fd)
{
	CHECK(fd == looper_fd);
	looper_fd = -1;
	return 1;
}

static GtkWidget *window, *root;

static void settle(void)
{
	for (gint64 end = g_get_monotonic_time() + 100 * G_TIME_SPAN_MILLISECOND; g_get_monotonic_time() < end; g_usleep(1000))
		while (g_main_context_iteration(NULL, FALSE)) {
		}
}

// at a point of the root
static void send(GdkEventType type, int finger, double x, double y)
{
	graphene_point_t point;
	double offset_x, offset_y;
	CHECK(gtk_widget_compute_point(root, window, &GRAPHENE_POINT_INIT(x, y), &point));
	gtk_native_get_surface_transform(GTK_NATIVE(window), &offset_x, &offset_y);
	GdkEvent event = {
		.type = type,
		.sequence = GINT_TO_POINTER(finger),
		.surface = gtk_native_get_surface(GTK_NATIVE(window)),
		.x = point.x + offset_x,
		.y = point.y + offset_y,
		.button = GDK_BUTTON_PRIMARY,
		.modifiers = GDK_SHIFT_MASK,
	};
	CHECK(!handler(queue.controller, &event, handler_data));
}

static bool is_readable(void)
{
	return poll(&(struct pollfd){.fd = queue.fd, .events = POLLIN}, 1, 0) == 1;
}

static void expect(int32_t action, float x, float y)
{
	AInputEvent *event = NULL;
	CHECK(is_readable() && AInputQueue_hasEvents(&queue) == 1);
	CHECK(AInputQueue_getEvent(&queue, &event) == 0 && event);
	if (!event)
		return;
	CHECK(AInputEvent_getType(event) == AINPUT_EVENT_TYPE_MOTION);
	CHECK(AMotionEvent_getAction(event) == action);
	CHECK(AMotionEvent_getPointerCount(event) == 1);
	CHECK(fabsf(AMotionEvent_getX(event, 0) - x) < 0.01f && fabsf(AMotionEvent_getY(event, 0) - y) < 0.01f);
	CHECK(AMotionEvent_getAxisValue(event, AMOTION_EVENT_AXIS_X, 0) == AMotionEvent_getX(event, 0));
	CHECK(AMotionEvent_getMetaState(event) == AMETA_SHIFT_ON);
	CHECK(AMotionEvent_getDownTime(event) <= AMotionEvent_getEventTime(event));
	CHECK(!AInputQueue_preDispatchEvent(&queue, event));
	AInputQueue_finishEvent(&queue, event, 1);
}

static void expect_nothing(void)
{
	AInputEvent *event = (AInputEvent *)&failed;
	CHECK(!is_readable() && !AInputQueue_hasEvents(&queue));
	CHECK(AInputQueue_getEvent(&queue, &event) == -EWOULDBLOCK && !event);
}

int main(void)
{
	if (!gtk_init_check()) {
		printf("no display\n");
		return 77; // meson's skip
	}
	window = gtk_window_new();
	root = gtk_box_new(GTK_ORIENTATION_VERTICAL, 0);
	gtk_widget_set_margin_top(root, 30); // so that the root's points aren't the window's
	gtk_widget_set_size_request(root, WIDTH, HEIGHT);
	gtk_widget_set_halign(root, GTK_ALIGN_START);
	gtk_widget_set_valign(root, GTK_ALIGN_START);
	gtk_window_set_child(GTK_WINDOW(window), root);
	queue.controller = gtk_event_controller_legacy_new();
	gtk_widget_add_controller(window, queue.controller);
	gtk_window_present(GTK_WINDOW(window));
	settle();

	AInputQueue_attachLooper(&queue, looper, 7, NULL, NULL);
	settle();
	CHECK(handler && looper_references == 1 && looper_fd == queue.fd);
	expect_nothing();

	// the mouse: a hover is no touch
	send(GDK_MOTION_NOTIFY, 0, 5, 5);
	expect_nothing();
	send(GDK_BUTTON_PRESS, 0, 10, 20);
	send(GDK_MOTION_NOTIFY, 0, 11, 21);
	send(GDK_MOTION_NOTIFY, 0, 12, 22);
	send(GDK_BUTTON_RELEASE, 0, 13, 23);
	expect(AMOTION_EVENT_ACTION_DOWN, 10, 20);
	expect(AMOTION_EVENT_ACTION_MOVE, 12, 22);
	expect(AMOTION_EVENT_ACTION_UP, 13, 23);
	expect_nothing();

	// a second finger is none of ours; a gesture that began here may leave
	send(GDK_TOUCH_BEGIN, 1, 1, 2);
	send(GDK_TOUCH_BEGIN, 2, 50, 60);
	send(GDK_TOUCH_UPDATE, 2, 51, 61);
	send(GDK_TOUCH_UPDATE, 1, WIDTH + 5, 2);
	send(GDK_TOUCH_CANCEL, 1, WIDTH + 5, 2);
	expect(AMOTION_EVENT_ACTION_DOWN, 1, 2);
	expect(AMOTION_EVENT_ACTION_MOVE, WIDTH + 5, 2);
	expect(AMOTION_EVENT_ACTION_CANCEL, WIDTH + 5, 2);
	send(GDK_TOUCH_BEGIN, 3, 5, -10); // above the root
	send(GDK_TOUCH_END, 3, 5, -10);
	expect_nothing();

	// what waits goes with the looper, and the rest of the gesture too
	send(GDK_TOUCH_BEGIN, 1, 1, 2);
	AInputQueue_detachLooper(&queue);
	CHECK(!looper_references && looper_fd == -1);
	expect_nothing();
	send(GDK_TOUCH_UPDATE, 1, 2, 3);
	AInputQueue_attachLooper(&queue, looper, 7, NULL, NULL);
	send(GDK_TOUCH_END, 1, 2, 3);
	expect_nothing();
	send(GDK_TOUCH_BEGIN, 1, 3, 4);
	expect(AMOTION_EVENT_ACTION_DOWN, 3, 4);
	AInputQueue_detachLooper(&queue);

	gtk_window_destroy(GTK_WINDOW(window));
	return failed;
}
