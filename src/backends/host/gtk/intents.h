/* SPDX-License-Identifier: MIT */
#ifndef HOST_GTK_INTENTS_H
#define HOST_GTK_INTENTS_H

#include <gio/gio.h>
#include <jni.h>

/* Intents as the D-Bus tuple of doc/DBusIntentApi.md. */
#define INTENT_TUPLE "(sssa{sv}s)"

/* The intent's tuple, floating; NULL for a NULL intent. Of the extras only strings and Parcelables go
 * along. A Parcelable that throws gives NULL with its exception pending. */
GVariant *intent_serialize(JNIEnv *env, jobject intent);
/* A new Intent, a local ref, from a tuple, its class in context's package; NULL with an exception
 * pending. An extra that can't be read is left out. */
jobject intent_deserialize(JNIEnv *env, jobject context, GVariant *tuple);
/* The action, with a notification's prefix, that starts an intent of a PendingIntent's type (0: an
 * activity, 1: a service, 2: a broadcast); NULL for another type. */
const char *intent_actionname_from_type(int type);
/* The object path of the application with that id, for g_free. */
char *intent_object_path(const char *application_id);

#endif
