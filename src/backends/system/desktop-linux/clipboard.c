/* SPDX-License-Identifier: MIT */
#include <gtk/gtk.h>
#include <pthread.h>
#include <string.h>

#include "src/shared/upcall.h"
#include "src/slots/system.h"

/* GdkClipboard reads are async and the Android main thread is GTK's, so calls answer from a mirror
 * of the display's clipboard, which each change refreshes on GTK's thread. */

static pthread_once_t once = PTHREAD_ONCE_INIT;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct system_clip mirror; // under lock
static uint64_t count;            // under lock
static unsigned serial;           // under lock; a refresh started at another serial is stale
static bool filled;               // under lock; the first refresh landed

// GTK's thread only: Dine's last write, while the clipboard still holds it
static GdkContentProvider *own;
static bool own_set;

struct refresh {
	unsigned serial;
	int pending; // reads still running
	struct system_clip clip;
};

static char *dup_or_null(const char *string)
{
	return string ? strdup(string) : NULL;
}

static struct system_clip copy_of(const struct system_clip *clip)
{
	return (struct system_clip){dup_or_null(clip->text), dup_or_null(clip->html), dup_or_null(clip->uri)};
}

// GdkClipboard is GTK's thread's: run there now, or soon; never wait for it
static void on_main(GSourceFunc fn, void *data)
{
	if (g_main_context_is_owner(NULL))
		fn(data);
	else
		g_idle_add(fn, data);
}

static GdkClipboard *display_clipboard(void)
{
	GdkDisplay *display = gdk_display_get_default();
	return display ? gdk_display_get_clipboard(display) : NULL;
}

static void refresh_done(struct refresh *refresh)
{
	if (--refresh->pending)
		return;
	pthread_mutex_lock(&lock);
	bool current = refresh->serial == serial, first = !filled;
	struct system_clip old = {0};
	if (current) {
		old = mirror;
		mirror = refresh->clip;
		refresh->clip = (struct system_clip){0};
		count++;
		filled = true;
	}
	pthread_mutex_unlock(&lock);
	system_clip_free(&old);
	system_clip_free(&refresh->clip);
	g_free(refresh);
	if (current && !first) // the first fill is no change
		atl_upcall_clipboard_changed();
}

static void text_read(GObject *source, GAsyncResult *result, gpointer data)
{
	struct refresh *refresh = data;
	char *text = gdk_clipboard_read_text_finish(GDK_CLIPBOARD(source), result, NULL);
	refresh->clip.text = dup_or_null(text);
	g_free(text);
	refresh_done(refresh);
}

struct raw_read {
	struct refresh *refresh;
	char **field;
	bool uri_list; // keep the first URI of a text/uri-list
	GOutputStream *memory;
};

static void raw_spliced(GObject *source, GAsyncResult *result, gpointer data)
{
	struct raw_read *read = data;
	if (g_output_stream_splice_finish(G_OUTPUT_STREAM(source), result, NULL) >= 0) {
		GMemoryOutputStream *memory = G_MEMORY_OUTPUT_STREAM(read->memory);
		char *raw = g_strndup(g_memory_output_stream_get_data(memory), g_memory_output_stream_get_data_size(memory));
		char *bytes = g_utf8_make_valid(raw, -1); // another client's HTML may be UTF-16 or Latin-1
		g_free(raw);
		if (read->uri_list) {
			char **lines = g_uri_list_extract_uris(bytes);
			*read->field = lines && lines[0] ? strdup(lines[0]) : NULL;
			g_strfreev(lines);
		} else {
			*read->field = strdup(bytes);
		}
		g_free(bytes);
	}
	g_object_unref(read->memory);
	refresh_done(read->refresh);
	g_free(read);
}

static void raw_opened(GObject *source, GAsyncResult *result, gpointer data)
{
	struct raw_read *read = data;
	GInputStream *stream = gdk_clipboard_read_finish(GDK_CLIPBOARD(source), result, NULL, NULL);
	if (!stream) {
		refresh_done(read->refresh);
		g_free(read);
		return;
	}
	read->memory = g_memory_output_stream_new_resizable();
	g_output_stream_splice_async(read->memory, stream, G_OUTPUT_STREAM_SPLICE_CLOSE_SOURCE | G_OUTPUT_STREAM_SPLICE_CLOSE_TARGET,
	                             G_PRIORITY_DEFAULT, NULL, raw_spliced, read);
	g_object_unref(stream);
}

static void read_raw(GdkClipboard *clipboard, struct refresh *refresh, const char *mime, char **field, bool uri_list)
{
	struct raw_read *read = g_new0(struct raw_read, 1);
	*read = (struct raw_read){.refresh = refresh, .field = field, .uri_list = uri_list};
	refresh->pending++;
	gdk_clipboard_read_async(clipboard, (const char *[]){mime, NULL}, G_PRIORITY_DEFAULT, NULL, raw_opened, read);
}

// GTK's thread
static void refresh(GdkClipboard *clipboard)
{
	struct refresh *refresh = g_new0(struct refresh, 1);
	pthread_mutex_lock(&lock);
	refresh->serial = ++serial;
	pthread_mutex_unlock(&lock);
	GdkContentFormats *formats = gdk_clipboard_get_formats(clipboard);
	refresh->pending = 1; // until every read started
	if (gdk_content_formats_contain_gtype(formats, G_TYPE_STRING) || gdk_content_formats_contain_mime_type(formats, "text/plain;charset=utf-8")
	    || gdk_content_formats_contain_mime_type(formats, "text/plain") || gdk_content_formats_contain_mime_type(formats, "UTF8_STRING")) {
		refresh->pending++;
		gdk_clipboard_read_text_async(clipboard, NULL, text_read, refresh);
	}
	if (gdk_content_formats_contain_mime_type(formats, "text/html"))
		read_raw(clipboard, refresh, "text/html", &refresh->clip.html, false);
	if (gdk_content_formats_contain_mime_type(formats, "text/uri-list"))
		read_raw(clipboard, refresh, "text/uri-list", &refresh->clip.uri, true);
	refresh_done(refresh);
}

static void changed(GdkClipboard *clipboard, gpointer data)
{
	// a GtkText's Copy is local content too: only Dine's own provider is skipped
	if (own_set && gdk_clipboard_is_local(clipboard) && gdk_clipboard_get_content(clipboard) == own)
		return;
	own_set = false;
	g_clear_object(&own);
	refresh(clipboard);
}

static gboolean start_on_main(gpointer data)
{
	GdkClipboard *clipboard = display_clipboard();
	if (clipboard) {
		g_signal_connect(clipboard, "changed", G_CALLBACK(changed), NULL);
		refresh(clipboard);
	}
	return G_SOURCE_REMOVE;
}

static void start(void)
{
	on_main(start_on_main, NULL);
}

uint64_t system_clipboard_count(void)
{
	pthread_once(&once, start);
	pthread_mutex_lock(&lock);
	uint64_t now = count;
	pthread_mutex_unlock(&lock);
	return now;
}

void system_clipboard_kinds(bool *text, bool *html, bool *uri)
{
	pthread_once(&once, start);
	pthread_mutex_lock(&lock);
	*text = mirror.text != NULL;
	*html = mirror.html != NULL;
	*uri = mirror.uri != NULL;
	pthread_mutex_unlock(&lock);
}

bool system_clipboard_read(struct system_clip *out)
{
	pthread_once(&once, start);
	pthread_mutex_lock(&lock);
	*out = copy_of(&mirror);
	pthread_mutex_unlock(&lock);
	return out->text || out->html || out->uri;
}

static GdkContentProvider *provider_for_bytes(const char *mime, const char *string)
{
	GBytes *bytes = g_bytes_new(string, strlen(string));
	GdkContentProvider *provider = gdk_content_provider_new_for_bytes(mime, bytes);
	g_bytes_unref(bytes);
	return provider;
}

static gboolean set_on_main(gpointer data)
{
	struct system_clip *clip = data;
	GdkClipboard *clipboard = display_clipboard();
	pthread_mutex_lock(&lock);
	serial++; // a refresh started before this write would bring back what it replaced
	pthread_mutex_unlock(&lock);
	if (clipboard) {
		GdkContentProvider *providers[3];
		int n = 0;
		if (clip->text)
			providers[n++] = gdk_content_provider_new_typed(G_TYPE_STRING, clip->text);
		if (clip->html)
			providers[n++] = provider_for_bytes("text/html", clip->html);
		if (clip->uri) {
			char *list = g_strconcat(clip->uri, "\r\n", NULL);
			providers[n++] = provider_for_bytes("text/uri-list", list);
			g_free(list);
		}
		g_clear_object(&own);
		own = n ? gdk_content_provider_new_union(providers, n) : NULL; // the union takes the providers
		own_set = true;
		gdk_clipboard_set_content(clipboard, own);
	}
	system_clip_free(clip);
	g_free(clip);
	return G_SOURCE_REMOVE;
}

uint64_t system_clipboard_write(const struct system_clip *clip)
{
	pthread_once(&once, start);
	struct system_clip copy = copy_of(clip);
	pthread_mutex_lock(&lock);
	struct system_clip old = mirror;
	mirror = copy;
	uint64_t now = ++count;
	serial++;
	filled = true;
	pthread_mutex_unlock(&lock);
	system_clip_free(&old);
	struct system_clip *job = g_new(struct system_clip, 1);
	*job = copy_of(clip);
	on_main(set_on_main, job);
	return now;
}
