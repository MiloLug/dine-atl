#include <inttypes.h>
#include <libsecret/secret.h>
#include <stdio.h>
#include <string.h>

#include "src/slots/system.h"

/* A schema per package, named as the gtk build's app id: items without "created" still match by
 * schema and alias. */
static SecretSchema schema_of(const char *pkg)
{
	return (SecretSchema){pkg, SECRET_SCHEMA_NONE,
	                      {{"alias", SECRET_SCHEMA_ATTRIBUTE_STRING}, {"created", SECRET_SCHEMA_ATTRIBUTE_STRING}, {NULL, 0}}};
}

static bool failed(const char *what, GError *error)
{
	if (!error)
		return false;
	fprintf(stderr, "system: keystore %s: %s\n", what, error->message);
	g_error_free(error);
	return true;
}

bool system_keystore_put(const char *pkg, const char *alias, const void *blob, size_t len)
{
	SecretSchema schema = schema_of(pkg);
	GError *error = NULL;
	// a store replaces only an item of the same attributes, and "created" differs each time
	secret_password_clear_sync(&schema, NULL, &error, "alias", alias, NULL);
	if (failed("put", error))
		return false;
	char created[24];
	snprintf(created, sizeof(created), "%" PRId64, g_get_real_time() / 1000);
	SecretValue *value = secret_value_new((const gchar *)blob, len, "encoded");
	secret_password_store_binary_sync(&schema, NULL, alias, value, NULL, &error, "alias", alias, "created", created,
	                                  NULL);
	secret_value_unref(value);
	return !failed("put", error);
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
