/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <string.h>
#include <time.h>

#include "src/backends/none_log.h"
#include "src/slots/system.h"

// the process's own store: keys live until it ends
struct entry {
	char *pkg, *alias;
	void *blob;
	size_t len;
	int64_t created_ms;
};

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct entry *entries; // under lock, as the rest
static size_t n_entries, cap_entries;

static int64_t now_ms(void)
{
	struct timespec now;
	clock_gettime(CLOCK_REALTIME, &now);
	return (int64_t)now.tv_sec * 1000 + now.tv_nsec / 1000000;
}

static struct entry *find(const char *pkg, const char *alias)
{
	for (size_t i = 0; i < n_entries; i++) {
		if (!strcmp(entries[i].pkg, pkg) && !strcmp(entries[i].alias, alias))
			return &entries[i];
	}
	return NULL;
}

static void drop(struct entry *entry)
{
	free(entry->pkg);
	free(entry->alias);
	free(entry->blob);
	*entry = entries[--n_entries];
}

bool system_keystore_put(const char *pkg, const char *alias, const void *blob, size_t len)
{
	static atomic_bool logged;
	none_log_once(&logged, "system", "keystore put");
	void *copy = malloc(len ? len : 1);
	if (!copy)
		abort();
	memcpy(copy, blob, len);
	pthread_mutex_lock(&lock);
	struct entry *entry = find(pkg, alias);
	if (entry) {
		free(entry->blob);
	} else {
		if (n_entries == cap_entries) {
			cap_entries = cap_entries ? 2 * cap_entries : 8;
			entries = realloc(entries, cap_entries * sizeof(*entries));
			if (!entries)
				abort();
		}
		entry = &entries[n_entries++];
		entry->pkg = strdup(pkg);
		entry->alias = strdup(alias);
	}
	entry->blob = copy;
	entry->len = len;
	entry->created_ms = now_ms();
	pthread_mutex_unlock(&lock);
	return true;
}

enum system_keystore_found system_keystore_get(const char *pkg, const char *alias, void **blob, size_t *len,
                                               int64_t *created_ms)
{
	static atomic_bool logged;
	none_log_once(&logged, "system", "keystore get");
	pthread_mutex_lock(&lock);
	struct entry *entry = find(pkg, alias);
	if (entry) {
		*blob = malloc(entry->len ? entry->len : 1);
		if (!*blob)
			abort();
		memcpy(*blob, entry->blob, entry->len);
		*len = entry->len;
		*created_ms = entry->created_ms;
	}
	pthread_mutex_unlock(&lock);
	return entry ? SYSTEM_KEYSTORE_FOUND : SYSTEM_KEYSTORE_ABSENT;
}

bool system_keystore_delete(const char *pkg, const char *alias)
{
	static atomic_bool logged;
	none_log_once(&logged, "system", "keystore delete");
	pthread_mutex_lock(&lock);
	struct entry *entry = find(pkg, alias);
	if (entry)
		drop(entry);
	pthread_mutex_unlock(&lock);
	return true;
}

bool system_keystore_aliases(const char *pkg, char ***aliases, size_t *n)
{
	static atomic_bool logged;
	none_log_once(&logged, "system", "keystore aliases");
	pthread_mutex_lock(&lock);
	*aliases = malloc((n_entries ? n_entries : 1) * sizeof(**aliases));
	if (!*aliases)
		abort();
	*n = 0;
	for (size_t i = 0; i < n_entries; i++) {
		if (!strcmp(entries[i].pkg, pkg))
			(*aliases)[(*n)++] = strdup(entries[i].alias);
	}
	pthread_mutex_unlock(&lock);
	return true;
}

bool system_keystore_clear(const char *pkg)
{
	static atomic_bool logged;
	none_log_once(&logged, "system", "keystore clear");
	pthread_mutex_lock(&lock);
	for (size_t i = n_entries; i > 0; i--) {
		if (!strcmp(entries[i - 1].pkg, pkg))
			drop(&entries[i - 1]);
	}
	pthread_mutex_unlock(&lock);
	return true;
}
