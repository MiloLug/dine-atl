/* SPDX-License-Identifier: MIT */
#ifndef LIBANDROID_LOOPER_H
#define LIBANDROID_LOOPER_H

#include <stdbool.h>

/* The NDK's ALooper calls that ATL's own C makes (looper.c), with no NDK header, so a build
 * against glib alone (tests/loop) can include it. ALooper is the NDK header's type. */

typedef struct ALooper ALooper;
typedef int (*Looper_callbackFunc)(int fd, int events, void *data);

ALooper *ALooper_prepare(int opts);
void ALooper_acquire(ALooper *looper);
void ALooper_release(ALooper *looper);
void ALooper_wake(ALooper *looper);
int ALooper_pollOnce(int timeout_ms, int *fd, int *events, void **data);
int ALooper_addFd(ALooper *looper, int fd, int ident, int events, Looper_callbackFunc callback, void *data);
int ALooper_removeFd(ALooper *looper, int fd);

/* ATL only: whether a thread is blocked in the looper's poll. */
bool ALooper_isPolling(ALooper *looper);
/* ATL only: an fd that polls readable while an added fd or a wake waits for pollOnce; its number
 * stays the same for the looper's life. */
int ALooper_getFd(ALooper *looper);

#endif
