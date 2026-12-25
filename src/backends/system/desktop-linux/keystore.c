/* SPDX-License-Identifier: MIT */
#include <inttypes.h>
#include <libsecret/secret.h>
#include <pthread.h>
#include <stdio.h>
#include <string.h>

#include "src/slots/system.h"

// created: ms since 1970; older items lack it
static SecretSchema schema_of(const char *pkg)
{
	return (SecretSchema){
		.name = pkg,
		.flags = SECRET_SCHEMA_NONE,
		.attributes = {{"alias", SECRET_SCHEMA_ATTRIBUTE_STRING}, {"created", SECRET_SCHEMA_ATTRIBUTE_STRING}},
	};
}

static bool failed(const char *what, GError *error)
{
	if (!error)
		return false;
	fprintf(stderr, "system: keystore %s: %s\n", what, error->message);
	g_error_free(error);
	return true;
}

static char *created_of(gpointer item)
{
	GHashTable *attributes = secret_retrievable_get_attributes(item);
	char *created = g_strdup(g_hash_table_lookup(attributes, "created"));
	g_hash_table_unref(attributes);
	return created;
}

static bool store(const SecretSchema *schema, const char *alias, const char *created, SecretValue *value)
{
	GError *error = NULL;
	char *label = g_strdup_printf("%s: %s", schema->name, alias);
	secret_password_store_binary_sync(schema, SECRET_COLLECTION_DEFAULT, label, value, NULL, &error, "alias", alias, "created", created, NULL);
	g_free(label);
	return !failed("put", error);
}

static bool search(const SecretSchema *schema, const char *alias, SecretSearchFlags flags, GList **items)
{
	GError *error = NULL;
	*items = secret_password_search_sync(schema, SECRET_SEARCH_ALL | flags, NULL, &error, "alias", alias, NULL);
	return !failed("put", error);
}

// attributes as secret_password_clear_sync's; created NULL: every item of the alias
static bool clear(const SecretSchema *schema, const char *alias, const char *created)
{
	GError *error = NULL;
	secret_password_clear_sync(schema, NULL, &error, "alias", alias, created ? "created" : NULL, created, NULL);
	return !failed("put", error);
}

// the alias's items, unlocked; false when one stays locked
static bool unlocked_items(const SecretSchema *schema, const char *alias, GList **items)
{
	if (!search(schema, alias, SECRET_SEARCH_UNLOCK, items))
		return false;
	for (GList *l = *items; l; l = l->next) {
		if (SECRET_IS_ITEM(l->data) && secret_item_get_locked(l->data)) {
			fprintf(stderr, "system: keystore put: %s has an item in a locked collection\n", alias);
			g_list_free_full(*items, g_object_unref);
			return false;
		}
	}
	return true;
}

/* False leaves a single dated old item as it was. An undated one goes with the new item, as only the
 * alias names it: when storing again fails, both are lost. Of several, some may be gone already. */
static bool replace(const SecretSchema *schema, const char *alias, const char *created, SecretValue *value)
{
	GList *old;
	if (!unlocked_items(schema, alias, &old))
		return false;
	if (!store(schema, alias, created, value)) {
		g_list_free_full(old, g_object_unref);
		return false;
	}
	bool cleared = true, undated = false;
	for (GList *l = old; l; l = l->next) {
		char *old_created = created_of(l->data);
		undated = undated || !old_created;
		if (old_created && strcmp(old_created, created))
			cleared = clear(schema, alias, old_created) && cleared;
		g_free(old_created);
	}
	g_list_free_full(old, g_object_unref);
	if (undated) {
		cleared = clear(schema, alias, NULL) && cleared;
		if (!store(schema, alias, created, value))
			return false;
	}
	// what counts is whether an old item is left; without an answer, whether the clears went well
	GList *items;
	bool others = !cleared;
	if (search(schema, alias, 0, &items)) {
		others = false;
		for (GList *l = items; l; l = l->next) {
			char *found = created_of(l->data);
			others = others || g_strcmp0(found, created);
			g_free(found);
		}
		g_list_free_full(items, g_object_unref);
	}
	if (others) {
		fprintf(stderr, "system: keystore put: an old item of %s stays\n", alias);
		clear(schema, alias, created);
	}
	return !others;
}

bool system_keystore_put(const char *pkg, const char *alias, const void *blob, size_t len)
{
	static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER; // two puts would each find the other's item
	SecretSchema schema = schema_of(pkg);
	SecretValue *value = secret_value_new(blob, len, "application/octet-stream");
	pthread_mutex_lock(&lock);
	char created[24];
	snprintf(created, sizeof(created), "%" PRId64, g_get_real_time() / 1000);
	bool done = replace(&schema, alias, created, value);
	pthread_mutex_unlock(&lock);
	secret_value_unref(value);
	return done;
}

enum system_keystore_found system_keystore_get(const char *pkg, const char *alias, void **blob, size_t *len,
                                               int64_t *created_ms)
{
	SecretSchema schema = schema_of(pkg);
	GError *error = NULL;
	GList *items = secret_password_search_sync(&schema, SECRET_SEARCH_UNLOCK | SECRET_SEARCH_LOAD_SECRETS, NULL, &error,
	                                           "alias", alias, NULL);
	if (failed("get", error))
		return SYSTEM_KEYSTORE_FAILED;
	if (!items)
		return SYSTEM_KEYSTORE_ABSENT;
	SecretRetrievable *item = items->data;
	SecretValue *value = secret_retrievable_retrieve_secret_sync(item, NULL, &error);
	enum system_keystore_found found = SYSTEM_KEYSTORE_FAILED;
	if (!failed("get", error) && value) {
		gsize length;
		const gchar *bytes = secret_value_get(value, &length);
		*blob = g_memdup2(bytes, length ? length : 1);
		*len = length;
		GHashTable *attributes = secret_retrievable_get_attributes(item);
		const char *created = g_hash_table_lookup(attributes, "created");
		*created_ms = created ? g_ascii_strtoll(created, NULL, 10) : -1;
		g_hash_table_unref(attributes);
		found = SYSTEM_KEYSTORE_FOUND;
	}
	if (value)
		secret_value_unref(value);
	g_list_free_full(items, g_object_unref);
	return found;
}

bool system_keystore_delete(const char *pkg, const char *alias)
{
	SecretSchema schema = schema_of(pkg);
	GError *error = NULL;
	secret_password_clear_sync(&schema, NULL, &error, "alias", alias, NULL);
	return !failed("delete", error);
}

bool system_keystore_aliases(const char *pkg, char ***aliases, size_t *n)
{
	SecretSchema schema = schema_of(pkg);
	GError *error = NULL;
	GList *items = secret_password_search_sync(&schema, SECRET_SEARCH_ALL, NULL, &error, NULL);
	if (failed("aliases", error))
		return false;
	*aliases = malloc((g_list_length(items) + 1) * sizeof(**aliases));
	if (!*aliases)
		abort();
	*n = 0;
	for (GList *l = items; l; l = l->next) {
		GHashTable *attributes = secret_retrievable_get_attributes(l->data);
		const char *alias = g_hash_table_lookup(attributes, "alias");
		bool seen = false;
		for (size_t i = 0; alias && i < *n; i++)
			seen = seen || !strcmp((*aliases)[i], alias);
		if (alias && !seen)
			(*aliases)[(*n)++] = strdup(alias);
		g_hash_table_unref(attributes);
	}
	g_list_free_full(items, g_object_unref);
	return true;
}

bool system_keystore_clear(const char *pkg)
{
	SecretSchema schema = schema_of(pkg);
	GError *error = NULL;
	secret_password_clear_sync(&schema, NULL, &error, NULL);
	return !failed("clear", error);
}
