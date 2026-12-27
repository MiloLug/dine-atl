// SPDX-License-Identifier: MIT
#define _GNU_SOURCE
#include <gdk/wayland/gdkwayland.h>
#include <gtk/gtk.h>
#include <jni.h>
#include <linux/input-event-codes.h>
#include <stdbool.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>
#include <wayland-client.h>

#include "defines.h"
#include "generated_headers/android_inputmethodservice_InputMethodService.h"
#include "input-method-unstable-v2-client-protocol.h"
#include "jni_calls.h"
#include "src/shared/keys.h"
#include "util.h"
#include "virtual-keyboard-unstable-v1-client-protocol.h"

extern GtkWidget *window; // the gtk host's app window
#ifdef ATL_HAS_OSK
extern void atlosk_set_visible(gboolean visible); // android_atl_ATLKeyboardDialog.c
#endif

// one input method per seat, so one per process
static struct zwp_input_method_v2 *input_method;
static struct zwp_virtual_keyboard_v1 *virtual_keyboard;
static jobject service;
static uint32_t serial; // the done events so far
static bool active;

// what the events before a done event ask for
static struct {
	bool active;
	bool activated; // also a text field after another without a deactivate
	char *text;
	uint32_t cursor;
	uint32_t anchor;
} pending;

static void on_activate(void *data, struct zwp_input_method_v2 *im)
{
	pending.active = true;
	pending.activated = true;
	g_clear_pointer(&pending.text, g_free);
}

static void on_deactivate(void *data, struct zwp_input_method_v2 *im)
{
	pending.active = false;
}

static void on_surrounding_text(void *data, struct zwp_input_method_v2 *im, const char *text, uint32_t cursor, uint32_t anchor)
{
	g_free(pending.text);
	pending.text = g_strdup(text);
	pending.cursor = cursor;
	pending.anchor = anchor;
}

static void on_text_change_cause(void *data, struct zwp_input_method_v2 *im, uint32_t cause) {}

static void on_content_type(void *data, struct zwp_input_method_v2 *im, uint32_t hint, uint32_t purpose) {}

static void on_done(void *data, struct zwp_input_method_v2 *im)
{
	JNIEnv *env = get_jni_env();
	bool changed = active != pending.active || pending.activated;
	pending.activated = false;
	serial++;
	active = pending.active;

	jbyteArray text = NULL;
	if (pending.text) {
		jsize length = strlen(pending.text);
		text = (*env)->NewByteArray(env, length);
		if (text)
			(*env)->SetByteArrayRegion(env, text, 0, length, (const jbyte *)pending.text);
	}
	if (!(*env)->ExceptionCheck(env))
		jc_InputMethodService_atlActiveChanged(env, service, active, changed, text, pending.cursor, pending.anchor);
	exit_on_exception(env);
	if (text)
		(*env)->DeleteLocalRef(env, text);
}

static void on_unavailable(void *data, struct zwp_input_method_v2 *im)
{
	g_printerr("InputMethodService: another input method has the seat\n");
	zwp_input_method_v2_destroy(im);
	input_method = NULL;
}

static const struct zwp_input_method_v2_listener input_method_listener = {
	.activate = on_activate,
	.deactivate = on_deactivate,
	.surrounding_text = on_surrounding_text,
	.text_change_cause = on_text_change_cause,
	.content_type = on_content_type,
	.done = on_done,
	.unavailable = on_unavailable,
};

struct globals {
	uint32_t input_method; // the registry's names; 0: absent
	uint32_t virtual_keyboard;
};

static void on_global(void *data, struct wl_registry *registry, uint32_t name, const char *interface, uint32_t version)
{
	struct globals *globals = data;
	if (!strcmp(interface, zwp_input_method_manager_v2_interface.name))
		globals->input_method = name;
	else if (!strcmp(interface, zwp_virtual_keyboard_manager_v1_interface.name))
		globals->virtual_keyboard = name;
}

static void on_global_remove(void *data, struct wl_registry *registry, uint32_t name) {}

static const struct wl_registry_listener registry_listener = {on_global, on_global_remove};

// the compositor compiles it: its own rules have the included files
static const char keymap[] =
	"xkb_keymap {\n"
	"xkb_keycodes { include \"evdev+aliases(qwerty)\" };\n"
	"xkb_types { include \"complete\" };\n"
	"xkb_compat { include \"complete\" };\n"
	"xkb_symbols { include \"pc+us+inet(evdev)\" };\n"
	"};\n";

static bool send_keymap(struct zwp_virtual_keyboard_v1 *keyboard)
{
	int fd = memfd_create("keymap", MFD_CLOEXEC);
	if (fd < 0)
		return false;
	bool written = write(fd, keymap, sizeof(keymap)) == sizeof(keymap);
	if (written)
		zwp_virtual_keyboard_v1_keymap(keyboard, WL_KEYBOARD_KEYMAP_FORMAT_XKB_V1, fd, sizeof(keymap));
	close(fd);
	return written;
}

JNIEXPORT jboolean JNICALL Java_android_inputmethodservice_InputMethodService_nativeStart(JNIEnv *env, jobject this)
{
	GdkDisplay *gdk_display = gdk_display_get_default();
	if (service || !GDK_IS_WAYLAND_DISPLAY(gdk_display))
		return false;
	GdkSeat *gdk_seat = gdk_display_get_default_seat(gdk_display);
	if (!gdk_seat)
		return false;
	struct wl_display *display = gdk_wayland_display_get_wl_display(gdk_display);
	struct wl_seat *seat = gdk_wayland_seat_get_wl_seat(gdk_seat);

	// a queue of our own: the roundtrip must not run GTK's events
	struct wl_event_queue *queue = wl_display_create_queue(display);
	struct wl_display *wrapper = wl_proxy_create_wrapper(display);
	wl_proxy_set_queue((struct wl_proxy *)wrapper, queue);
	struct wl_registry *registry = wl_display_get_registry(wrapper);
	wl_proxy_wrapper_destroy(wrapper);
	struct globals globals = {0};
	wl_registry_add_listener(registry, &registry_listener, &globals);
	wl_display_roundtrip_queue(display, queue);
	wl_proxy_set_queue((struct wl_proxy *)registry, NULL); // what it binds gets its events from GTK's loop

	if (globals.input_method) {
		struct zwp_input_method_manager_v2 *manager = wl_registry_bind(registry, globals.input_method, &zwp_input_method_manager_v2_interface, 1);
		service = _REF(this);
		input_method = zwp_input_method_manager_v2_get_input_method(manager, seat);
		zwp_input_method_v2_add_listener(input_method, &input_method_listener, NULL);
		zwp_input_method_manager_v2_destroy(manager);
	}
	if (globals.virtual_keyboard && !virtual_keyboard) {
		struct zwp_virtual_keyboard_manager_v1 *manager = wl_registry_bind(registry, globals.virtual_keyboard, &zwp_virtual_keyboard_manager_v1_interface, 1);
		virtual_keyboard = zwp_virtual_keyboard_manager_v1_create_virtual_keyboard(manager, seat);
		zwp_virtual_keyboard_manager_v1_destroy(manager);
		if (!send_keymap(virtual_keyboard))
			g_clear_pointer(&virtual_keyboard, zwp_virtual_keyboard_v1_destroy);
	}
	wl_registry_destroy(registry);
	wl_event_queue_destroy(queue);
	if (!input_method)
		g_printerr("InputMethodService: the compositor has no zwp_input_method_manager_v2\n");
	return input_method != NULL;
}

JNIEXPORT void JNICALL Java_android_inputmethodservice_InputMethodService_nativeHideHost(JNIEnv *env, jobject this)
{
	if (window)
		gtk_widget_set_visible(window, FALSE);
}

JNIEXPORT void JNICALL Java_android_inputmethodservice_InputMethodService_nativeSetVisible(JNIEnv *env, jobject this, jboolean visible)
{
#ifdef ATL_HAS_OSK
	atlosk_set_visible(visible);
#endif
}

static char *text_from_java(JNIEnv *env, jbyteArray bytes)
{
	jsize length = (*env)->GetArrayLength(env, bytes);
	char *text = g_malloc(length + 1);
	(*env)->GetByteArrayRegion(env, bytes, 0, length, (jbyte *)text);
	text[length] = 0;
	return text;
}

JNIEXPORT void JNICALL Java_android_inputmethodservice_InputMethodService_nativeSend(JNIEnv *env, jclass class, jbyteArray commit, jbyteArray preedit, jint cursor, jint before, jint after)
{
	if (!input_method)
		return;
	if (before || after)
		zwp_input_method_v2_delete_surrounding_text(input_method, before, after);
	if (commit) {
		char *text = text_from_java(env, commit);
		zwp_input_method_v2_commit_string(input_method, text);
		g_free(text);
	}
	if (preedit) {
		char *text = text_from_java(env, preedit);
		zwp_input_method_v2_set_preedit_string(input_method, text, cursor, cursor);
		g_free(text);
	}
	zwp_input_method_v2_commit(input_method, serial);
}

// KEYCODE_A to KEYCODE_Z
static const uint8_t letters[] = {
	KEY_A, KEY_B, KEY_C, KEY_D, KEY_E, KEY_F, KEY_G, KEY_H, KEY_I, KEY_J, KEY_K, KEY_L, KEY_M,
	KEY_N, KEY_O, KEY_P, KEY_Q, KEY_R, KEY_S, KEY_T, KEY_U, KEY_V, KEY_W, KEY_X, KEY_Y, KEY_Z,
};

static uint32_t evdev_key(int key_code)
{
	if (key_code >= ATL_KEYCODE_A && key_code < ATL_KEYCODE_A + (int)G_N_ELEMENTS(letters))
		return letters[key_code - ATL_KEYCODE_A];
	if (key_code == ATL_KEYCODE_0)
		return KEY_0;
	if (key_code > ATL_KEYCODE_0 && key_code <= ATL_KEYCODE_0 + 9)
		return KEY_1 + key_code - ATL_KEYCODE_0 - 1;
	if (key_code >= ATL_KEYCODE_F1 && key_code < ATL_KEYCODE_F1 + 10)
		return KEY_F1 + key_code - ATL_KEYCODE_F1;
	switch (key_code) {
		case ATL_KEYCODE_F1 + 10: return KEY_F11;
		case ATL_KEYCODE_F1 + 11: return KEY_F12;
		case ATL_KEYCODE_DPAD_UP: return KEY_UP;
		case ATL_KEYCODE_DPAD_DOWN: return KEY_DOWN;
		case ATL_KEYCODE_DPAD_LEFT: return KEY_LEFT;
		case ATL_KEYCODE_DPAD_RIGHT: return KEY_RIGHT;
		case ATL_KEYCODE_COMMA: return KEY_COMMA;
		case ATL_KEYCODE_PERIOD: return KEY_DOT;
		case ATL_KEYCODE_TAB: return KEY_TAB;
		case ATL_KEYCODE_SPACE: return KEY_SPACE;
		case ATL_KEYCODE_ENTER: return KEY_ENTER;
		case ATL_KEYCODE_DEL: return KEY_BACKSPACE;
		case ATL_KEYCODE_FORWARD_DEL: return KEY_DELETE;
		case ATL_KEYCODE_GRAVE: return KEY_GRAVE;
		case ATL_KEYCODE_MINUS: return KEY_MINUS;
		case ATL_KEYCODE_EQUALS: return KEY_EQUAL;
		case ATL_KEYCODE_LEFT_BRACKET: return KEY_LEFTBRACE;
		case ATL_KEYCODE_RIGHT_BRACKET: return KEY_RIGHTBRACE;
		case ATL_KEYCODE_BACKSLASH: return KEY_BACKSLASH;
		case ATL_KEYCODE_SEMICOLON: return KEY_SEMICOLON;
		case ATL_KEYCODE_APOSTROPHE: return KEY_APOSTROPHE;
		case ATL_KEYCODE_SLASH: return KEY_SLASH;
		case ATL_KEYCODE_PAGE_UP: return KEY_PAGEUP;
		case ATL_KEYCODE_PAGE_DOWN: return KEY_PAGEDOWN;
		case ATL_KEYCODE_ESCAPE: return KEY_ESC;
		case ATL_KEYCODE_MOVE_HOME: return KEY_HOME;
		case ATL_KEYCODE_MOVE_END: return KEY_END;
		case ATL_KEYCODE_INSERT: return KEY_INSERT;
		case ATL_KEYCODE_SHIFT_LEFT: return KEY_LEFTSHIFT;
		case ATL_KEYCODE_SHIFT_RIGHT: return KEY_RIGHTSHIFT;
		case ATL_KEYCODE_CTRL_LEFT: return KEY_LEFTCTRL;
		case ATL_KEYCODE_CTRL_RIGHT: return KEY_RIGHTCTRL;
		case ATL_KEYCODE_ALT_LEFT: return KEY_LEFTALT;
		case ATL_KEYCODE_ALT_RIGHT: return KEY_RIGHTALT;
		case ATL_KEYCODE_META_LEFT: return KEY_LEFTMETA;
		case ATL_KEYCODE_META_RIGHT: return KEY_RIGHTMETA;
		default: return KEY_RESERVED;
	}
}

JNIEXPORT jboolean JNICALL Java_android_inputmethodservice_InputMethodService_nativeSendKey(JNIEnv *env, jclass class, jint key_code, jint meta_state, jboolean down)
{
	uint32_t key = evdev_key(key_code);
	if (!virtual_keyboard || key == KEY_RESERVED)
		return false;
	// xkb's real modifiers: Shift, Control, Mod1 and Mod4 are bits 0, 2, 3 and 6
	uint32_t modifiers = (meta_state & ATL_META_SHIFT_ON ? 1 << 0 : 0) | (meta_state & ATL_META_CTRL_ON ? 1 << 2 : 0)
		| (meta_state & ATL_META_ALT_ON ? 1 << 3 : 0) | (meta_state & ATL_META_META_ON ? 1 << 6 : 0);
	uint32_t time = g_get_monotonic_time() / 1000;
	if (down)
		zwp_virtual_keyboard_v1_modifiers(virtual_keyboard, modifiers, 0, 0, 0);
	zwp_virtual_keyboard_v1_key(virtual_keyboard, time, key, down ? WL_KEYBOARD_KEY_STATE_PRESSED : WL_KEYBOARD_KEY_STATE_RELEASED);
	if (!down)
		zwp_virtual_keyboard_v1_modifiers(virtual_keyboard, 0, 0, 0, 0);
	return true;
}
