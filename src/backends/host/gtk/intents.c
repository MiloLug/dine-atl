#include <gio/gio.h>
#include <stdio.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"
#include "src/slots/host.h"

#include "intents.h"

GVariant *intent_serialize(JNIEnv *env, jobject intent)
{
	if (!intent)
		return NULL;
	jstring action_jstr = jc_get_Intent_action(env, intent);
	jobject component = jc_get_Intent_component(env, intent);
	jstring className_jstr = component ? jc_get_ComponentName_mClass(env, component) : NULL;
	jstring data_jstr = jc_Intent_getDataString(env, intent);

	GVariantBuilder extras_builder;
	g_variant_builder_init(&extras_builder, G_VARIANT_TYPE_VARDICT);
	jobject extras = jc_get_Intent_extras(env, intent);
	jobject extras_key_set = jc_Bundle_keySet(env, extras);
	jobjectArray extras_keys = jc_Set_toArray(env, extras_key_set);
	jsize extras_keys_length = (*env)->GetArrayLength(env, extras_keys);
	jclass parcelable_class = jc_class(env, JC_CLASS_Parcelable);
	for (jint i = 0; i < extras_keys_length && !(*env)->ExceptionCheck(env); i++) {
		jstring key_jstr = (*env)->GetObjectArrayElement(env, extras_keys, i);
		jobject value_jobj = jc_Bundle_get(env, extras, key_jstr);
		if (!key_jstr || !value_jobj)
			continue;
		const char *key = (*env)->GetStringUTFChars(env, key_jstr, NULL);
		if ((*env)->IsInstanceOf(env, value_jobj, _CLASS(key_jstr))) {
			const char *value = (*env)->GetStringUTFChars(env, value_jobj, NULL);
			g_variant_builder_add(&extras_builder, "{sv}", key, g_variant_new_string(value));
			(*env)->ReleaseStringUTFChars(env, value_jobj, value);
		} else if ((*env)->IsInstanceOf(env, value_jobj, parcelable_class)) {
			GVariantBuilder parcel_builder;
			g_variant_builder_init(&parcel_builder, G_VARIANT_TYPE_TUPLE);
			jobject parcel = jc_GVariantBuilderParcel_new(env, _INTPTR(&parcel_builder));
			jc_Parcel_writeParcelable(env, parcel, value_jobj, 0);
			GVariant *parcel_variant = g_variant_builder_end(&parcel_builder);
			g_variant_builder_add(&extras_builder, "{sv}", key, parcel_variant);
			(*env)->DeleteLocalRef(env, parcel);
		} else {
			printf("intent_serialize: skipping non-string, non-parcelable extra: %s\n", key);
		}
		(*env)->ReleaseStringUTFChars(env, key_jstr, key);
		(*env)->DeleteLocalRef(env, key_jstr);
		(*env)->DeleteLocalRef(env, value_jobj);
	}

	const char *action = action_jstr ? (*env)->GetStringUTFChars(env, action_jstr, NULL) : NULL;
	const char *className = className_jstr ? (*env)->GetStringUTFChars(env, className_jstr, NULL) : NULL;
	const char *data = data_jstr ? (*env)->GetStringUTFChars(env, data_jstr, NULL) : NULL;
	const char *dbus_name = g_application_get_application_id(g_application_get_default());
	GVariant *variant = g_variant_new(INTENT_G_VARIANT_TYPE_STRING, action ?: "", className ?: "", data ?: "", &extras_builder, dbus_name);
	if (action_jstr)
		(*env)->ReleaseStringUTFChars(env, action_jstr, action);
	if (className_jstr)
		(*env)->ReleaseStringUTFChars(env, className_jstr, className);
	if (data_jstr)
		(*env)->ReleaseStringUTFChars(env, data_jstr, data);
	return variant;
}

jobject intent_deserialize(JNIEnv *env, jobject context, GVariant *variant)
{
	char *action_copy;
	char *className_copy;
	char *data_copy;
	GVariantIter *extras;
	g_variant_get(variant, INTENT_G_VARIANT_TYPE_STRING, &action_copy, &className_copy, &data_copy, &extras, NULL);
	const char *action = action_copy[0] ? action_copy : NULL;
	const char *className = className_copy[0] ? className_copy : NULL;
	const char *data = data_copy[0] ? data_copy : NULL;

	jobject intent = jc_Intent_new(env);
	jc_set_Intent_action(env, intent, _JSTRING(action));
	if (className)
		jc_Intent_setClassName(env, intent, context, _JSTRING(className));
	if (data)
		jc_set_Intent_data(env, intent, jc_Uri_parse(env, _JSTRING(data)));
	const char *key;
	GVariant *value;
	while (g_variant_iter_loop(extras, "{sv}", &key, &value)) {
		if (g_variant_is_of_type(value, G_VARIANT_TYPE_STRING)) {
			jc_Intent_putExtraCharSequence(env, intent, _JSTRING(key), _JSTRING(g_variant_get_string(value, NULL)));
		} else if (g_variant_is_of_type(value, G_VARIANT_TYPE_INT32)) {
			jc_Intent_putExtraInt(env, intent, _JSTRING(key), g_variant_get_int32(value));
		} else if (g_variant_is_of_type(value, G_VARIANT_TYPE_INT64)) {
			jc_Intent_putExtraLong(env, intent, _JSTRING(key), g_variant_get_int64(value));
		} else if (g_variant_is_of_type(value, G_VARIANT_TYPE_BYTESTRING)) {
			gsize size;
			const int8_t *message = g_variant_get_fixed_array(value, &size, 1);
			jbyteArray bytesMessage = (*env)->NewByteArray(env, size);
			(*env)->SetByteArrayRegion(env, bytesMessage, 0, size, message);
			jc_Intent_putExtraByteArray(env, intent, _JSTRING(key), bytesMessage);
		} else if (g_variant_is_of_type(value, G_VARIANT_TYPE_TUPLE)) {
			GVariantIter parcel_iter;
			g_variant_iter_init(&parcel_iter, value);
			jobject parcel = jc_GVariantIterParcel_new(env, _INTPTR(&parcel_iter));
			jobject class_loader = jc_Context_getClassLoader(env, context);
			jobject parcelable = jc_Parcel_readParcelable(env, parcel, class_loader);
			if ((*env)->ExceptionCheck(env)) {
				(*env)->ExceptionDescribe(env);
				(*env)->ExceptionClear(env);
			}
			jc_Intent_putExtraParcelable(env, intent, _JSTRING(key), parcelable);
			(*env)->DeleteLocalRef(env, parcelable);
			(*env)->DeleteLocalRef(env, parcel);
		}
	}
	g_variant_iter_free(extras);
	g_free(action_copy);
	g_free(className_copy);
	g_free(data_copy);
	return intent;
}

const char *intent_actionname_from_type(int type)
{
	switch (type) {
		case 0:
			return "app.startActivity";
		case 1:
			return "app.startService";
		case 2:
			return "app.sendBroadcast";
		default:
			return NULL;
	}
}

bool host_starts_external_services(void)
{
	GDBusConnection *connection = g_bus_get_sync(G_BUS_TYPE_SESSION, NULL, NULL);
	if (!connection)
		return false;
	g_object_unref(connection);
	return true;
}

// the app's GApplication runs the intent's action (src/main-executable/actions.c)
void host_start_external_service(struct atl_app *app, struct atl_ref *intent_ref)
{
	JNIEnv *env = get_jni_env();
	jobject intent = (jobject)intent_ref;
	GDBusConnection *connection = g_bus_get_sync(G_BUS_TYPE_SESSION, NULL, NULL);
	if (!connection) {
		fprintf(stderr, "host: no session bus for another app's service\n");
		return;
	}
	jstring package_jstr = jc_get_Intent_packageName(env, intent);
	GVariant *variant = intent_serialize(env, intent);
	const char *package = (*env)->GetStringUTFChars(env, package_jstr, NULL);
	char *object_path = g_strdup_printf("/%s", package);
	g_strdelimit(object_path, ".", '/');
	GActionGroup *action_group = G_ACTION_GROUP(g_dbus_action_group_get(connection, package, object_path));
	g_action_group_activate_action(action_group, "startService", variant);
	g_object_unref(action_group);
	g_object_unref(connection);
	g_free(object_path);
	(*env)->ReleaseStringUTFChars(env, package_jstr, package);
	(*env)->DeleteLocalRef(env, package_jstr);
}
