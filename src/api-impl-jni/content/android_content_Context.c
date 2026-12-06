#define _GNU_SOURCE

#include <gio/gio.h>
#include <string.h>

#include "unifiedpush-connector.h"
#include "unifiedpush-distributor.h"

#include "../defines.h"
#include "../util.h"

#include "../generated_headers/android_content_Context.h"

#include "android_content_Context.h"

static void on_bus_acquired(GDBusConnection *connection, const char *name, gpointer user_data)
{
	Connector1 *connector1 = user_data;
	g_dbus_interface_skeleton_export(G_DBUS_INTERFACE_SKELETON(connector1),
	                                 connection, "/org/unifiedpush/Connector", NULL);
}

static gboolean on_new_endpoint(Connector1 *connector, GDBusMethodInvocation *invocation, gpointer user_data)
{
	GVariant *parameters = g_dbus_method_invocation_get_parameters(invocation);
	char *token;
	g_variant_get_child(parameters, 0, "s", &token);
	char *endpoint;
	g_variant_get_child(parameters, 1, "s", &endpoint);
	connector1_complete_new_endpoint(connector, invocation);

	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 16); // D-Bus calls it from the base JNI frame
	jobject intent = (*env)->NewObject(env, handle_cache.intent.class, handle_cache.intent.constructor);
	_SET_OBJ_FIELD(intent, "action", "Ljava/lang/String;", _JSTRING("org.unifiedpush.android.connector.NEW_ENDPOINT"));
	(*env)->CallObjectMethod(env, intent, handle_cache.intent.putExtraCharSequence, _JSTRING("token"), _JSTRING(token));
	(*env)->CallObjectMethod(env, intent, handle_cache.intent.putExtraCharSequence, _JSTRING("endpoint"), _JSTRING(endpoint));
	g_free(token);
	g_free(endpoint);

	jobject context = (*env)->CallObjectMethod(env, (jobject)user_data, _METHOD_OF((jobject)user_data, "getApplication", "()Landroid/app/Application;"));
	(*env)->CallVoidMethod(env, context, handle_cache.context.sendBroadcast, intent);
	exit_on_exception(env);
	(*env)->PopLocalFrame(env, NULL);
	return TRUE;
}

static gboolean on_message(Connector1 *connector, GDBusMethodInvocation *invocation, gpointer user_data)
{
	GVariant *parameters = g_dbus_method_invocation_get_parameters(invocation);
	char *token;
	g_variant_get_child(parameters, 0, "s", &token);
	gsize size;
	GVariant *message_variant = g_variant_get_child_value(parameters, 1);
	const int8_t *message = g_variant_get_fixed_array(message_variant, &size, 1);
	connector1_complete_message(connector, invocation);

	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 16); // D-Bus calls it from the base JNI frame
	jobject intent = (*env)->NewObject(env, handle_cache.intent.class, handle_cache.intent.constructor);
	_SET_OBJ_FIELD(intent, "action", "Ljava/lang/String;", _JSTRING("org.unifiedpush.android.connector.MESSAGE"));
	(*env)->CallObjectMethod(env, intent, handle_cache.intent.putExtraCharSequence, _JSTRING("token"), _JSTRING(token));
	g_free(token);
	jbyteArray bytesMessage = (*env)->NewByteArray(env, size);
	(*env)->SetByteArrayRegion(env, bytesMessage, 0, size, message);
	g_variant_unref(message_variant);
	(*env)->CallObjectMethod(env, intent, handle_cache.intent.putExtraByteArray, _JSTRING("bytesMessage"), bytesMessage);

	jobject context = (*env)->CallObjectMethod(env, (jobject)user_data, _METHOD_OF((jobject)user_data, "getApplication", "()Landroid/app/Application;"));
	(*env)->CallVoidMethod(env, context, handle_cache.context.sendBroadcast, intent);
	exit_on_exception(env);
	(*env)->PopLocalFrame(env, NULL);
	return TRUE;
}

// the callbacks' user_data: the app (ATLLoadedApp), a global ref kept for the process's life
JNIEXPORT void JNICALL Java_android_content_Context_nativeExportUnifiedPush(JNIEnv *env, jclass this, jstring application_jstr, jobject app)
{
	const char *application = (*env)->GetStringUTFChars(env, application_jstr, NULL);

	jobject record = _REF(app);
	Connector1 *connector1 = connector1_skeleton_new();
	g_signal_connect(connector1, "handle-new-endpoint", G_CALLBACK(on_new_endpoint), record);
	g_signal_connect(connector1, "handle-message", G_CALLBACK(on_message), record);
	g_bus_own_name(G_BUS_TYPE_SESSION, application, G_BUS_NAME_OWNER_FLAGS_NONE,
	               on_bus_acquired, NULL, NULL, connector1, NULL);
	(*env)->ReleaseStringUTFChars(env, application_jstr, application);
}

JNIEXPORT void JNICALL Java_android_content_Context_nativeRegisterUnifiedPush(JNIEnv *env, jclass this, jstring token_jstr, jstring application_jstr)
{
	const char *token = (*env)->GetStringUTFChars(env, token_jstr, NULL);
	const char *application = (*env)->GetStringUTFChars(env, application_jstr, NULL);

	GDBusConnection *connection = g_bus_get_sync(G_BUS_TYPE_SESSION, NULL, NULL);
	Distributor1 *distributor1 = distributor1_proxy_new_sync(connection, 0, "org.unifiedpush.Distributor.kde", "/org/unifiedpush/Distributor", NULL, NULL);
	GError *error = NULL;
	distributor1_call_register(distributor1, application, token, "", NULL, NULL, &error);
	if (error) {
		printf("nativeRegisterUnifiedPush: error=%s\n", error->message);
		g_error_free(error);
	}
	g_object_unref(distributor1);
	g_object_unref(connection);

	(*env)->ReleaseStringUTFChars(env, token_jstr, token);
	(*env)->ReleaseStringUTFChars(env, application_jstr, application);
}
