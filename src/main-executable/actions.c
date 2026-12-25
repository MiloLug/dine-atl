/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>

#include "src/api-impl-jni/util.h"
#include "src/backends/host/gtk/intents.h"
#include "src/backends/ui/gtk/gtk_ui.h"
#include "src/shared/app.h"
#include "jni_calls.h"

#include "actions.h"

// a start that names nothing or isn't allowed is the caller's error; any other exception is the app's
static void start_returned(JNIEnv *env)
{
	jthrowable exception = (*env)->ExceptionOccurred(env);
	if (!exception)
		return;
	(*env)->ExceptionClear(env);
	bool refused = (*env)->IsInstanceOf(env, exception, jc_class(env, JC_CLASS_ActivityNotFoundException))
	            || (*env)->IsInstanceOf(env, exception, jc_class(env, JC_CLASS_SecurityException));
	(*env)->Throw(env, exception);
	if (refused)
		clear_app_exception(env);
	else
		exit_on_exception(env);
}

static void run_action(GSimpleAction *action, GVariant *tuple, gpointer data)
{
	if (!host_app || !host_app->running)
		return;
	const char *name = g_action_get_name(G_ACTION(action));
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 16); // the main loop's callbacks run in the base JNI frame, which never pops
	jobject application = atl_app_application(env, host_app);
	jobject intent = intent_deserialize(env, application, tuple);
	exit_on_exception(env);
	if (g_str_equal(name, "startActivity")) {
		jc_Context_startActivity(env, application, intent);
		start_returned(env);
	} else if (g_str_equal(name, "startService")) {
		jc_Context_startService(env, application, intent);
		start_returned(env);
	} else { // runs the app's receivers before it returns
		jc_Context_sendBroadcast(env, application, intent);
		exit_on_exception(env);
	}
	(*env)->PopLocalFrame(env, NULL);
}

void actions_add(GApplication *application)
{
	static const GActionEntry entries[] = {
		{"startActivity", run_action, INTENT_TUPLE, NULL, NULL},
		{"startService", run_action, INTENT_TUPLE, NULL, NULL},
		{"sendBroadcast", run_action, INTENT_TUPLE, NULL, NULL},
	};
	g_action_map_add_action_entries(G_ACTION_MAP(application), entries, G_N_ELEMENTS(entries), NULL);
}
