/* SPDX-License-Identifier: MIT */
#ifndef SHARED_TIMED_WAIT_H
#define SHARED_TIMED_WAIT_H

#include <pthread.h>
#include <time.h>

/* A condition for atl_cond_wait_ms: its clock doesn't follow a change of the system's time. */
static inline void atl_cond_init(pthread_cond_t *cond)
{
#ifdef __APPLE__
	pthread_cond_init(cond, NULL);
#else
	pthread_condattr_t attr;
	pthread_condattr_init(&attr);
	pthread_condattr_setclock(&attr, CLOCK_MONOTONIC);
	pthread_cond_init(cond, &attr);
	pthread_condattr_destroy(&attr);
#endif
}

/* Under lock, until cond is signalled or ms have passed. */
static inline void atl_cond_wait_ms(pthread_cond_t *cond, pthread_mutex_t *lock, int ms)
{
#ifdef __APPLE__
	struct timespec time = {.tv_sec = ms / 1000, .tv_nsec = ms % 1000 * 1000000};
	pthread_cond_timedwait_relative_np(cond, lock, &time);
#else
	struct timespec time;
	clock_gettime(CLOCK_MONOTONIC, &time);
	time.tv_nsec += ms % 1000 * 1000000;
	time.tv_sec += ms / 1000 + time.tv_nsec / 1000000000;
	time.tv_nsec %= 1000000000;
	pthread_cond_timedwait(cond, lock, &time);
#endif
}

#endif
