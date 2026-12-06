#ifndef HOST_GTK_INTENTS_H
#define HOST_GTK_INTENTS_H

#include <gio/gio.h>
#include <jni.h>

/* doc/DBusIntentApi.md */

#define INTENT_G_VARIANT_TYPE_STRING "(sssa{sv}s)" // (action, className, data, extras, sender_dbus_name)
GVariant *intent_serialize(JNIEnv *env, jobject intent);
/* context: the app whose classes the intent names */
jobject intent_deserialize(JNIEnv *env, jobject context, GVariant *variant);
const char *intent_actionname_from_type(int type);

#endif
