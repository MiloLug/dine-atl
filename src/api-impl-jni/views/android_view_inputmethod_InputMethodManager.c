// SPDX-License-Identifier: MIT
#include <gtk/gtk.h>

#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_view_inputmethod_InputMethodManager.h"
#include "src/api-impl-jni/util.h"
#include "src/shared/input.h"
#include "jni_calls.h"

/* The app's one GTK input method context, for a view whose InputConnection isn't a GtkText's. */

// android.text.InputType
#define CLASS_MASK              0x0000000f
#define CLASS_NUMBER            0x00000002
#define CLASS_PHONE             0x00000003
#define VARIATION_MASK          0x00000ff0
#define NUMBER_PASSWORD         0x00000010
#define NUMBER_FLAG_DECIMAL     0x00002000
#define TEXT_URI                0x00000010
#define TEXT_EMAIL              0x00000020
#define TEXT_PERSON_NAME        0x00000060
#define TEXT_PASSWORD           0x00000080
#define TEXT_VISIBLE_PASSWORD   0x00000090
#define TEXT_WEB_EMAIL          0x000000d0
#define TEXT_WEB_PASSWORD       0x000000e0
#define TEXT_FLAG_CHARACTERS    0x00001000
#define TEXT_FLAG_WORDS         0x00002000
#define TEXT_FLAG_SENTENCES     0x00004000
#define TEXT_FLAG_AUTO_CORRECT  0x00008000
#define TEXT_FLAG_NO_SUGGESTION 0x00080000

#define SURROUNDING_LENGTH 512 // UTF-16 units on each side of the cursor
#define SHOW_RETRY_MS      100
#define SHOW_TRIES         30

static struct {
	GtkIMContext *context;
	GtkEventController *keys; // on the window of the connected view, a ref
	jobject connection;       // a global ref; NULL: none
	guint show_source;        // asks again for the keyboard
	int tries;
	bool shown;               // the toolkit took the request
} im;

static char *surrounding(JNIEnv *env, bool after)
{
	jobject text = after ? jc_InputConnection_getTextAfterCursor(env, im.connection, SURROUNDING_LENGTH, 0)
	                     : jc_InputConnection_getTextBeforeCursor(env, im.connection, SURROUNDING_LENGTH, 0);
	if (clear_app_exception(env))
		text = NULL;
	jstring string = text ? jc_CharSequence_toString(env, text) : NULL;
	if (clear_app_exception(env))
		string = NULL;
	char *utf8 = jstring_to_utf8(env, string);
	clear_app_exception(env);
	return utf8 ?: strdup("");
}

static void on_commit(GtkIMContext *context, const char *text, gpointer data)
{
	if (!im.connection)
		return;
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 4); // GTK calls it from the base JNI frame
	jstring string = utf8_to_jstring(env, text);
	if (string)
		jc_InputConnection_commitText(env, im.connection, string, 1);
	clear_app_exception(env);
	(*env)->PopLocalFrame(env, NULL);
}

static gboolean on_retrieve_surrounding(GtkIMContext *context, gpointer data)
{
	if (!im.connection)
		return FALSE;
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 8);
	char *before = surrounding(env, false), *after = surrounding(env, true);
	(*env)->PopLocalFrame(env, NULL);
	char *text = g_strconcat(before, after, NULL);
	gtk_im_context_set_surrounding_with_selection(context, text, -1, strlen(before), strlen(before));
	g_free(text);
	free(before);
	free(after);
	return TRUE;
}

// GTK counts characters from the cursor, Android UTF-16 units on each side of it
static gboolean on_delete_surrounding(GtkIMContext *context, int offset, int count, gpointer data)
{
	if (!im.connection || offset > 0 || offset + count < 0)
		return FALSE;
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 8);
	char *before = surrounding(env, false), *after = surrounding(env, true);
	size_t length = strlen(before);
	const char *from = before + length;
	for (int i = 0; i < -offset && from > before; i++)
		from = g_utf8_prev_char(from);
	const char *to = after;
	for (int i = 0; i < offset + count && *to; i++)
		to = g_utf8_next_char(to);
	jc_InputConnection_deleteSurroundingText(env, im.connection, atl_utf16_length(from, before + length - from), atl_utf16_length(after, to - after));
	clear_app_exception(env);
	free(before);
	free(after);
	(*env)->PopLocalFrame(env, NULL);
	return TRUE;
}

static GtkInputPurpose purpose(int type)
{
	int variation = type & VARIATION_MASK;
	switch (type & CLASS_MASK) {
	case CLASS_NUMBER:
		return variation == NUMBER_PASSWORD ? GTK_INPUT_PURPOSE_PIN : type & NUMBER_FLAG_DECIMAL ? GTK_INPUT_PURPOSE_NUMBER : GTK_INPUT_PURPOSE_DIGITS;
	case CLASS_PHONE:
		return GTK_INPUT_PURPOSE_PHONE;
	case 1: // TYPE_CLASS_TEXT
		break;
	default:
		return GTK_INPUT_PURPOSE_FREE_FORM;
	}
	switch (variation) {
	case TEXT_URI:
		return GTK_INPUT_PURPOSE_URL;
	case TEXT_EMAIL:
	case TEXT_WEB_EMAIL:
		return GTK_INPUT_PURPOSE_EMAIL;
	case TEXT_PERSON_NAME:
		return GTK_INPUT_PURPOSE_NAME;
	case TEXT_PASSWORD:
	case TEXT_VISIBLE_PASSWORD:
	case TEXT_WEB_PASSWORD:
		return GTK_INPUT_PURPOSE_PASSWORD;
	default:
		return GTK_INPUT_PURPOSE_FREE_FORM;
	}
}

static GtkInputHints hints(int type)
{
	GtkInputHints hints = GTK_INPUT_HINT_NONE;
	if ((type & CLASS_MASK) != 1)
		return hints;
	if (type & TEXT_FLAG_CHARACTERS)
		hints |= GTK_INPUT_HINT_UPPERCASE_CHARS;
	else if (type & TEXT_FLAG_WORDS)
		hints |= GTK_INPUT_HINT_UPPERCASE_WORDS;
	else if (type & TEXT_FLAG_SENTENCES)
		hints |= GTK_INPUT_HINT_UPPERCASE_SENTENCES;
	if (type & TEXT_FLAG_AUTO_CORRECT)
		hints |= GTK_INPUT_HINT_SPELLCHECK;
	if (type & TEXT_FLAG_NO_SUGGESTION)
		hints |= GTK_INPUT_HINT_NO_SPELLCHECK;
	if (purpose(type) == GTK_INPUT_PURPOSE_PASSWORD)
		hints |= GTK_INPUT_HINT_PRIVATE | GTK_INPUT_HINT_NO_SPELLCHECK;
	return hints;
}

static void disconnect(JNIEnv *env)
{
	g_clear_handle_id(&im.show_source, g_source_remove);
	im.shown = false;
	if (!im.connection)
		return;
	gtk_im_context_focus_out(im.context);
	gtk_im_context_reset(im.context);
	gtk_im_context_set_client_widget(im.context, NULL);
	GtkWidget *window = gtk_event_controller_get_widget(im.keys);
	if (window)
		gtk_widget_remove_controller(window, im.keys);
	g_clear_object(&im.keys);
	_UNREF(im.connection);
	im.connection = NULL;
}

JNIEXPORT jboolean JNICALL Java_android_view_inputmethod_InputMethodManager_native_1connect(JNIEnv *env, jclass class, jlong widget, jobject connection, jint input_type)
{
	disconnect(env);
	GtkWidget *view = GTK_WIDGET(_PTR(widget));
	GtkRoot *window = gtk_widget_get_root(view);
	if (!window)
		return false;
	if (!im.context) {
		im.context = gtk_im_multicontext_new();
		gtk_im_context_set_use_preedit(im.context, FALSE);
		g_signal_connect(im.context, "commit", G_CALLBACK(on_commit), NULL);
		g_signal_connect(im.context, "retrieve-surrounding", G_CALLBACK(on_retrieve_surrounding), NULL);
		g_signal_connect(im.context, "delete-surrounding", G_CALLBACK(on_delete_surrounding), NULL);
	}
	im.connection = _REF(connection);
	g_object_set(im.context, "input-purpose", purpose(input_type), "input-hints", hints(input_type), NULL);
	gtk_im_context_set_client_widget(im.context, view);
	// ahead of input.c's controller, which is older: a key that types no text goes on to Java
	im.keys = g_object_ref(gtk_event_controller_key_new());
	gtk_event_controller_set_propagation_phase(im.keys, GTK_PHASE_CAPTURE);
	gtk_event_controller_key_set_im_context(GTK_EVENT_CONTROLLER_KEY(im.keys), im.context);
	gtk_widget_add_controller(GTK_WIDGET(window), im.keys);
	gtk_im_context_focus_in(im.context);
	return true;
}

// a text-input client can ask only after the compositor's enter event, which may come after the app's request
static gboolean show_again(gpointer data)
{
	im.shown = gtk_im_context_activate_osk(im.context, NULL);
	if (!im.shown && --im.tries > 0)
		return G_SOURCE_CONTINUE;
	im.show_source = 0;
	return G_SOURCE_REMOVE;
}

JNIEXPORT jboolean JNICALL Java_android_view_inputmethod_InputMethodManager_native_1show(JNIEnv *env, jclass class)
{
	if (!im.connection)
		return false;
	g_clear_handle_id(&im.show_source, g_source_remove);
	im.shown = gtk_im_context_activate_osk(im.context, NULL);
	if (im.shown)
		return true;
	im.tries = SHOW_TRIES;
	im.show_source = g_timeout_add(SHOW_RETRY_MS, show_again, NULL);
	return false;
}

JNIEXPORT jboolean JNICALL Java_android_view_inputmethod_InputMethodManager_native_1shown(JNIEnv *env, jclass class)
{
	return im.shown;
}

JNIEXPORT void JNICALL Java_android_view_inputmethod_InputMethodManager_native_1disconnect(JNIEnv *env, jclass class)
{
	disconnect(env);
}
