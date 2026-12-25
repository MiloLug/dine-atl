/*
 * SPDX-License-Identifier: MIT AND Apache-2.0
 * Portions Copyright (C) 2010 The Android Open Source Project, from
 * data/keyboards/Generic.kl at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
#include <gtk/gtk.h>

#include <linux/input-event-codes.h>

#include "src/api-impl-jni/widgets/WrapperWidget.h"
#include "src/shared/input.h"
#include "src/shared/keys.h"
#include "src/shared/pointers.h"
#include "src/shared/upcall.h"
#include "src/shared/windows.h"

#include "gtk_ui.h"

#define NATIVE_KEY "atl-takes-input"

void input_take_native(GtkWidget *widget)
{
	g_object_set_data(G_OBJECT(widget), NATIVE_KEY, widget);
}

void input_return_native(GtkWidget *widget)
{
	g_object_set_data(G_OBJECT(widget), NATIVE_KEY, NULL);
}

// one gesture at a time over all windows
static struct {
	struct atl_pointers pointers; // count 0: no gesture
	GtkNative *native;            // compared only: its window may have closed
	GtkWidget *root;              // compared only, but for the position of a pointer while the gesture lasts
	struct atl_ref *ref;          // the root's view; NULL: GTK alone handles the gesture
	bool claimed;                 // Java took the first DOWN
	bool hidden;                  // not taken, but over what the root covers: no widget gets it either
	unsigned serial;
} gesture;
static int delivering; // the events Java is handling, nested

bool input_pointers_up(void)
{
	return !gesture.pointers.touch.count && !delivering;
}

static void deliver(struct atl_ref *root, const struct atl_touch *event, bool *taken)
{
	// the handler can end the gesture, or free the root
	struct atl_ref *ref = atl_ref_dup(root);
	delivering++;
	bool result = atl_upcall_touch(ref, event);
	delivering--;
	atl_ref_free(ref);
	if (taken)
		*taken = result;
}

static void gesture_over(void)
{
	gesture.pointers.touch.count = 0;
	gesture.claimed = gesture.hidden = false;
	gesture.root = NULL;
	gesture.native = NULL;
	gesture.serial++;
	if (gesture.ref)
		atl_ref_free(gesture.ref);
	gesture.ref = NULL;
	if (input_pointers_up())
		view_flush_hover_exits();
}

static void cancel_gesture(void)
{
	struct atl_touch event;
	unsigned serial = gesture.serial;
	if (!atl_pointers_cancel(&gesture.pointers, atl_uptime_ms(), &event))
		return;
	if (gesture.ref)
		deliver(gesture.ref, &event, NULL);
	if (serial == gesture.serial)
		gesture_over();
	else if (input_pointers_up())
		view_flush_hover_exits();
}

void input_root_gone(GtkWidget *root)
{
	struct atl_touch event;
	if (gesture.root != root || !gesture.ref || !atl_pointers_cancel(&gesture.pointers, atl_uptime_ms(), &event))
		return;
	atl_upcall_touch_posted(host_app, gesture.ref, &event);
	gesture_over();
}

static GtkWidget *content_of(GtkNative *native)
{
	return GTK_IS_WINDOW(native) ? gtk_window_get_child(GTK_WINDOW(native)) : NULL;
}

static bool in_content(GtkNative *native, double x, double y, graphene_point_t *point)
{
	GtkWidget *content = content_of(native);
	return content && gtk_widget_compute_point(GTK_WIDGET(native), content, &GRAPHENE_POINT_INIT(x, y), point)
	       && point->x >= 0 && point->y >= 0 && point->x < gtk_widget_get_width(content) && point->y < gtk_widget_get_height(content);
}

// px in the native's space
static bool event_position(GtkNative *native, GdkEvent *event, double *x, double *y)
{
	double dx, dy;
	if (!gdk_event_get_position(event, x, y))
		return false;
	gtk_native_get_surface_transform(native, &dx, &dy);
	*x -= dx;
	*y -= dy;
	return true;
}

bool input_content_point(GtkWindow *window, GdkEvent *event, double *x, double *y)
{
	graphene_point_t point;
	if (gdk_event_get_surface(event) != gtk_native_get_surface(GTK_NATIVE(window)) || !event_position(GTK_NATIVE(window), event, x, y)
	    || !in_content(GTK_NATIVE(window), *x, *y, &point))
		return false;
	*x = point.x;
	*y = point.y;
	return true;
}

static bool is_app_window(GtkNative *native)
{
	return GTK_WINDOW(native) == GTK_WINDOW(atl_app_window(host_app));
}

static bool within(GtkWidget *widget, GtkWidget *ancestor)
{
	return widget == ancestor || gtk_widget_is_ancestor(widget, ancestor);
}

static bool takes_input(GtkWidget *widget)
{
	for (; widget; widget = gtk_widget_get_parent(widget)) {
		if (g_object_get_data(G_OBJECT(widget), NATIVE_KEY))
			return true;
	}
	return false;
}

static bool first_down(GtkNative *native, GdkEventSequence *sequence, double x, double y)
{
	graphene_point_t point;
	if (!in_content(native, x, y, &point))
		return false; // the title bar's
	int64_t now = atl_uptime_ms();
	if (is_app_window(native)) {
		struct atl_touch down = {.action = ATL_ACTION_DOWN, .down_time = now, .time = now, .count = 1, .pointers = {{.id = 0, .x = point.x, .y = point.y}}};
		window_touch_outside(GTK_WINDOW(native), &down);
	}
	// after the outside touches, which may have closed windows
	GtkWidget *root = is_app_window(native) ? window_touch_root(GTK_WINDOW(native), point.x, point.y) : content_of(native);
	if (!WRAPPER_IS_WIDGET(root))
		return false;
	GtkWidget *picked = gtk_widget_pick(GTK_WIDGET(native), x, y, GTK_PICK_DEFAULT);
	struct atl_subwindow *subwindow = g_object_get_data(G_OBJECT(root), "atl-subwindow");
	bool reachable = picked && (within(picked, root) || (subwindow && windows_in_chrome(subwindow, point.x, point.y)));

	graphene_point_t at;
	if (!gtk_widget_compute_point(GTK_WIDGET(native), root, &GRAPHENE_POINT_INIT(x, y), &at))
		return false;
	struct atl_touch event;
	atl_pointers_down(&gesture.pointers, sequence, at.x, at.y, now, &event);
	gesture.native = native;
	gesture.root = root;
	if (reachable && takes_input(picked))
		return false;
	gesture.hidden = !reachable;
	gesture.ref = atl_ref_dup(wrapper_widget_ref(WRAPPER_WIDGET(root)));
	unsigned serial = gesture.serial;
	bool taken;
	deliver(gesture.ref, &event, &taken);
	if (serial == gesture.serial)
		gesture.claimed = taken;
	else if (input_pointers_up())
		view_flush_hover_exits();
	return taken;
}

gboolean input_pointer(enum input_pointer what, GtkNative *native, GdkEventSequence *sequence, double x, double y)
{
	bool known = atl_pointers_find(&gesture.pointers, sequence) >= 0;
	if (what == INPUT_POINTER_DOWN) {
		if (GTK_IS_ROOT(native))
			edit_flush_report(gtk_root_get_focus(GTK_ROOT(native)));
		if (gesture.pointers.touch.count && (known || gesture.native != native))
			cancel_gesture();
		if (!gesture.pointers.touch.count)
			return first_down(native, sequence, x, y);
	} else if (!known || gesture.native != native) {
		return FALSE;
	}
	bool claimed = gesture.claimed;
	if (what == INPUT_POINTER_CANCEL) {
		cancel_gesture();
		return claimed;
	}
	graphene_point_t at = GRAPHENE_POINT_INIT(0, 0);
	if (gesture.ref && !gtk_widget_compute_point(GTK_WIDGET(native), gesture.root, &GRAPHENE_POINT_INIT(x, y), &at)) {
		cancel_gesture();
		return claimed;
	}
	struct atl_touch event;
	int64_t now = atl_uptime_ms();
	bool changed = what == INPUT_POINTER_DOWN   ? atl_pointers_down(&gesture.pointers, sequence, at.x, at.y, now, &event)
	               : what == INPUT_POINTER_MOVE ? atl_pointers_move(&gesture.pointers, sequence, at.x, at.y, now, &event)
	                                            : atl_pointers_up(&gesture.pointers, sequence, at.x, at.y, now, &event);
	unsigned serial = gesture.serial;
	if (changed && gesture.ref)
		deliver(gesture.ref, &event, NULL);
	if (serial == gesture.serial && !gesture.pointers.touch.count)
		gesture_over();
	else if (serial != gesture.serial && input_pointers_up())
		view_flush_hover_exits();
	return claimed;
}

bool input_tap(GtkWidget *view)
{
	static char pointer; // its address stands for the finger
	GtkNative *native = gtk_widget_get_native(view);
	WrapperWidget *wrapper = WRAPPER_WIDGET(view);
	float width = wrapper->real_width ?: gtk_widget_get_width(view), height = wrapper->real_height ?: gtk_widget_get_height(view);
	graphene_point_t centre;
	if (!input_pointers_up() || !native
	    || !gtk_widget_compute_point(view, GTK_WIDGET(native), &GRAPHENE_POINT_INIT(width / 2, height / 2), &centre))
		return false;
	bool taken = input_pointer(INPUT_POINTER_DOWN, native, (GdkEventSequence *)&pointer, centre.x, centre.y);
	input_pointer(INPUT_POINTER_UP, native, (GdkEventSequence *)&pointer, centre.x, centre.y);
	return taken;
}

/* Copyright (C) 2010 The Android Open Source Project: Generic.kl, by the kernel's key code */
static const short key_codes[] = {
	[KEY_ESC] = ATL_KEYCODE_ESCAPE,
	[KEY_1] = ATL_KEYCODE_0 + 1,
	[KEY_2] = ATL_KEYCODE_0 + 2,
	[KEY_3] = ATL_KEYCODE_0 + 3,
	[KEY_4] = ATL_KEYCODE_0 + 4,
	[KEY_5] = ATL_KEYCODE_0 + 5,
	[KEY_6] = ATL_KEYCODE_0 + 6,
	[KEY_7] = ATL_KEYCODE_0 + 7,
	[KEY_8] = ATL_KEYCODE_0 + 8,
	[KEY_9] = ATL_KEYCODE_0 + 9,
	[KEY_0] = ATL_KEYCODE_0,
	[KEY_MINUS] = ATL_KEYCODE_MINUS,
	[KEY_EQUAL] = ATL_KEYCODE_EQUALS,
	[KEY_BACKSPACE] = ATL_KEYCODE_DEL,
	[KEY_TAB] = ATL_KEYCODE_TAB,
	[KEY_Q] = ATL_KEYCODE_A + 'q' - 'a',
	[KEY_W] = ATL_KEYCODE_A + 'w' - 'a',
	[KEY_E] = ATL_KEYCODE_A + 'e' - 'a',
	[KEY_R] = ATL_KEYCODE_A + 'r' - 'a',
	[KEY_T] = ATL_KEYCODE_A + 't' - 'a',
	[KEY_Y] = ATL_KEYCODE_A + 'y' - 'a',
	[KEY_U] = ATL_KEYCODE_A + 'u' - 'a',
	[KEY_I] = ATL_KEYCODE_A + 'i' - 'a',
	[KEY_O] = ATL_KEYCODE_A + 'o' - 'a',
	[KEY_P] = ATL_KEYCODE_A + 'p' - 'a',
	[KEY_LEFTBRACE] = ATL_KEYCODE_LEFT_BRACKET,
	[KEY_RIGHTBRACE] = ATL_KEYCODE_RIGHT_BRACKET,
	[KEY_ENTER] = ATL_KEYCODE_ENTER,
	[KEY_LEFTCTRL] = ATL_KEYCODE_CTRL_LEFT,
	[KEY_A] = ATL_KEYCODE_A,
	[KEY_S] = ATL_KEYCODE_A + 's' - 'a',
	[KEY_D] = ATL_KEYCODE_A + 'd' - 'a',
	[KEY_F] = ATL_KEYCODE_A + 'f' - 'a',
	[KEY_G] = ATL_KEYCODE_A + 'g' - 'a',
	[KEY_H] = ATL_KEYCODE_A + 'h' - 'a',
	[KEY_J] = ATL_KEYCODE_A + 'j' - 'a',
	[KEY_K] = ATL_KEYCODE_A + 'k' - 'a',
	[KEY_L] = ATL_KEYCODE_A + 'l' - 'a',
	[KEY_SEMICOLON] = ATL_KEYCODE_SEMICOLON,
	[KEY_APOSTROPHE] = ATL_KEYCODE_APOSTROPHE,
	[KEY_GRAVE] = ATL_KEYCODE_GRAVE,
	[KEY_LEFTSHIFT] = ATL_KEYCODE_SHIFT_LEFT,
	[KEY_BACKSLASH] = ATL_KEYCODE_BACKSLASH,
	[KEY_Z] = ATL_KEYCODE_A + 'z' - 'a',
	[KEY_X] = ATL_KEYCODE_A + 'x' - 'a',
	[KEY_C] = ATL_KEYCODE_A + 'c' - 'a',
	[KEY_V] = ATL_KEYCODE_A + 'v' - 'a',
	[KEY_B] = ATL_KEYCODE_A + 'b' - 'a',
	[KEY_N] = ATL_KEYCODE_A + 'n' - 'a',
	[KEY_M] = ATL_KEYCODE_A + 'm' - 'a',
	[KEY_COMMA] = ATL_KEYCODE_COMMA,
	[KEY_DOT] = ATL_KEYCODE_PERIOD,
	[KEY_SLASH] = ATL_KEYCODE_SLASH,
	[KEY_RIGHTSHIFT] = ATL_KEYCODE_SHIFT_RIGHT,
	[KEY_KPASTERISK] = ATL_KEYCODE_NUMPAD_MULTIPLY,
	[KEY_LEFTALT] = ATL_KEYCODE_ALT_LEFT,
	[KEY_SPACE] = ATL_KEYCODE_SPACE,
	[KEY_CAPSLOCK] = ATL_KEYCODE_CAPS_LOCK,
	[KEY_F1] = ATL_KEYCODE_F1,
	[KEY_F2] = ATL_KEYCODE_F1 + 1,
	[KEY_F3] = ATL_KEYCODE_F1 + 2,
	[KEY_F4] = ATL_KEYCODE_F1 + 3,
	[KEY_F5] = ATL_KEYCODE_F1 + 4,
	[KEY_F6] = ATL_KEYCODE_F1 + 5,
	[KEY_F7] = ATL_KEYCODE_F1 + 6,
	[KEY_F8] = ATL_KEYCODE_F1 + 7,
	[KEY_F9] = ATL_KEYCODE_F1 + 8,
	[KEY_F10] = ATL_KEYCODE_F1 + 9,
	[KEY_NUMLOCK] = ATL_KEYCODE_NUM_LOCK,
	[KEY_SCROLLLOCK] = ATL_KEYCODE_SCROLL_LOCK,
	[KEY_KP7] = ATL_KEYCODE_NUMPAD_0 + 7,
	[KEY_KP8] = ATL_KEYCODE_NUMPAD_0 + 8,
	[KEY_KP9] = ATL_KEYCODE_NUMPAD_0 + 9,
	[KEY_KPMINUS] = ATL_KEYCODE_NUMPAD_SUBTRACT,
	[KEY_KP4] = ATL_KEYCODE_NUMPAD_0 + 4,
	[KEY_KP5] = ATL_KEYCODE_NUMPAD_0 + 5,
	[KEY_KP6] = ATL_KEYCODE_NUMPAD_0 + 6,
	[KEY_KPPLUS] = ATL_KEYCODE_NUMPAD_ADD,
	[KEY_KP1] = ATL_KEYCODE_NUMPAD_0 + 1,
	[KEY_KP2] = ATL_KEYCODE_NUMPAD_0 + 2,
	[KEY_KP3] = ATL_KEYCODE_NUMPAD_0 + 3,
	[KEY_KP0] = ATL_KEYCODE_NUMPAD_0,
	[KEY_KPDOT] = ATL_KEYCODE_NUMPAD_DOT,
	[KEY_102ND] = ATL_KEYCODE_BACKSLASH,
	[KEY_F11] = ATL_KEYCODE_F1 + 10,
	[KEY_F12] = ATL_KEYCODE_F1 + 11,
	[KEY_KPENTER] = ATL_KEYCODE_NUMPAD_ENTER,
	[KEY_RIGHTCTRL] = ATL_KEYCODE_CTRL_RIGHT,
	[KEY_KPSLASH] = ATL_KEYCODE_NUMPAD_DIVIDE,
	[KEY_SYSRQ] = ATL_KEYCODE_SYSRQ,
	[KEY_RIGHTALT] = ATL_KEYCODE_ALT_RIGHT,
	[KEY_HOME] = ATL_KEYCODE_MOVE_HOME,
	[KEY_UP] = ATL_KEYCODE_DPAD_UP,
	[KEY_PAGEUP] = ATL_KEYCODE_PAGE_UP,
	[KEY_LEFT] = ATL_KEYCODE_DPAD_LEFT,
	[KEY_RIGHT] = ATL_KEYCODE_DPAD_RIGHT,
	[KEY_END] = ATL_KEYCODE_MOVE_END,
	[KEY_DOWN] = ATL_KEYCODE_DPAD_DOWN,
	[KEY_PAGEDOWN] = ATL_KEYCODE_PAGE_DOWN,
	[KEY_INSERT] = ATL_KEYCODE_INSERT,
	[KEY_DELETE] = ATL_KEYCODE_FORWARD_DEL,
	[KEY_MUTE] = ATL_KEYCODE_VOLUME_MUTE,
	[KEY_VOLUMEDOWN] = ATL_KEYCODE_VOLUME_DOWN,
	[KEY_VOLUMEUP] = ATL_KEYCODE_VOLUME_UP,
	[KEY_KPEQUAL] = ATL_KEYCODE_NUMPAD_EQUALS,
	[KEY_PAUSE] = ATL_KEYCODE_BREAK,
	[KEY_KPCOMMA] = ATL_KEYCODE_NUMPAD_COMMA,
	[KEY_LEFTMETA] = ATL_KEYCODE_META_LEFT,
	[KEY_RIGHTMETA] = ATL_KEYCODE_META_RIGHT,
	[KEY_COMPOSE] = ATL_KEYCODE_MENU,
	[KEY_MENU] = ATL_KEYCODE_MENU,
	[KEY_BACK] = ATL_KEYCODE_BACK,
	[KEY_FORWARD] = ATL_KEYCODE_FORWARD,
	[KEY_NEXTSONG] = ATL_KEYCODE_MEDIA_NEXT,
	[KEY_PLAYPAUSE] = ATL_KEYCODE_MEDIA_PLAY_PAUSE,
	[KEY_PREVIOUSSONG] = ATL_KEYCODE_MEDIA_PREVIOUS,
	[KEY_STOPCD] = ATL_KEYCODE_MEDIA_STOP,
	[KEY_SEARCH] = ATL_KEYCODE_SEARCH,
};

#define XKB_OFFSET 8 // of a Wayland or X11 key code over the kernel's

static int android_code(guint keycode)
{
	guint kernel = keycode - XKB_OFFSET;
	return keycode >= XKB_OFFSET && kernel < G_N_ELEMENTS(key_codes) ? key_codes[kernel] : ATL_KEYCODE_UNKNOWN;
}

static int modifier_meta(int code)
{
	switch (code) {
	case ATL_KEYCODE_SHIFT_LEFT:
	case ATL_KEYCODE_SHIFT_RIGHT:
		return ATL_META_SHIFT_ON;
	case ATL_KEYCODE_ALT_LEFT:
	case ATL_KEYCODE_ALT_RIGHT:
		return ATL_META_ALT_ON;
	case ATL_KEYCODE_CTRL_LEFT:
	case ATL_KEYCODE_CTRL_RIGHT:
		return ATL_META_CTRL_ON;
	case ATL_KEYCODE_META_LEFT:
	case ATL_KEYCODE_META_RIGHT:
		return ATL_META_META_ON;
	default:
		return 0;
	}
}

// GDK's state is the one before the event, Android's the one after it
static int android_meta(GdkModifierType state, int code, int action)
{
	int meta = 0;
	if (state & GDK_SHIFT_MASK)
		meta |= ATL_META_SHIFT_ON;
	if (state & GDK_ALT_MASK)
		meta |= ATL_META_ALT_ON;
	if (state & GDK_CONTROL_MASK)
		meta |= ATL_META_CTRL_ON;
	if (state & (GDK_SUPER_MASK | GDK_META_MASK))
		meta |= ATL_META_META_ON;
	if (state & GDK_LOCK_MASK)
		meta |= ATL_META_CAPS_LOCK_ON;
	int own = modifier_meta(code);
	return action == ATL_KEY_DOWN ? meta | own : meta & ~own;
}

struct pressed_key {
	int repeat;
	int64_t down_time;
};

struct window_keys {
	GHashTable *pressed; // by hardware key code, the presses Java got
	bool text_first;     // the capture phase left the last press to a text widget
};

static struct window_keys *keys_of(GtkWindow *window)
{
	return g_object_get_data(G_OBJECT(window), "atl-keys");
}

static bool is_text(GtkWidget *widget)
{
	return GTK_IS_EDITABLE(widget) || GTK_IS_TEXT_VIEW(widget) || (GTK_IS_LABEL(widget) && gtk_label_get_selectable(GTK_LABEL(widget)));
}

// Enter in an EditText is Java's first, but an open composition ends with it
static bool text_takes(GtkWidget *focus, int code)
{
	if (!is_text(focus))
		return false;
	bool enter = code == ATL_KEYCODE_ENTER || code == ATL_KEYCODE_NUMPAD_ENTER;
	return !enter || !g_object_get_data(G_OBJECT(focus), "atl-edit") || g_object_get_data(G_OBJECT(focus), "atl-composing");
}

static GtkWidget *key_root(GtkWindow *window)
{
	GtkWidget *root = is_app_window(GTK_NATIVE(window)) ? gtk_stack_get_visible_child(window_stack((struct ui_window *)window)) : gtk_window_get_child(window);
	return WRAPPER_IS_WIDGET(root) ? root : NULL;
}

gboolean input_key(GtkWindow *window, GtkPropagationPhase phase, guint keyval, guint keycode, GdkModifierType state, int action)
{
	struct window_keys *keys = keys_of(window);
	GtkWidget *focus = gtk_root_get_focus(GTK_ROOT(window));
	int code = android_code(keycode);
	struct pressed_key *pressed = g_hash_table_lookup(keys->pressed, GUINT_TO_POINTER(keycode));
	if (action == ATL_KEY_DOWN) {
		if (phase == GTK_PHASE_CAPTURE) {
			keys->text_first = focus && text_takes(focus, code);
			if (keys->text_first)
				return FALSE;
		} else if (!keys->text_first) {
			return FALSE;
		}
		keys->text_first = false;
	} else if (!pressed) {
		return FALSE;
	}
	GtkWidget *root = key_root(window);
	if (!root)
		return FALSE;

	int64_t now = atl_uptime_ms();
	if (pressed && action == ATL_KEY_DOWN) {
		pressed->repeat++;
	} else if (!pressed) {
		pressed = g_new0(struct pressed_key, 1);
		pressed->down_time = now;
		g_hash_table_insert(keys->pressed, GUINT_TO_POINTER(keycode), pressed);
	}
	int unicode = state & (GDK_CONTROL_MASK | GDK_ALT_MASK | GDK_SUPER_MASK | GDK_META_MASK) ? 0 : (int)gdk_keyval_to_unicode(keyval);
	struct atl_key key = {
		.action = action,
		.code = code,
		.meta = android_meta(state, code, action),
		.unicode = unicode,
		.repeat = action == ATL_KEY_DOWN ? pressed->repeat : 0,
		.down_time = pressed->down_time,
		.time = now,
	};
	if (action == ATL_KEY_UP)
		g_hash_table_remove(keys->pressed, GUINT_TO_POINTER(keycode));
	if (focus)
		edit_flush_report(focus);
	// a handler may close the window
	struct atl_ref *ref = atl_ref_dup(wrapper_widget_ref(WRAPPER_WIDGET(root)));
	bool taken = atl_upcall_key(ref, &key);
	atl_ref_free(ref);
	return taken;
}

static gboolean on_pointer_event(GtkWindow *window, GdkEvent *event)
{
	GtkNative *native = GTK_NATIVE(window);
	// a popover's events pass through its window too
	if (gdk_event_get_surface(event) != gtk_native_get_surface(native))
		return GDK_EVENT_PROPAGATE;
	enum input_pointer what;
	switch (gdk_event_get_event_type(event)) {
	case GDK_BUTTON_PRESS:
	case GDK_BUTTON_RELEASE:
		if (gdk_button_event_get_button(event) != GDK_BUTTON_PRIMARY)
			return GDK_EVENT_PROPAGATE;
		what = gdk_event_get_event_type(event) == GDK_BUTTON_PRESS ? INPUT_POINTER_DOWN : INPUT_POINTER_UP;
		break;
	case GDK_TOUCH_BEGIN:
		what = INPUT_POINTER_DOWN;
		break;
	case GDK_MOTION_NOTIFY:
	case GDK_TOUCH_UPDATE:
		what = INPUT_POINTER_MOVE;
		break;
	case GDK_TOUCH_END:
		what = INPUT_POINTER_UP;
		break;
	case GDK_TOUCH_CANCEL:
	case GDK_GRAB_BROKEN:
		what = INPUT_POINTER_CANCEL;
		break;
	default:
		return GDK_EVENT_PROPAGATE;
	}
	double x = 0, y = 0;
	if (!event_position(native, event, &x, &y) && what != INPUT_POINTER_CANCEL)
		return GDK_EVENT_PROPAGATE;
	bool hidden = gesture.hidden;
	return input_pointer(what, native, gdk_event_get_event_sequence(event), x, y) || (what == INPUT_POINTER_DOWN ? gesture.hidden : hidden);
}

static gboolean on_event(GtkEventController *controller, GdkEvent *event, GtkWindow *window)
{
	GdkEventType type = gdk_event_get_event_type(event);
	GtkPropagationPhase phase = gtk_event_controller_get_propagation_phase(controller);
	if (type == GDK_KEY_PRESS || type == GDK_KEY_RELEASE) {
		if (gdk_event_get_surface(event) != gtk_native_get_surface(GTK_NATIVE(window)))
			return GDK_EVENT_PROPAGATE;
		return input_key(window, phase, gdk_key_event_get_keyval(event), gdk_key_event_get_keycode(event), gdk_event_get_modifier_state(event),
		                 type == GDK_KEY_PRESS ? ATL_KEY_DOWN : ATL_KEY_UP);
	}
	return phase == GTK_PHASE_CAPTURE && on_pointer_event(window, event);
}

static void on_active(GtkWindow *window, GParamSpec *property, struct window_keys *keys)
{
	if (!gtk_window_is_active(window))
		g_hash_table_remove_all(keys->pressed);
}

static void keys_free(gpointer data)
{
	struct window_keys *keys = data;
	g_hash_table_unref(keys->pressed);
	g_free(keys);
}

void input_attach_window(GtkWindow *window)
{
	if (keys_of(window))
		return;
	struct window_keys *keys = g_new0(struct window_keys, 1);
	keys->pressed = g_hash_table_new_full(NULL, NULL, NULL, g_free);
	g_object_set_data_full(G_OBJECT(window), "atl-keys", keys, keys_free);
	g_signal_connect(window, "notify::is-active", G_CALLBACK(on_active), keys);
	GtkPropagationPhase phases[] = {GTK_PHASE_CAPTURE, GTK_PHASE_BUBBLE};
	for (size_t i = 0; i < G_N_ELEMENTS(phases); i++) {
		GtkEventController *controller = gtk_event_controller_legacy_new();
		gtk_event_controller_set_propagation_phase(controller, phases[i]);
		g_signal_connect(controller, "event", G_CALLBACK(on_event), window);
		gtk_widget_add_controller(GTK_WIDGET(window), controller);
	}
}
