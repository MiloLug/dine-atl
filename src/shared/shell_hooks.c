#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>

#include "shell_hooks.h"

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static bool test; // under lock, as the rest
static char **schemes;
static int n_schemes;
static bool files;
static char calls[ATL_TEST_SHELL_LOG];
static size_t calls_len;
static bool calls_overflow;

// under lock
static void log_call(const char *what, const char *a, const char *b)
{
	if (calls_overflow)
		return;
	size_t room = sizeof(calls) - calls_len;
	int len = snprintf(calls + calls_len, room, "%s %s%s%s\n", what, a, b ? " " : "", b ? b : "");
	if ((size_t)len >= room)
		calls_overflow = true;
	else
		calls_len += len;
}

// under lock
static void clear_schemes(void)
{
	for (int i = 0; i < n_schemes; i++)
		free(schemes[i]);
	free(schemes);
	schemes = NULL;
	n_schemes = 0;
}

bool atl_shell_opens_scheme(const char *scheme)
{
	pthread_mutex_lock(&lock);
	bool on_test = test, opens = false;
	for (int i = 0; on_test && i < n_schemes; i++)
		opens = opens || !strcasecmp(schemes[i], scheme);
	pthread_mutex_unlock(&lock);
	return on_test ? opens : shell_opens_scheme(scheme);
}

void atl_shell_open_uri(struct atl_app *app, const char *uri)
{
	pthread_mutex_lock(&lock);
	bool on_test = test;
	if (on_test)
		log_call("links open", uri, NULL);
	pthread_mutex_unlock(&lock);
	if (!on_test)
		shell_open_uri(app, uri);
}

bool atl_shell_opens_files(void)
{
	pthread_mutex_lock(&lock);
	bool on_test = test, opens = files;
	pthread_mutex_unlock(&lock);
	return on_test ? opens : shell_opens_files();
}

void atl_shell_open_file(struct atl_app *app, const char *path, const char *mime)
{
	pthread_mutex_lock(&lock);
	bool on_test = test;
	if (on_test)
		log_call("files open", path, mime ? mime : "null");
	pthread_mutex_unlock(&lock);
	if (!on_test)
		shell_open_file(app, path, mime);
}

void atl_test_shell_set(bool on)
{
	pthread_mutex_lock(&lock);
	test = on;
	clear_schemes();
	files = false;
	calls_len = 0;
	calls_overflow = false;
	pthread_mutex_unlock(&lock);
}

void atl_test_shell_opens(const char *const *list, int n, bool opens_files)
{
	char **copy = malloc((n + 1) * sizeof(*copy));
	for (int i = 0; i < n; i++)
		copy[i] = strdup(list[i]);
	pthread_mutex_lock(&lock);
	clear_schemes();
	schemes = copy;
	n_schemes = n;
	files = opens_files;
	pthread_mutex_unlock(&lock);
}

void atl_test_shell_take_log(char *out, size_t size)
{
	pthread_mutex_lock(&lock);
	snprintf(out, size, "%.*s%s", (int)calls_len, calls, calls_overflow ? "overflow\n" : "");
	calls_len = 0;
	calls_overflow = false;
	pthread_mutex_unlock(&lock);
}
