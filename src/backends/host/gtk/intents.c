/* SPDX-License-Identifier: MIT */
#include <stdio.h>
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/util.h"
#include "src/slots/host.h"
#include "jni_calls.h"

#include "intents.h"

// takes over string; empty for NULL; NULL with an exception pending
static GVariant *string_variant(JNIEnv *env, jstring string)
{
	char *utf8 = jstring_to_utf8(env, string);
	if (!utf8 && (*env)->ExceptionCheck(env))
		return NULL;
	GVariant *variant = g_variant_new_string(utf8 ? utf8 : "");
	free(utf8);
	(*env)->DeleteLocalRef(env, string);
	return variant;
}

// NULL for an extra of another type, or with a Parcelable's exception pending
static GVariant *extra_variant(JNIEnv *env, jobject value)
{
	if ((*env)->IsInstanceOf(env, value, jc_class(env, JC_CLASS_String)))
		return string_variant(env, (*env)->NewLocalRef(env, value));
	if (!(*env)->IsInstanceOf(env, value, jc_class(env, JC_CLASS_Parcelable)))
		return NULL;
	GVariantBuilder builder;
	g_variant_builder_init(&builder, G_VARIANT_TYPE_TUPLE);
	jobject parcel = jc_GVariantBuilderParcel_new(env, _INTPTR(&builder));
	jc_Parcel_writeParcelable(env, parcel, value, 0);
	(*env)->DeleteLocalRef(env, parcel);
	if ((*env)->ExceptionCheck(env)) {
		g_variant_builder_clear(&builder);
		return NULL;
	}
	return g_variant_builder_end(&builder);
}

// stops at an exception, which stays pending
static void add_extras(JNIEnv *env, GVariantBuilder *extras, jobject bundle)
{
	jobject keys = jc_Bundle_keySet(env, bundle);
	jobjectArray array = jc_Set_toArray(env, keys);
	(*env)->DeleteLocalRef(env, keys);
	int n = (*env)->GetArrayLength(env, array);
	for (int i = 0; i < n && !(*env)->ExceptionCheck(env); i++) {
		jstring key = (*env)->GetObjectArrayElement(env, array, i);
		jobject value = key ? jc_Bundle_get(env, bundle, key) : NULL;
		GVariant *variant = value ? extra_variant(env, value) : NULL;
		if (variant) {
			char *key_utf8 = jstring_to_utf8(env, key);
			if (!key_utf8 && (*env)->ExceptionCheck(env)) {
				g_variant_unref(variant);
				break;
			}
			g_variant_builder_add(extras, "{sv}", key_utf8, variant);
			free(key_utf8);
		}
		(*env)->DeleteLocalRef(env, value);
		(*env)->DeleteLocalRef(env, key);
	}
	(*env)->DeleteLocalRef(env, array);
}

GVariant *intent_serialize(JNIEnv *env, jobject intent)
{
	if (!intent)
		return NULL;
	jobject component = jc_get_Intent_component(env, intent);
	jstring class_name = component ? jc_get_ComponentName_mClass(env, component) : NULL;
	(*env)->DeleteLocalRef(env, component);

	GVariantBuilder extras;
	g_variant_builder_init(&extras, G_VARIANT_TYPE_VARDICT);
	jobject bundle = jc_get_Intent_extras(env, intent);
	if (bundle)
		add_extras(env, &extras, bundle);
	(*env)->DeleteLocalRef(env, bundle);
	if ((*env)->ExceptionCheck(env)) {
		(*env)->DeleteLocalRef(env, class_name);
		g_variant_builder_clear(&extras);
		return NULL;
	}

	jstring action = jc_get_Intent_action(env, intent), data = jc_Intent_getDataString(env, intent);
	GVariant *texts[] = {string_variant(env, action), string_variant(env, class_name), string_variant(env, data)};
	if ((*env)->ExceptionCheck(env)) {
		for (int i = 0; i < 3; i++)
			g_clear_pointer(&texts[i], g_variant_unref);
		g_variant_builder_clear(&extras);
		return NULL;
	}
	const char *sender = g_application_get_application_id(g_application_get_default());
	return g_variant_new("(@s@s@sa{sv}s)", texts[0], texts[1], texts[2], &extras, sender ? sender : "");
}

// what putExtra returned, the intent, or NULL
static jobject put_named(JNIEnv *env, jobject context, jobject intent, jstring name, GVariant *value)
{
	jobject same = NULL;
	if (g_variant_is_of_type(value, G_VARIANT_TYPE_STRING)) {
		jstring string = utf8_to_jstring(env, g_variant_get_string(value, NULL));
		if (string)
			same = jc_Intent_putExtraCharSequence(env, intent, name, string);
		(*env)->DeleteLocalRef(env, string);
	} else if (g_variant_is_of_type(value, G_VARIANT_TYPE_INT32)) {
		same = jc_Intent_putExtraInt(env, intent, name, g_variant_get_int32(value));
	} else if (g_variant_is_of_type(value, G_VARIANT_TYPE_INT64)) {
		same = jc_Intent_putExtraLong(env, intent, name, g_variant_get_int64(value));
	} else if (g_variant_is_of_type(value, G_VARIANT_TYPE_BYTESTRING)) {
		gsize length;
		const jbyte *bytes = g_variant_get_fixed_array(value, &length, 1);
		jbyteArray array = (*env)->NewByteArray(env, length);
		if (array) {
			(*env)->SetByteArrayRegion(env, array, 0, length, bytes);
			same = jc_Intent_putExtraByteArray(env, intent, name, array);
		}
		(*env)->DeleteLocalRef(env, array);
	} else if (g_variant_is_of_type(value, G_VARIANT_TYPE_TUPLE)) {
		GVariantIter iter;
		g_variant_iter_init(&iter, value);
		jobject loader = jc_Context_getClassLoader(env, context);
		jobject parcel = jc_GVariantIterParcel_new(env, _INTPTR(&iter));
		jobject parcelable = jc_Parcel_readParcelable(env, parcel, loader);
		if (parcelable && !(*env)->ExceptionCheck(env))
			same = jc_Intent_putExtraParcelable(env, intent, name, parcelable);
		(*env)->DeleteLocalRef(env, parcelable);
		(*env)->DeleteLocalRef(env, parcel);
		(*env)->DeleteLocalRef(env, loader);
	}
	return same;
}

static void put_extra(JNIEnv *env, jobject context, jobject intent, const char *key, GVariant *value)
{
	jstring name = utf8_to_jstring(env, key);
	jobject same = name ? put_named(env, context, intent, name, value) : NULL;
	if ((*env)->ExceptionCheck(env)) {
		fprintf(stderr, "intent: can't read the extra %s:\n", key);
		(*env)->ExceptionDescribe(env);
		(*env)->ExceptionClear(env);
	}
	(*env)->DeleteLocalRef(env, same);
	(*env)->DeleteLocalRef(env, name);
}

jobject intent_deserialize(JNIEnv *env, jobject context, GVariant *tuple)
{
	const char *action, *class_name, *data;
	GVariantIter *extras;
	g_variant_get(tuple, "(&s&s&sa{sv}&s)", &action, &class_name, &data, &extras, NULL);
	jobject intent = jc_Intent_new(env);
	if (intent && *action) {
		jstring string = utf8_to_jstring(env, action);
		if (string)
			jc_set_Intent_action(env, intent, string);
		(*env)->DeleteLocalRef(env, string);
	}
	if (*class_name && !(*env)->ExceptionCheck(env)) {
		jstring string = utf8_to_jstring(env, class_name);
		if (string)
			(*env)->DeleteLocalRef(env, jc_Intent_setClassName(env, intent, context, string));
		(*env)->DeleteLocalRef(env, string);
	}
	if (*data && !(*env)->ExceptionCheck(env)) {
		jstring string = utf8_to_jstring(env, data);
		jobject uri = string ? jc_Uri_parse(env, string) : NULL;
		if (uri)
			jc_set_Intent_data(env, intent, uri);
		(*env)->DeleteLocalRef(env, uri);
		(*env)->DeleteLocalRef(env, string);
	}
	const char *key;
	GVariant *value;
	while (!(*env)->ExceptionCheck(env) && g_variant_iter_next(extras, "{&sv}", &key, &value)) {
		put_extra(env, context, intent, key, value);
		g_variant_unref(value);
	}
	g_variant_iter_free(extras);
	return intent;
}

const char *intent_actionname_from_type(int type)
{
	static const char *const names[] = {"app.startActivity", "app.startService", "app.sendBroadcast"};
	return type >= 0 && type < (int)G_N_ELEMENTS(names) ? names[type] : NULL;
}

char *intent_object_path(const char *application_id)
{
	char *path = g_strconcat("/", application_id, NULL);
	return g_strcanon(path, G_CSET_A_2_Z G_CSET_a_2_z G_CSET_DIGITS "_/", '/');
}

bool host_starts_external_services(void)
{
	GDBusConnection *bus = g_bus_get_sync(G_BUS_TYPE_SESSION, NULL, NULL);
	if (!bus)
		return false;
	g_object_unref(bus);
	return true;
}

void host_start_external_service(struct atl_app *app, struct atl_ref *ref)
{
	JNIEnv *env = get_jni_env();
	jobject intent = (jobject)ref;
	jobject component = jc_get_Intent_component(env, intent);
	jstring package_name = component ? jc_get_ComponentName_mPackage(env, component) : jc_get_Intent_packageName(env, intent);
	(*env)->DeleteLocalRef(env, component);
	char *package = jstring_to_utf8(env, package_name);
	(*env)->DeleteLocalRef(env, package_name);
	if (!package && (*env)->ExceptionCheck(env))
		return;
	GDBusConnection *bus = package && g_application_id_is_valid(package) ? g_bus_get_sync(G_BUS_TYPE_SESSION, NULL, NULL) : NULL;
	GVariant *tuple = bus ? intent_serialize(env, intent) : NULL; // a Parcelable's exception goes to the caller
	if (tuple) {
		char *path = intent_object_path(package);
		GVariantBuilder parameters;
		g_variant_builder_init(&parameters, G_VARIANT_TYPE("av"));
		g_variant_builder_add(&parameters, "v", tuple);
		g_dbus_connection_call(bus, package, path, "org.freedesktop.Application", "ActivateAction",
		                       g_variant_new("(sava{sv})", "startService", &parameters, NULL), NULL, G_DBUS_CALL_FLAGS_NONE, -1, NULL,
		                       NULL, NULL);
		g_free(path);
	}
	g_clear_object(&bus);
	free(package);
}
