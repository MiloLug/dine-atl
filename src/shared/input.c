/* SPDX-License-Identifier: MIT */
#include <stddef.h>
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"
#include "src/slots/loop.h"

#include "app.h"
#include "input.h"
#include "upcall.h"

#define SOURCE_KEYBOARD     0x101
#define SOURCE_TOUCHSCREEN  0x1002
#define VIRTUAL_KEYBOARD    (-1)
#define KEY_FLAG_CANCELED   0x20

/* Backends call these from posted code or toolkit callbacks, in the Android thread's base JNI
 * frame, which never pops: each frees its local refs. */

static jobject motion_event_new(JNIEnv *env, const struct atl_touch *touch)
{
	jint ids[ATL_POINTERS_MAX];
	jfloat positions[ATL_POINTERS_MAX * 4]; // x, y, raw x, raw y; the window's origin is the screen's
	for (int i = 0; i < touch->count; i++) {
		const struct atl_pointer *pointer = &touch->pointers[i];
		ids[i] = pointer->id;
		positions[i * 4] = positions[i * 4 + 2] = pointer->x;
		positions[i * 4 + 1] = positions[i * 4 + 3] = pointer->y;
	}
	jintArray id_array = (*env)->NewIntArray(env, touch->count);
	if (!id_array)
		return NULL;
	(*env)->SetIntArrayRegion(env, id_array, 0, touch->count, ids);
	jfloatArray position_array = (*env)->NewFloatArray(env, touch->count * 4);
	if (!position_array)
		return NULL;
	(*env)->SetFloatArrayRegion(env, position_array, 0, touch->count * 4, positions);
	return jc_MotionEvent_new_pointers(env, SOURCE_TOUCHSCREEN, touch->action, (jlong)touch->down_time, (jlong)touch->time,
	                                   id_array, position_array);
}

// one of ATLInput's static methods
typedef jboolean input_entry(JNIEnv *env, jobject root, jobject event);

// event: NULL when Java didn't make it
static bool call_entry(JNIEnv *env, input_entry *entry, jobject root, jobject event)
{
	if (clear_app_exception(env) || !event)
		return false;
	jboolean handled = entry(env, root, event);
	if (clear_app_exception(env))
		return false;
	return handled;
}

static bool touch_call(struct atl_ref *root, const struct atl_touch *touch, input_entry *entry)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 8);
	jobject root_obj = (*env)->NewLocalRef(env, (jobject)root);
	bool handled = root_obj && call_entry(env, entry, root_obj, motion_event_new(env, touch));
	(*env)->PopLocalFrame(env, NULL);
	return handled;
}

bool atl_upcall_touch(struct atl_ref *root, const struct atl_touch *touch)
{
	return touch_call(root, touch, jc_ATLInput_touch);
}

struct posted_touch {
	struct atl_ref *root;
	struct atl_touch touch;
};

static void deliver_posted(void *data)
{
	struct posted_touch *posted = data;
	touch_call(posted->root, &posted->touch, jc_ATLInput_touchPosted);
	atl_ref_free(posted->root);
	free(posted);
}

void atl_upcall_touch_posted(struct atl_app *app, struct atl_ref *root, const struct atl_touch *touch)
{
	struct posted_touch *posted = malloc(sizeof(*posted));
	posted->root = atl_ref_dup(root);
	posted->touch = *touch;
	if (!loop_main_post(atl_app_loop(app), deliver_posted, posted)) {
		atl_ref_free(posted->root);
		free(posted);
	}
}

// the character Android's Generic.kcm gives: '\n' for Enter, none for the other control keys but Tab
static int key_character(int unicode)
{
	if (unicode == '\r')
		return '\n';
	if ((unicode < 0x20 && unicode != '\t' && unicode != '\n') || unicode == 0x7f)
		return 0;
	return unicode;
}

bool atl_upcall_key(struct atl_ref *root, const struct atl_key *key)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 8);
	jobject root_obj = (*env)->NewLocalRef(env, (jobject)root);
	bool handled = false;
	if (root_obj) {
		jobject event = jc_KeyEvent_new(env, (jlong)key->down_time, (jlong)key->time, key->action, key->code,
		                                key->repeat, key->meta, VIRTUAL_KEYBOARD, 0,
		                                key->canceled ? KEY_FLAG_CANCELED : 0, SOURCE_KEYBOARD);
		if (event)
			jc_set_KeyEvent_unicodeValue(env, event, key_character(key->unicode));
		handled = call_entry(env, jc_ATLInput_key, root_obj, event);
	}
	(*env)->PopLocalFrame(env, NULL);
	return handled;
}

void atl_upcall_scrolled(struct atl_ref *view, int x, int y)
{
	JNIEnv *env = get_jni_env();
	jobject view_obj = (*env)->NewLocalRef(env, (jobject)view);
	if (!view_obj) // collected; its node goes with the finalizer's free
		return;
	jc_View_atlScrolled(env, view_obj, x, y);
	clear_app_exception(env);
	(*env)->DeleteLocalRef(env, view_obj);
}

// a weak view ref for a call that takes no event: each frees its local refs
static jobject view_local(JNIEnv *env, struct atl_ref *view)
{
	return (*env)->NewLocalRef(env, (jobject)view);
}

void atl_upcall_edit_report(struct atl_ref *view, const struct atl_edit_report *report)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 8);
	jobject view_obj = view_local(env, view);
	if (view_obj) {
		jstring prev = utf8_to_jstring(env, report->prev);
		jstring text = !(*env)->ExceptionCheck(env) ? utf8_to_jstring(env, report->text) : NULL;
		if (!(*env)->ExceptionCheck(env))
			jc_EditText_atlEdited(env, view_obj, prev, report->prev_start, report->prev_end, text, report->start, report->end,
			                      (jint)report->seq);
		clear_app_exception(env);
	}
	(*env)->PopLocalFrame(env, NULL);
}

void atl_upcall_edit_action(struct atl_ref *view)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 4);
	jobject view_obj = view_local(env, view);
	if (view_obj) {
		jc_EditText_atlEditorAction(env, view_obj);
		clear_app_exception(env);
	}
	(*env)->PopLocalFrame(env, NULL);
}

void atl_upcall_edit_focus(struct atl_ref *view, bool focused, bool keyboard)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 4);
	jobject view_obj = view_local(env, view);
	if (view_obj) {
		jc_EditText_atlToolkitFocus(env, view_obj, focused, keyboard);
		clear_app_exception(env);
	}
	(*env)->PopLocalFrame(env, NULL);
}

// a sequence's lead byte: 4-byte sequences are a surrogate pair in UTF-16
static int utf8_units(unsigned char lead)
{
	return lead >= 0xF0 ? 2 : 1;
}

static int utf8_size(unsigned char lead)
{
	return lead >= 0xF0 ? 4 : lead >= 0xE0 ? 3 : lead >= 0xC0 ? 2 : 1;
}

size_t atl_utf8_offset(const char *text, int utf16)
{
	size_t offset = 0;
	while (utf16 > 0 && text[offset]) {
		utf16 -= utf8_units(text[offset]);
		offset += utf8_size(text[offset]);
	}
	return offset;
}

int atl_utf16_length(const char *text, size_t bytes)
{
	int length = 0;
	for (size_t offset = 0; offset < bytes && text[offset]; offset += utf8_size(text[offset]))
		length += utf8_units(text[offset]);
	return length;
}

uint16_t *atl_utf16_from_utf8(const char *text, size_t bytes, size_t *len)
{
	uint16_t *units = malloc((bytes ?: 1) * sizeof(*units));
	*len = 0;
	for (size_t offset = 0; offset < bytes && text[offset];) {
		const unsigned char *bytes_at = (const unsigned char *)text + offset;
		int size = utf8_size(*bytes_at);
		uint32_t c = size == 1 ? *bytes_at : *bytes_at & (0x7F >> size);
		for (int i = 1; i < size; i++)
			c = c << 6 | (bytes_at[i] & 0x3F);
		if (c >= 0x10000) {
			units[(*len)++] = 0xD800 + ((c - 0x10000) >> 10);
			units[(*len)++] = 0xDC00 + ((c - 0x10000) & 0x3FF);
		} else {
			units[(*len)++] = c;
		}
		offset += size;
	}
	return units;
}
