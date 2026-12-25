/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>

#include "shell_hooks.h"
#include "upcall.h"

#define MAX_WAITING 8
#define TOKEN_TAG (UINT64_C(0xd19e) << 48) // the backends' tokens count from 1

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static bool test; // under lock, as the rest
static char **test_schemes;
static int n_test_schemes;
static bool test_files, test_shares;
static uint64_t waiting[MAX_WAITING]; // oldest first
static int n_waiting;
static uint64_t last_token;
static char calls[ATL_TEST_SHELL_LOG + 1];
static size_t calls_length;
static bool overflow;

static bool on_test(void)
{
	pthread_mutex_lock(&lock);
	bool on = test;
	pthread_mutex_unlock(&lock);
	return on;
}

static void set_schemes(const char *const *schemes, int n)
{
	for (int i = 0; i < n_test_schemes; i++)
		free(test_schemes[i]);
	free(test_schemes);
	test_schemes = calloc(n + 1, sizeof(*test_schemes));
	if (!test_schemes)
		abort();
	for (int i = 0; i < n; i++) {
		test_schemes[i] = strdup(schemes[i]);
		if (!test_schemes[i])
			abort();
	}
	n_test_schemes = n;
}

static void put_value(FILE *line, const char *value)
{
	for (const char *c = value ? value : "null"; *c; c++) {
		if (*c == '\n')
			fputs("\\n", line);
		else if (*c == '\\')
			fputs("\\\\", line);
		else
			putc(*c, line);
	}
}

/* One call's line or lines, built with put_* and logged whole by log_end. */
struct entry {
	FILE *stream;
	char *text;
	size_t length;
};

static FILE *log_begin(struct entry *entry)
{
	entry->stream = open_memstream(&entry->text, &entry->length);
	if (!entry->stream)
		abort();
	return entry->stream;
}

static void log_end(struct entry *entry)
{
	fclose(entry->stream);
	pthread_mutex_lock(&lock);
	const char *line = entry->text;
	while (*line && !overflow) {
		size_t length = strchr(line, '\n') + 1 - line;
		if (calls_length + length > ATL_TEST_SHELL_LOG) {
			overflow = true;
		} else {
			memcpy(calls + calls_length, line, length);
			calls_length += length;
			line += length;
		}
	}
	pthread_mutex_unlock(&lock);
	free(entry->text);
}

bool atl_shell_opens_scheme(const char *scheme)
{
	pthread_mutex_lock(&lock);
	bool on = test, opens = false;
	for (int i = 0; on && i < n_test_schemes; i++)
		opens |= !strcasecmp(test_schemes[i], scheme);
	pthread_mutex_unlock(&lock);
	return on ? opens : shell_opens_scheme(scheme);
}

void atl_shell_open_uri(struct atl_app *app, const char *uri)
{
	if (!on_test()) {
		shell_open_uri(app, uri);
		return;
	}
	struct entry entry;
	FILE *line = log_begin(&entry);
	fputs("links open ", line);
	put_value(line, uri);
	putc('\n', line);
	log_end(&entry);
}

bool atl_shell_opens_files(void)
{
	pthread_mutex_lock(&lock);
	bool on = test, opens = test_files;
	pthread_mutex_unlock(&lock);
	return on ? opens : shell_opens_files();
}

void atl_shell_open_file(struct atl_app *app, const char *path, const char *mime)
{
	if (!on_test()) {
		shell_open_file(app, path, mime);
		return;
	}
	struct entry entry;
	FILE *line = log_begin(&entry);
	fputs("files open ", line);
	put_value(line, path);
	putc(' ', line);
	put_value(line, mime);
	putc('\n', line);
	log_end(&entry);
}

bool atl_shell_shares(void)
{
	pthread_mutex_lock(&lock);
	bool on = test, shares = test_shares;
	pthread_mutex_unlock(&lock);
	return on ? shares : shell_shares();
}

void atl_shell_share(struct atl_app *app, const struct shell_share *share)
{
	if (!on_test()) {
		shell_share(app, share);
		return;
	}
	struct entry entry;
	FILE *lines = log_begin(&entry);
	fputs("share subject ", lines);
	put_value(lines, share->subject);
	for (int i = 0; i < share->n_files; i++) {
		fputs("\nshare file ", lines);
		put_value(lines, share->files[i].path);
		putc(' ', lines);
		put_value(lines, share->files[i].mime);
		putc(' ', lines);
		put_value(lines, share->files[i].name);
	}
	fputs("\nshare text ", lines);
	put_value(lines, share->text);
	putc('\n', lines);
	log_end(&entry);
}

void atl_shell_pick(struct atl_app *app, uint64_t request, enum shell_pick_kind kind, const char *const *mimes, int n_mimes,
                    const char *name, bool multiple)
{
	if (!on_test()) {
		shell_pick(app, request, kind, mimes, n_mimes, name, multiple);
		return;
	}
	struct entry entry;
	FILE *line = log_begin(&entry);
	fputs(kind == SHELL_PICK_CREATE ? "pick create " : "pick open ", line);
	for (int i = 0; i < n_mimes; i++) {
		if (i)
			putc(',', line);
		put_value(line, mimes[i]);
	}
	if (!n_mimes)
		put_value(line, NULL);
	putc(' ', line);
	put_value(line, name);
	fputs(multiple ? " multiple\n" : " one\n", line);
	log_end(&entry);

	pthread_mutex_lock(&lock);
	bool waits = test && n_waiting < MAX_WAITING;
	if (waits)
		waiting[n_waiting++] = request;
	pthread_mutex_unlock(&lock);
	if (!waits)
		atl_upcall_shell_picked(request, NULL, 0);
}

void atl_shell_release(uint64_t token)
{
	uint64_t number = token - TOKEN_TAG;
	pthread_mutex_lock(&lock);
	bool ours = number && number <= last_token;
	pthread_mutex_unlock(&lock);
	if (!ours) {
		shell_release(token);
		return;
	}
	struct entry entry;
	fprintf(log_begin(&entry), "release %llu\n", (unsigned long long)number);
	log_end(&entry);
	printf("shell: test release %llu\n", (unsigned long long)number);
	fflush(stdout);
}

void atl_test_shell_set(bool on)
{
	uint64_t cancelled[MAX_WAITING];
	pthread_mutex_lock(&lock);
	int n = n_waiting;
	memcpy(cancelled, waiting, sizeof(cancelled));
	n_waiting = 0;
	test = on;
	set_schemes(NULL, 0);
	test_files = test_shares = false;
	calls_length = 0;
	overflow = false;
	pthread_mutex_unlock(&lock);
	for (int i = 0; i < n; i++)
		atl_upcall_shell_picked(cancelled[i], NULL, 0);
}

void atl_test_shell_opens(const char *const *schemes, int n, bool files)
{
	pthread_mutex_lock(&lock);
	set_schemes(schemes, n);
	test_files = files;
	pthread_mutex_unlock(&lock);
}

void atl_test_shell_shares(bool shares)
{
	pthread_mutex_lock(&lock);
	test_shares = shares;
	pthread_mutex_unlock(&lock);
}

bool atl_test_shell_answer_pick(const char *const *paths, int n)
{
	struct shell_picked *files = calloc(n + 1, sizeof(*files));
	if (!files)
		abort();
	pthread_mutex_lock(&lock);
	bool waits = n_waiting > 0;
	uint64_t request = waiting[0];
	if (waits) {
		memmove(waiting, waiting + 1, --n_waiting * sizeof(*waiting));
		for (int i = 0; i < n; i++)
			files[i] = (struct shell_picked){paths[i], TOKEN_TAG + ++last_token};
	}
	pthread_mutex_unlock(&lock);
	if (waits)
		atl_upcall_shell_picked(request, files, n);
	free(files);
	return waits;
}

void atl_test_shell_take_log(char *out, size_t size)
{
	pthread_mutex_lock(&lock);
	calls[calls_length] = '\0';
	snprintf(out, size, "%s%s", calls, overflow ? "overflow\n" : "");
	calls_length = 0;
	overflow = false;
	pthread_mutex_unlock(&lock);
}
