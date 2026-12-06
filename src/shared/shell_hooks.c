#include <pthread.h>
#include <stdarg.h>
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
static bool shares;
static char calls[ATL_TEST_SHELL_LOG];
static size_t calls_len;
static bool calls_overflow;

// under lock; a line
static void log_call(const char *format, ...)
{
	if (calls_overflow)
		return;
	size_t room = sizeof(calls) - calls_len;
	va_list args;
	va_start(args, format);
	int len = vsnprintf(calls + calls_len, room, format, args);
	va_end(args);
	if ((size_t)len >= room)
		calls_overflow = true;
	else
		calls_len += len;
}

// a value kept on its line; the caller frees it
static char *one_line(const char *value)
{
	if (!value)
		value = "null";
	size_t len = 0;
	for (const char *c = value; *c; c++)
		len += *c == '\n' || *c == '\\' ? 2 : 1;
	char *escaped = malloc(len + 1), *out = escaped;
	if (!escaped)
		abort();
	for (const char *c = value; *c; c++) {
		if (*c == '\n' || *c == '\\')
			*out++ = '\\';
		*out++ = *c == '\n' ? 'n' : *c;
	}
	*out = '\0';
	return escaped;
}

// under lock; the values one_line'd
static void log_values(const char *what, int n, ...)
{
	char *line = NULL;
	size_t size = 0;
	FILE *out = open_memstream(&line, &size);
	if (!out)
		abort();
	fputs(what, out);
	va_list args;
	va_start(args, n);
	for (int i = 0; i < n; i++) {
		char *value = one_line(va_arg(args, const char *));
		fprintf(out, " %s", value);
		free(value);
	}
	va_end(args);
	fclose(out);
	log_call("%s\n", line);
	free(line);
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
		log_values("links open", 1, uri);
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
		log_values("files open", 2, path, mime);
	pthread_mutex_unlock(&lock);
	if (!on_test)
		shell_open_file(app, path, mime);
}

bool atl_shell_shares(void)
{
	pthread_mutex_lock(&lock);
	bool on_test = test, answer = shares;
	pthread_mutex_unlock(&lock);
	return on_test ? answer : shell_shares();
}

void atl_shell_share(struct atl_app *app, const struct shell_share *share)
{
	pthread_mutex_lock(&lock);
	bool on_test = test;
	if (on_test) {
		log_values("share subject", 1, share->subject);
		for (int i = 0; i < share->n_files; i++)
			log_values("share file", 3, share->files[i].path, share->files[i].mime, share->files[i].name);
		log_values("share text", 1, share->text);
	}
	pthread_mutex_unlock(&lock);
	if (!on_test)
		shell_share(app, share);
}

void atl_test_shell_set(bool on)
{
	pthread_mutex_lock(&lock);
	test = on;
	clear_schemes();
	files = false;
	shares = false;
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

void atl_test_shell_shares(bool on)
{
	pthread_mutex_lock(&lock);
	shares = on;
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
