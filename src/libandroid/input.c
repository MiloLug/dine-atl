/* SPDX-License-Identifier: MIT */
#include <errno.h>
#include <gtk/gtk.h>
#include <stdbool.h>
#include <sys/eventfd.h>
#include <unistd.h>

#include <android/input.h>

#include "../api-impl-jni/defines.h"
#include "jni_calls.h"
#include "src/shared/keys.h"

/* The input queue of a NativeActivity: the window's touches, and the mouse with its button down, as one
 * finger. GTK's main thread puts events in, the app's thread takes them out. */

// android_view_Window.c makes it; it is never freed
struct AInputQueue {
	int fd; // readable while events wait
	GtkEventController *controller;
};

struct AInputEvent {
	int32_t action, meta_state;
	int64_t down_time, time; // ns, CLOCK_MONOTONIC
	float x, y;
};

struct state {
	AInputQueue *queue;
	GMutex mutex; // what follows; no call out while it is held
	ALooper *looper; // NULL: detached
	GQueue events;

	// GTK's main thread only
	bool down;
	GdkEventSequence *sequence;
	int64_t down_time;
};

static GMutex states_mutex;
static GHashTable *states; // AInputQueue * -> struct state *

static struct state *state_of(AInputQueue *queue)
{
	g_mutex_lock(&states_mutex);
	struct state *state = states ? g_hash_table_lookup(states, queue) : NULL;
	g_mutex_unlock(&states_mutex);
	return state;
}

static void drain(AInputQueue *queue)
{
	eventfd_t count;
	eventfd_read(queue->fd, &count);
}

static void put(struct state *state, AInputEvent event)
{
	g_mutex_lock(&state->mutex);
	AInputEvent *last = g_queue_peek_tail(&state->events);
	if (!state->looper) {
		state->down = false; // the rest of the gesture has no DOWN
	} else if (last && last->action == AMOTION_EVENT_ACTION_MOVE && event.action == AMOTION_EVENT_ACTION_MOVE) {
		*last = event; // an app that doesn't read gets no pile
	} else {
		g_queue_push_tail(&state->events, g_memdup2(&event, sizeof(event)));
		eventfd_write(state->queue->fd, 1);
	}
	g_mutex_unlock(&state->mutex);
}

// the activity's root view, as input_pointer (backends/ui/gtk/input.c) finds it
static GtkWidget *root_of(GtkWidget *window)
{
	GtkWidget *child = gtk_window_get_child(GTK_WINDOW(window));
	if (GTK_IS_OVERLAY(child))
		child = gtk_overlay_get_child(GTK_OVERLAY(child));
	return GTK_IS_STACK(child) ? gtk_stack_get_visible_child(GTK_STACK(child)) : child;
}

// px; false for an event outside the root when inside is set
static bool root_point(GtkWidget *window, GdkEvent *event, bool inside, float *x, float *y)
{
	double event_x, event_y, offset_x, offset_y;
	graphene_point_t point;
	GtkWidget *root = root_of(window);
	if (!root || !gdk_event_get_position(event, &event_x, &event_y))
		return false;
	gtk_native_get_surface_transform(GTK_NATIVE(window), &offset_x, &offset_y);
	if (!gtk_widget_compute_point(window, root, &GRAPHENE_POINT_INIT(event_x - offset_x, event_y - offset_y), &point))
		return false;
	*x = point.x;
	*y = point.y;
	return !inside || (point.x >= 0 && point.y >= 0 && point.x < gtk_widget_get_width(root) && point.y < gtk_widget_get_height(root));
}

static int32_t meta_state_of(GdkEvent *event)
{
	GdkModifierType modifiers = gdk_event_get_modifier_state(event);
	return (modifiers & GDK_SHIFT_MASK ? ATL_META_SHIFT_ON : 0) |
	       (modifiers & GDK_ALT_MASK ? ATL_META_ALT_ON : 0) |
	       (modifiers & GDK_CONTROL_MASK ? ATL_META_CTRL_ON : 0) |
	       (modifiers & GDK_META_MASK ? ATL_META_META_ON : 0);
}

static gboolean on_event(GtkEventController *controller, GdkEvent *gdk_event, struct state *state)
{
	GtkWidget *window = gtk_event_controller_get_widget(controller);
	if (!GTK_IS_WINDOW(window) || gdk_event_get_surface(gdk_event) != gtk_native_get_surface(GTK_NATIVE(window)))
		return FALSE;
	GdkEventType type = gdk_event_get_event_type(gdk_event);
	GdkEventSequence *sequence = gdk_event_get_event_sequence(gdk_event);
	if ((type == GDK_BUTTON_PRESS || type == GDK_BUTTON_RELEASE) && gdk_button_event_get_button(gdk_event) != GDK_BUTTON_PRIMARY)
		return FALSE;
	bool down = type == GDK_BUTTON_PRESS || type == GDK_TOUCH_BEGIN;
	if (down == state->down || (!down && sequence != state->sequence))
		return FALSE;

	AInputEvent event = {.meta_state = meta_state_of(gdk_event), .time = g_get_monotonic_time() * 1000};
	switch (type) {
		case GDK_BUTTON_PRESS:
		case GDK_TOUCH_BEGIN:
			event.action = AMOTION_EVENT_ACTION_DOWN;
			break;
		case GDK_MOTION_NOTIFY:
		case GDK_TOUCH_UPDATE:
			event.action = AMOTION_EVENT_ACTION_MOVE;
			break;
		case GDK_BUTTON_RELEASE:
		case GDK_TOUCH_END:
			event.action = AMOTION_EVENT_ACTION_UP;
			break;
		case GDK_TOUCH_CANCEL:
			event.action = AMOTION_EVENT_ACTION_CANCEL;
			break;
		default:
			return FALSE;
	}
	if (!root_point(window, gdk_event, down, &event.x, &event.y) && down)
		return FALSE;
	if (down) {
		state->sequence = sequence;
		state->down_time = event.time;
	}
	state->down = down || event.action == AMOTION_EVENT_ACTION_MOVE;
	event.down_time = state->down_time;
	put(state, event);
	return FALSE;
}

static gboolean connect_controller(gpointer data)
{
	struct state *state = data;
	g_signal_connect(state->queue->controller, "event", G_CALLBACK(on_event), state);
	return G_SOURCE_REMOVE;
}

/* The app's thread attaches while the main one waits for it, so the window and its controller are
 * there; later the reference keeps the controller. */
static struct state *state_new(AInputQueue *queue)
{
	struct state *state = g_new0(struct state, 1);
	state->queue = queue;
	g_mutex_init(&state->mutex);
	g_queue_init(&state->events);
	queue->fd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
	g_object_ref(queue->controller);
	g_mutex_lock(&states_mutex);
	if (!states)
		states = g_hash_table_new(NULL, NULL);
	g_hash_table_insert(states, queue, state);
	g_mutex_unlock(&states_mutex);
	g_idle_add_full(G_PRIORITY_HIGH, connect_controller, state, NULL);
	return state;
}

void AInputQueue_attachLooper(AInputQueue *queue, ALooper *looper, int ident, ALooper_callbackFunc callback, void *data)
{
	struct state *state = state_of(queue) ?: state_new(queue);
	AInputQueue_detachLooper(queue);
	ALooper_acquire(looper);
	g_mutex_lock(&state->mutex);
	state->looper = looper;
	g_mutex_unlock(&state->mutex);
	ALooper_addFd(looper, queue->fd, ident, ALOOPER_EVENT_INPUT, callback, data);
}

void AInputQueue_detachLooper(AInputQueue *queue)
{
	struct state *state = state_of(queue);
	if (!state)
		return;
	g_mutex_lock(&state->mutex);
	ALooper *looper = state->looper;
	state->looper = NULL;
	g_queue_clear_full(&state->events, g_free);
	drain(queue);
	g_mutex_unlock(&state->mutex);
	if (looper) {
		ALooper_removeFd(looper, queue->fd);
		ALooper_release(looper);
	}
}

int32_t AInputQueue_hasEvents(AInputQueue *queue)
{
	struct state *state = state_of(queue);
	if (!state)
		return 0;
	g_mutex_lock(&state->mutex);
	bool has_events = !g_queue_is_empty(&state->events);
	g_mutex_unlock(&state->mutex);
	return has_events;
}

int32_t AInputQueue_getEvent(AInputQueue *queue, AInputEvent **out_event)
{
	struct state *state = state_of(queue);
	*out_event = NULL;
	if (!state)
		return -EWOULDBLOCK;
	g_mutex_lock(&state->mutex);
	*out_event = g_queue_pop_head(&state->events);
	if (g_queue_is_empty(&state->events))
		drain(queue);
	g_mutex_unlock(&state->mutex);
	return *out_event ? 0 : -EWOULDBLOCK;
}

int32_t AInputQueue_preDispatchEvent(AInputQueue *queue, AInputEvent *event)
{
	return 0;
}

void AInputQueue_finishEvent(AInputQueue *queue, AInputEvent *event, int handled)
{
	g_free(event);
}

AInputQueue *AInputQueue_fromJava(JNIEnv *env, jobject input_queue)
{
	return input_queue ? _PTR(jc_get_InputQueue_native_ptr(env, input_queue)) : NULL;
}

void AInputEvent_release(const AInputEvent *event)
{
	g_free((AInputEvent *)event);
}

/* The getters. Every event is a touch of one finger without a history. */

int32_t AInputEvent_getType(const AInputEvent *event)
{
	return AINPUT_EVENT_TYPE_MOTION;
}

int32_t AInputEvent_getDeviceId(const AInputEvent *event)
{
	return 0;
}

int32_t AInputEvent_getSource(const AInputEvent *event)
{
	return AINPUT_SOURCE_TOUCHSCREEN;
}

int32_t AKeyEvent_getAction(const AInputEvent *event)
{
	return 0;
}

int32_t AKeyEvent_getFlags(const AInputEvent *event)
{
	return 0;
}

int32_t AKeyEvent_getKeyCode(const AInputEvent *event)
{
	return 0;
}

int32_t AKeyEvent_getScanCode(const AInputEvent *event)
{
	return 0;
}

int32_t AKeyEvent_getMetaState(const AInputEvent *event)
{
	return 0;
}

int32_t AKeyEvent_getRepeatCount(const AInputEvent *event)
{
	return 0;
}

int64_t AKeyEvent_getDownTime(const AInputEvent *event)
{
	return 0;
}

int64_t AKeyEvent_getEventTime(const AInputEvent *event)
{
	return 0;
}

// ATL makes no native copies of Java's events: NULL, as for an event that can't be read
const AInputEvent *AKeyEvent_fromJava(JNIEnv *env, jobject key_event)
{
	return NULL;
}

const AInputEvent *AMotionEvent_fromJava(JNIEnv *env, jobject motion_event)
{
	return NULL;
}

int32_t AMotionEvent_getAction(const AInputEvent *event)
{
	return event->action;
}

int32_t AMotionEvent_getFlags(const AInputEvent *event)
{
	return 0;
}

int32_t AMotionEvent_getMetaState(const AInputEvent *event)
{
	return event->meta_state;
}

int32_t AMotionEvent_getButtonState(const AInputEvent *event)
{
	return 0;
}

int32_t AMotionEvent_getActionButton(const AInputEvent *event)
{
	return 0;
}

int32_t AMotionEvent_getEdgeFlags(const AInputEvent *event)
{
	return 0;
}

int32_t AMotionEvent_getClassification(const AInputEvent *event)
{
	return AMOTION_EVENT_CLASSIFICATION_NONE;
}

int64_t AMotionEvent_getDownTime(const AInputEvent *event)
{
	return event->down_time;
}

int64_t AMotionEvent_getEventTime(const AInputEvent *event)
{
	return event->time;
}

float AMotionEvent_getXOffset(const AInputEvent *event)
{
	return 0;
}

float AMotionEvent_getYOffset(const AInputEvent *event)
{
	return 0;
}

float AMotionEvent_getXPrecision(const AInputEvent *event)
{
	return 1;
}

float AMotionEvent_getYPrecision(const AInputEvent *event)
{
	return 1;
}

size_t AMotionEvent_getPointerCount(const AInputEvent *event)
{
	return 1;
}

int32_t AMotionEvent_getPointerId(const AInputEvent *event, size_t pointer_index)
{
	return 0;
}

int32_t AMotionEvent_getToolType(const AInputEvent *event, size_t pointer_index)
{
	return AMOTION_EVENT_TOOL_TYPE_FINGER;
}

float AMotionEvent_getX(const AInputEvent *event, size_t pointer_index)
{
	return event->x;
}

float AMotionEvent_getY(const AInputEvent *event, size_t pointer_index)
{
	return event->y;
}

float AMotionEvent_getRawX(const AInputEvent *event, size_t pointer_index)
{
	return event->x;
}

float AMotionEvent_getRawY(const AInputEvent *event, size_t pointer_index)
{
	return event->y;
}

float AMotionEvent_getPressure(const AInputEvent *event, size_t pointer_index)
{
	return event->action == AMOTION_EVENT_ACTION_UP ? 0 : 1;
}

float AMotionEvent_getSize(const AInputEvent *event, size_t pointer_index)
{
	return 0;
}

float AMotionEvent_getTouchMajor(const AInputEvent *event, size_t pointer_index)
{
	return 0;
}

float AMotionEvent_getTouchMinor(const AInputEvent *event, size_t pointer_index)
{
	return 0;
}

float AMotionEvent_getToolMajor(const AInputEvent *event, size_t pointer_index)
{
	return 0;
}

float AMotionEvent_getToolMinor(const AInputEvent *event, size_t pointer_index)
{
	return 0;
}

float AMotionEvent_getOrientation(const AInputEvent *event, size_t pointer_index)
{
	return 0;
}

float AMotionEvent_getAxisValue(const AInputEvent *event, int32_t axis, size_t pointer_index)
{
	switch (axis) {
		case AMOTION_EVENT_AXIS_X:
			return event->x;
		case AMOTION_EVENT_AXIS_Y:
			return event->y;
		case AMOTION_EVENT_AXIS_PRESSURE:
			return AMotionEvent_getPressure(event, pointer_index);
		default:
			return 0;
	}
}

size_t AMotionEvent_getHistorySize(const AInputEvent *event)
{
	return 0;
}

int64_t AMotionEvent_getHistoricalEventTime(const AInputEvent *event, size_t history_index)
{
	return 0;
}

float AMotionEvent_getHistoricalRawX(const AInputEvent *event, size_t pointer_index, size_t history_index)
{
	return 0;
}

float AMotionEvent_getHistoricalRawY(const AInputEvent *event, size_t pointer_index, size_t history_index)
{
	return 0;
}

float AMotionEvent_getHistoricalX(const AInputEvent *event, size_t pointer_index, size_t history_index)
{
	return 0;
}

float AMotionEvent_getHistoricalY(const AInputEvent *event, size_t pointer_index, size_t history_index)
{
	return 0;
}

float AMotionEvent_getHistoricalPressure(const AInputEvent *event, size_t pointer_index, size_t history_index)
{
	return 0;
}

float AMotionEvent_getHistoricalSize(const AInputEvent *event, size_t pointer_index, size_t history_index)
{
	return 0;
}

float AMotionEvent_getHistoricalTouchMajor(const AInputEvent *event, size_t pointer_index, size_t history_index)
{
	return 0;
}

float AMotionEvent_getHistoricalTouchMinor(const AInputEvent *event, size_t pointer_index, size_t history_index)
{
	return 0;
}

float AMotionEvent_getHistoricalToolMajor(const AInputEvent *event, size_t pointer_index, size_t history_index)
{
	return 0;
}

float AMotionEvent_getHistoricalToolMinor(const AInputEvent *event, size_t pointer_index, size_t history_index)
{
	return 0;
}

float AMotionEvent_getHistoricalOrientation(const AInputEvent *event, size_t pointer_index, size_t history_index)
{
	return 0;
}

float AMotionEvent_getHistoricalAxisValue(const AInputEvent *event, int32_t axis, size_t pointer_index, size_t history_index)
{
	return 0;
}
