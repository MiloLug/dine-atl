/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

#include "system_hooks.h"
#include "upcall.h"

#define EPOCH_SHIFT 48

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static bool test; // under lock, as the rest
static uint64_t epoch, test_count;
static struct system_clip test_item;

static char *dup_or_null(const char *string)
{
	return string ? strdup(string) : NULL;
}

static struct system_clip copy_of(const struct system_clip *clip)
{
	return (struct system_clip){dup_or_null(clip->text), dup_or_null(clip->html), dup_or_null(clip->uri)};
}

static uint64_t tagged(uint64_t of_epoch, uint64_t count)
{
	return of_epoch << EPOCH_SHIFT | (count & ((UINT64_C(1) << EPOCH_SHIFT) - 1));
}

uint64_t atl_system_clipboard_count(void)
{
	pthread_mutex_lock(&lock);
	bool on_test = test;
	uint64_t count = test_count, of_epoch = epoch;
	pthread_mutex_unlock(&lock);
	return tagged(of_epoch, on_test ? count : system_clipboard_count());
}

void atl_system_clipboard_kinds(bool *text, bool *html, bool *uri)
{
	pthread_mutex_lock(&lock);
	bool on_test = test;
	if (on_test) {
		*text = test_item.text != NULL;
		*html = test_item.html != NULL;
		*uri = test_item.uri != NULL;
	}
	pthread_mutex_unlock(&lock);
	if (!on_test)
		system_clipboard_kinds(text, html, uri);
}

bool atl_system_clipboard_read(struct system_clip *out)
{
	pthread_mutex_lock(&lock);
	bool on_test = test;
	if (on_test)
		*out = copy_of(&test_item);
	pthread_mutex_unlock(&lock);
	if (!on_test)
		return system_clipboard_read(out);
	return out->text || out->html || out->uri;
}

// takes the lock; calls the upcall after releasing it
static uint64_t test_write(const struct system_clip *clip)
{
	struct system_clip copy = copy_of(clip);
	pthread_mutex_lock(&lock);
	struct system_clip old = test_item;
	test_item = copy;
	uint64_t count = tagged(epoch, ++test_count);
	pthread_mutex_unlock(&lock);
	system_clip_free(&old);
	atl_upcall_clipboard_changed();
	return count;
}

uint64_t atl_system_clipboard_write(const struct system_clip *clip)
{
	pthread_mutex_lock(&lock);
	bool on_test = test;
	uint64_t of_epoch = epoch;
	pthread_mutex_unlock(&lock);
	return on_test ? test_write(clip) : tagged(of_epoch, system_clipboard_write(clip));
}

void atl_test_system_set_clipboard(bool on)
{
	pthread_mutex_lock(&lock);
	struct system_clip old = test_item;
	test_item = (struct system_clip){0};
	test = on;
	test_count = 0;
	epoch++;
	pthread_mutex_unlock(&lock);
	system_clip_free(&old);
	atl_upcall_clipboard_changed();
}

void atl_test_system_host_copy(const struct system_clip *clip)
{
	pthread_mutex_lock(&lock);
	bool on_test = test;
	pthread_mutex_unlock(&lock);
	if (on_test)
		test_write(clip);
}

bool atl_test_system_host_item(struct system_clip *out)
{
	pthread_mutex_lock(&lock);
	*out = test ? copy_of(&test_item) : (struct system_clip){0};
	pthread_mutex_unlock(&lock);
	return out->text || out->html || out->uri;
}

static pthread_mutex_t wallpaper_lock = PTHREAD_MUTEX_INITIALIZER;
static bool test_wallpaper; // under wallpaper_lock, as the PNG
static void *wallpaper_png;
static size_t wallpaper_len;

static void *copy_bytes(const void *bytes, size_t len)
{
	void *copy = malloc(len ? len : 1);
	if (!copy)
		abort();
	return memcpy(copy, bytes, len);
}

bool atl_system_wallpaper_allowed(void)
{
	pthread_mutex_lock(&wallpaper_lock);
	bool on_test = test_wallpaper;
	pthread_mutex_unlock(&wallpaper_lock);
	return on_test || system_wallpaper_allowed();
}

void atl_system_wallpaper_set_png(const void *png, size_t len)
{
	pthread_mutex_lock(&wallpaper_lock);
	bool on_test = test_wallpaper;
	if (on_test) {
		free(wallpaper_png);
		wallpaper_png = copy_bytes(png, len);
		wallpaper_len = len;
	}
	pthread_mutex_unlock(&wallpaper_lock);
	if (!on_test)
		system_wallpaper_set_png(png, len);
}

void atl_test_system_set_wallpaper(bool on)
{
	pthread_mutex_lock(&wallpaper_lock);
	test_wallpaper = on;
	free(wallpaper_png);
	wallpaper_png = NULL;
	wallpaper_len = 0;
	pthread_mutex_unlock(&wallpaper_lock);
}

void *atl_test_system_wallpaper_png(size_t *len)
{
	pthread_mutex_lock(&wallpaper_lock);
	void *copy = wallpaper_png ? copy_bytes(wallpaper_png, wallpaper_len) : NULL;
	*len = wallpaper_len;
	pthread_mutex_unlock(&wallpaper_lock);
	return copy;
}
