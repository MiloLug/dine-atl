/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <string.h>

#include "src/backends/none_log.h"
#include "src/slots/system.h"

// the process's own clipboard: nothing reaches outside
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct system_clip item; // under lock
static uint64_t count;          // under lock

static char *dup_or_null(const char *string)
{
	return string ? strdup(string) : NULL;
}

uint64_t system_clipboard_count(void)
{
	static atomic_bool logged;
	none_log_once(&logged, "system", "clipboard count");
	pthread_mutex_lock(&lock);
	uint64_t now = count;
	pthread_mutex_unlock(&lock);
	return now;
}

void system_clipboard_kinds(bool *text, bool *html, bool *uri)
{
	static atomic_bool logged;
	none_log_once(&logged, "system", "clipboard kinds");
	pthread_mutex_lock(&lock);
	*text = item.text != NULL;
	*html = item.html != NULL;
	*uri = item.uri != NULL;
	pthread_mutex_unlock(&lock);
}

bool system_clipboard_read(struct system_clip *out)
{
	static atomic_bool logged;
	none_log_once(&logged, "system", "clipboard read");
	pthread_mutex_lock(&lock);
	*out = (struct system_clip){dup_or_null(item.text), dup_or_null(item.html), dup_or_null(item.uri)};
	pthread_mutex_unlock(&lock);
	return out->text || out->html || out->uri;
}

uint64_t system_clipboard_write(const struct system_clip *clip)
{
	static atomic_bool logged;
	none_log_once(&logged, "system", "clipboard write");
	struct system_clip copy = {dup_or_null(clip->text), dup_or_null(clip->html), dup_or_null(clip->uri)};
	pthread_mutex_lock(&lock);
	struct system_clip old = item;
	item = copy;
	uint64_t now = ++count;
	pthread_mutex_unlock(&lock);
	system_clip_free(&old);
	return now;
}
