/* SPDX-License-Identifier: MIT */
#include <glib-unix.h>
#include <glib.h>
#include <stdlib.h>

#include "src/libandroid/looper.h"
#include "src/shared/upcall.h"
#include "src/slots/loop.h"

/* The process's one main loop: sources of the default GMainContext, which the gtk host's
 * GApplication runs. Worker loops are their thread's ALooper (src/libandroid/looper.c). */

// the main loop's thread; gsk/bitmap.c and libandroid/native_window.c read it
GThread *main_thread_id;

struct post {
	void (*fn)(void *data);
	void *data;
};

struct loop_main {
	GMutex mutex;
	bool woken; // since the running dispatch began
	// a dispatch, at G_PRIORITY_DEFAULT: before GTK's layout and drawing
	GSource *dispatch;
	// the dispatch a yield asks for, at G_PRIORITY_DEFAULT_IDLE: after GTK's layout and drawing
	GSource *after_yield;
	GSource *posts_source;
	GQueue posts;
};

static struct loop_main *main_loop;

static gboolean dispatch(gpointer user_data)
{
	struct loop_main *loop = user_data;
	g_mutex_lock(&loop->mutex);
	loop->woken = false;
	g_source_set_ready_time(loop->dispatch, -1);
	g_source_set_ready_time(loop->after_yield, -1);
	g_mutex_unlock(&loop->mutex);
	atl_upcall_looper_loop();
	return G_SOURCE_CONTINUE;
}

static gboolean run_posts(gpointer user_data)
{
	struct loop_main *loop = user_data;
	g_mutex_lock(&loop->mutex);
	GQueue posts = loop->posts;
	g_queue_init(&loop->posts);
	g_source_set_ready_time(loop->posts_source, -1);
	g_mutex_unlock(&loop->mutex);
	for (struct post *post; (post = g_queue_pop_head(&posts));) {
		post->fn(post->data);
		g_free(post);
	}
	return G_SOURCE_CONTINUE;
}

static gboolean ready_time_dispatch(GSource *source, GSourceFunc callback, gpointer user_data)
{
	return callback(user_data);
}

static GSourceFuncs ready_time_funcs = {.dispatch = ready_time_dispatch};

static GSource *add_source(struct loop_main *loop, int priority, GSourceFunc fn, const char *name)
{
	GSource *source = g_source_new(&ready_time_funcs, sizeof(GSource));
	g_source_set_priority(source, priority);
	g_source_set_callback(source, fn, loop, NULL);
	g_source_set_static_name(source, name);
	g_source_attach(source, NULL);
	return source;
}

// pollOnce(0) runs the callbacks of the fds ready now; more left keep the fd readable
static gboolean poll_main_looper(gint fd, GIOCondition condition, gpointer user_data)
{
	ALooper_pollOnce(0, NULL, NULL, NULL);
	return G_SOURCE_CONTINUE;
}

struct loop_main *loop_main_prepare(void)
{
	struct loop_main *loop = g_new0(struct loop_main, 1);
	g_mutex_init(&loop->mutex);
	g_queue_init(&loop->posts);
	loop->dispatch = add_source(loop, G_PRIORITY_DEFAULT, dispatch, "ATL main loop dispatch");
	loop->after_yield = add_source(loop, G_PRIORITY_DEFAULT_IDLE, dispatch, "ATL main loop dispatch after a yield");
	loop->posts_source = add_source(loop, G_PRIORITY_DEFAULT, run_posts, "ATL main loop posts");
	g_source_set_ready_time(loop->dispatch, 0);

	// app native code finds the thread's NDK looper, whose fds fire while GTK's loop waits
	ALooper *looper = ALooper_prepare(0);
	if (looper) {
		GSource *source = g_unix_fd_source_new(ALooper_getFd(looper), G_IO_IN);
		g_source_set_callback(source, G_SOURCE_FUNC(poll_main_looper), NULL, NULL);
		g_source_set_static_name(source, "ATL main ALooper");
		g_source_attach(source, NULL);
	}

	main_thread_id = g_thread_self();
	g_atomic_pointer_set(&main_loop, loop);
	return loop;
}

struct loop_main *loop_main_current(void)
{
	struct loop_main *loop = g_atomic_pointer_get(&main_loop);
	return loop && g_thread_self() == main_thread_id ? loop : NULL;
}

void loop_main_schedule(struct loop_main *loop, int timeout_ms)
{
	g_mutex_lock(&loop->mutex);
	if (!loop->woken)
		g_source_set_ready_time(loop->dispatch, g_get_monotonic_time() + (gint64)timeout_ms * 1000);
	g_mutex_unlock(&loop->mutex);
}

void loop_main_wake(struct loop_main *loop)
{
	g_mutex_lock(&loop->mutex);
	loop->woken = true;
	g_source_set_ready_time(loop->dispatch, 0);
	g_mutex_unlock(&loop->mutex);
}

bool loop_main_yield(struct loop_main *loop)
{
	g_mutex_lock(&loop->mutex);
	bool waiting = !g_queue_is_empty(&loop->posts);
	g_mutex_unlock(&loop->mutex);
	if (!waiting)
		waiting = g_main_context_pending(NULL);
	if (waiting)
		g_source_set_ready_time(loop->after_yield, 0);
	return waiting;
}

bool loop_main_post(struct loop_main *loop, void (*fn)(void *data), void *data)
{
	if (!loop)
		return false;
	struct post *post = g_new(struct post, 1);
	*post = (struct post){fn, data};
	g_mutex_lock(&loop->mutex);
	g_queue_push_tail(&loop->posts, post);
	g_source_set_ready_time(loop->posts_source, 0);
	g_mutex_unlock(&loop->mutex);
	return true;
}

struct loop_worker *loop_worker_new(void)
{
	ALooper *looper = ALooper_prepare(0);
	ALooper_acquire(looper);
	return (struct loop_worker *)looper;
}

// the thread keeps its looper until it ends
void loop_worker_free(struct loop_worker *worker)
{
	ALooper_release((ALooper *)worker);
}

void loop_worker_poll(struct loop_worker *worker, int timeout_ms)
{
	ALooper_pollOnce(timeout_ms, NULL, NULL, NULL);
}

void loop_worker_wake(struct loop_worker *worker)
{
	ALooper_wake((ALooper *)worker);
}

bool loop_worker_is_idling(struct loop_worker *worker)
{
	return ALooper_isPolling((ALooper *)worker);
}
