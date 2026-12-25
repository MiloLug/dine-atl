/* Portions Copyright (C) 2010 The Android Open Source Project, from system/core/libutils/Looper.cpp
 * at android-15.0.0_r36 and native/android/looper.cpp at android-security-10.0.0_r75, Apache License
 * 2.0; see licensing/AOSP.md. */

#define _GNU_SOURCE // dup3

// android/looper.h marks ALooper_pollAll with bionic's __REMOVED_IN, which glibc lacks
#ifndef __REMOVED_IN
#define __REMOVED_IN(api)
#endif
#include <android/looper.h>
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/epoll.h>
#include <sys/eventfd.h>
#include <time.h>
#include <unistd.h>

#include "looper.h"

#define EPOLL_MAX_EVENTS 16
#define WAKE_EVENT_FD_SEQ 1

struct request {
	uint64_t seq;
	int fd;
	int ident;
	int events;
	Looper_callbackFunc callback;
	void *data;
};

struct response {
	int events;
	struct request request;
};

struct ALooper {
	atomic_int refs;
	bool allow_non_callbacks;
	int wake_fd;
	// rebuilt onto the same number (rebuild_epoll), so a watcher of it keeps working
	int epoll_fd;
	atomic_bool polling;

	pthread_mutex_t lock;
	bool epoll_rebuild_required;
	uint64_t next_request_seq;
	struct request *requests;
	size_t requests_len, requests_cap;

	// only the polling thread touches these
	struct response responses[EPOLL_MAX_EVENTS];
	size_t responses_len, response_index;
};

static pthread_key_t thread_key;
static pthread_once_t thread_key_once = PTHREAD_ONCE_INIT;

static void fatal(const char *what)
{
	fprintf(stderr, "ALooper: %s: %s\n", what, strerror(errno));
	abort();
}

static struct request *find_fd(ALooper *looper, int fd)
{
	for (size_t i = 0; i < looper->requests_len; i++)
		if (looper->requests[i].fd == fd)
			return &looper->requests[i];
	return NULL;
}

static struct request *find_seq(ALooper *looper, uint64_t seq)
{
	for (size_t i = 0; i < looper->requests_len; i++)
		if (looper->requests[i].seq == seq)
			return &looper->requests[i];
	return NULL;
}

static uint32_t epoll_events(const struct request *request)
{
	uint32_t events = 0;
	if (request->events & ALOOPER_EVENT_INPUT)
		events |= EPOLLIN;
	if (request->events & ALOOPER_EVENT_OUTPUT)
		events |= EPOLLOUT;
	return events;
}

/* Copyright (C) 2010 The Android Open Source Project; the new set takes the old fd's number */
static void rebuild_epoll_locked(ALooper *looper)
{
	int epoll_fd = epoll_create1(EPOLL_CLOEXEC);
	if (epoll_fd < 0)
		fatal("could not create epoll instance");
	if (looper->epoll_fd >= 0) {
		if (dup3(epoll_fd, looper->epoll_fd, O_CLOEXEC) < 0)
			fatal("could not replace epoll instance");
		close(epoll_fd);
	} else {
		looper->epoll_fd = epoll_fd;
	}

	struct epoll_event wake_event = {.events = EPOLLIN, .data.u64 = WAKE_EVENT_FD_SEQ};
	if (epoll_ctl(looper->epoll_fd, EPOLL_CTL_ADD, looper->wake_fd, &wake_event) != 0)
		fatal("could not add wake event fd to epoll instance");

	for (size_t i = 0; i < looper->requests_len; i++) {
		struct request *request = &looper->requests[i];
		struct epoll_event event = {.events = epoll_events(request), .data.u64 = request->seq};
		if (epoll_ctl(looper->epoll_fd, EPOLL_CTL_ADD, request->fd, &event) < 0)
			fprintf(stderr, "ALooper: error adding epoll events for fd %d while rebuilding epoll set: %s\n",
			        request->fd, strerror(errno));
	}
}

static void schedule_epoll_rebuild_locked(ALooper *looper)
{
	if (!looper->epoll_rebuild_required) {
		looper->epoll_rebuild_required = true;
		ALooper_wake(looper);
	}
}

static ALooper *looper_new(bool allow_non_callbacks)
{
	ALooper *looper = calloc(1, sizeof(*looper));
	atomic_init(&looper->refs, 1);
	looper->allow_non_callbacks = allow_non_callbacks;
	looper->next_request_seq = WAKE_EVENT_FD_SEQ + 1;
	looper->epoll_fd = -1;
	looper->wake_fd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
	if (looper->wake_fd < 0)
		fatal("could not make wake event fd");
	pthread_mutex_init(&looper->lock, NULL);
	pthread_mutex_lock(&looper->lock);
	rebuild_epoll_locked(looper);
	pthread_mutex_unlock(&looper->lock);
	return looper;
}

void ALooper_acquire(ALooper *looper)
{
	atomic_fetch_add(&looper->refs, 1);
}

void ALooper_release(ALooper *looper)
{
	if (atomic_fetch_sub(&looper->refs, 1) != 1)
		return;
	close(looper->epoll_fd);
	close(looper->wake_fd);
	pthread_mutex_destroy(&looper->lock);
	free(looper->requests);
	free(looper);
}

// the thread's reference goes when the thread ends
static void thread_key_create(void)
{
	pthread_key_create(&thread_key, (void (*)(void *))ALooper_release);
}

ALooper *ALooper_forThread(void)
{
	pthread_once(&thread_key_once, thread_key_create);
	return pthread_getspecific(thread_key);
}

/* Copyright (C) 2010 The Android Open Source Project */
ALooper *ALooper_prepare(int opts)
{
	bool allow_non_callbacks = opts & ALOOPER_PREPARE_ALLOW_NON_CALLBACKS;
	ALooper *looper = ALooper_forThread();
	if (!looper) {
		looper = looper_new(allow_non_callbacks);
		pthread_setspecific(thread_key, looper);
	}
	if (looper->allow_non_callbacks != allow_non_callbacks)
		fprintf(stderr, "ALooper: already prepared for this thread with a different value for the "
		                "ALOOPER_PREPARE_ALLOW_NON_CALLBACKS option\n");
	return looper;
}

/* Copyright (C) 2010 The Android Open Source Project */
void ALooper_wake(ALooper *looper)
{
	uint64_t inc = 1;
	ssize_t written;
	do
		written = write(looper->wake_fd, &inc, sizeof(inc));
	while (written < 0 && errno == EINTR);
	if (written != sizeof(inc) && errno != EAGAIN)
		fatal("could not write wake signal");
}

static void awoken(ALooper *looper)
{
	uint64_t counter;
	ssize_t n;
	do
		n = read(looper->wake_fd, &counter, sizeof(counter));
	while (n < 0 && errno == EINTR);
}

/* Copyright (C) 2010 The Android Open Source Project */
static int remove_seq_locked(ALooper *looper, uint64_t seq)
{
	struct request *request = find_seq(looper, seq);
	if (!request)
		return 0;
	int fd = request->fd;
	*request = looper->requests[--looper->requests_len];

	if (epoll_ctl(looper->epoll_fd, EPOLL_CTL_DEL, fd, NULL) < 0) {
		// a closed fd may still sit in the set, and only a rebuild drops it
		schedule_epoll_rebuild_locked(looper);
		if (errno != EBADF && errno != ENOENT) {
			fprintf(stderr, "ALooper: error removing epoll events for fd %d: %s\n", fd, strerror(errno));
			return -1;
		}
	}
	return 1;
}

/* Copyright (C) 2010 The Android Open Source Project */
static int poll_inner(ALooper *looper, int timeout_ms)
{
	int result = ALOOPER_POLL_WAKE;
	looper->responses_len = 0;
	looper->response_index = 0;

	struct epoll_event events[EPOLL_MAX_EVENTS];
	atomic_store(&looper->polling, true);
	int count = epoll_wait(looper->epoll_fd, events, EPOLL_MAX_EVENTS, timeout_ms);
	int poll_errno = errno;
	atomic_store(&looper->polling, false);

	pthread_mutex_lock(&looper->lock);
	if (looper->epoll_rebuild_required) {
		looper->epoll_rebuild_required = false;
		rebuild_epoll_locked(looper);
	} else if (count < 0) {
		if (poll_errno != EINTR) {
			fprintf(stderr, "ALooper: poll failed with an unexpected error: %s\n", strerror(poll_errno));
			result = ALOOPER_POLL_ERROR;
		}
	} else if (count == 0) {
		result = ALOOPER_POLL_TIMEOUT;
	} else {
		for (int i = 0; i < count; i++) {
			uint64_t seq = events[i].data.u64;
			uint32_t epoll_events = events[i].events;
			if (seq == WAKE_EVENT_FD_SEQ) {
				if (epoll_events & EPOLLIN)
					awoken(looper);
				continue;
			}
			struct request *request = find_seq(looper, seq);
			if (!request)
				continue;
			int flags = 0;
			if (epoll_events & EPOLLIN)
				flags |= ALOOPER_EVENT_INPUT;
			if (epoll_events & EPOLLOUT)
				flags |= ALOOPER_EVENT_OUTPUT;
			if (epoll_events & EPOLLERR)
				flags |= ALOOPER_EVENT_ERROR;
			if (epoll_events & EPOLLHUP)
				flags |= ALOOPER_EVENT_HANGUP;
			looper->responses[looper->responses_len++] = (struct response){.events = flags, .request = *request};
		}
	}
	pthread_mutex_unlock(&looper->lock);

	// outside the lock: a callback may add or remove fds, or close its own
	for (size_t i = 0; i < looper->responses_len; i++) {
		struct response *response = &looper->responses[i];
		if (response->request.ident != ALOOPER_POLL_CALLBACK)
			continue;
		int ret = response->request.callback(response->request.fd, response->events, response->request.data);
		if (ret == 0) {
			pthread_mutex_lock(&looper->lock);
			remove_seq_locked(looper, response->request.seq);
			pthread_mutex_unlock(&looper->lock);
		}
		result = ALOOPER_POLL_CALLBACK;
	}
	return result;
}

/* Copyright (C) 2010 The Android Open Source Project */
static int poll_once(ALooper *looper, int timeout_ms, int *out_fd, int *out_events, void **out_data)
{
	int result = 0;
	for (;;) {
		while (looper->response_index < looper->responses_len) {
			struct response *response = &looper->responses[looper->response_index++];
			if (response->request.ident >= 0) {
				if (out_fd)
					*out_fd = response->request.fd;
				if (out_events)
					*out_events = response->events;
				if (out_data)
					*out_data = response->request.data;
				return response->request.ident;
			}
		}

		if (result != 0) {
			if (out_fd)
				*out_fd = 0;
			if (out_events)
				*out_events = 0;
			if (out_data)
				*out_data = NULL;
			return result;
		}

		result = poll_inner(looper, timeout_ms);
	}
}

int ALooper_pollOnce(int timeout_ms, int *out_fd, int *out_events, void **out_data)
{
	ALooper *looper = ALooper_forThread();
	if (!looper) {
		fprintf(stderr, "ALooper_pollOnce: no looper for this thread\n");
		return ALOOPER_POLL_ERROR;
	}
	return poll_once(looper, timeout_ms, out_fd, out_events, out_data);
}

static int64_t now_ms(void)
{
	struct timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return (int64_t)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

/* Copyright (C) 2010 The Android Open Source Project */
int ALooper_pollAll(int timeout_ms, int *out_fd, int *out_events, void **out_data)
{
	ALooper *looper = ALooper_forThread();
	if (!looper) {
		fprintf(stderr, "ALooper_pollAll: no looper for this thread\n");
		return ALOOPER_POLL_ERROR;
	}
	if (timeout_ms <= 0) {
		int result;
		do
			result = poll_once(looper, timeout_ms, out_fd, out_events, out_data);
		while (result == ALOOPER_POLL_CALLBACK);
		return result;
	}
	int64_t end = now_ms() + timeout_ms;
	for (;;) {
		int result = poll_once(looper, timeout_ms, out_fd, out_events, out_data);
		if (result != ALOOPER_POLL_CALLBACK)
			return result;
		int64_t left = end - now_ms();
		if (left <= 0)
			return ALOOPER_POLL_TIMEOUT;
		timeout_ms = left;
	}
}

/* Copyright (C) 2010 The Android Open Source Project */
int ALooper_addFd(ALooper *looper, int fd, int ident, int events, Looper_callbackFunc callback, void *data)
{
	if (!callback) {
		if (!looper->allow_non_callbacks) {
			fprintf(stderr, "ALooper_addFd: a NULL callback is not allowed for this looper\n");
			return -1;
		}
		if (ident < 0) {
			fprintf(stderr, "ALooper_addFd: a NULL callback needs an ident >= 0\n");
			return -1;
		}
	} else {
		ident = ALOOPER_POLL_CALLBACK;
	}

	pthread_mutex_lock(&looper->lock);
	if (looper->next_request_seq == WAKE_EVENT_FD_SEQ)
		looper->next_request_seq++;
	struct request request = {
		.seq = looper->next_request_seq++,
		.fd = fd,
		.ident = ident,
		.events = events,
		.callback = callback,
		.data = data,
	};
	struct epoll_event event = {.events = epoll_events(&request), .data.u64 = request.seq};
	struct request *existing = find_fd(looper, fd);
	if (!existing) {
		if (epoll_ctl(looper->epoll_fd, EPOLL_CTL_ADD, fd, &event) < 0) {
			fprintf(stderr, "ALooper_addFd: error adding epoll events for fd %d: %s\n", fd, strerror(errno));
			pthread_mutex_unlock(&looper->lock);
			return -1;
		}
		if (looper->requests_len == looper->requests_cap) {
			looper->requests_cap = looper->requests_cap ? looper->requests_cap * 2 : 4;
			looper->requests = realloc(looper->requests, looper->requests_cap * sizeof(*looper->requests));
		}
		looper->requests[looper->requests_len++] = request;
	} else {
		if (epoll_ctl(looper->epoll_fd, EPOLL_CTL_MOD, fd, &event) < 0) {
			// ENOENT: the old fd closed before its removal and a new one took its number
			if (errno != ENOENT || epoll_ctl(looper->epoll_fd, EPOLL_CTL_ADD, fd, &event) < 0) {
				fprintf(stderr, "ALooper_addFd: error modifying epoll events for fd %d: %s\n", fd, strerror(errno));
				pthread_mutex_unlock(&looper->lock);
				return -1;
			}
			schedule_epoll_rebuild_locked(looper);
		}
		*existing = request;
	}
	pthread_mutex_unlock(&looper->lock);
	return 1;
}

/* Copyright (C) 2010 The Android Open Source Project */
int ALooper_removeFd(ALooper *looper, int fd)
{
	pthread_mutex_lock(&looper->lock);
	struct request *request = find_fd(looper, fd);
	int ret = request ? remove_seq_locked(looper, request->seq) : 0;
	pthread_mutex_unlock(&looper->lock);
	return ret;
}

bool ALooper_isPolling(ALooper *looper)
{
	return atomic_load(&looper->polling);
}

int ALooper_getFd(ALooper *looper)
{
	return looper->epoll_fd;
}
