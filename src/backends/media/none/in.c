/* SPDX-License-Identifier: MIT */
#include <stddef.h>

#include "src/backends/none_log.h"
#include "src/slots/media.h"

// a machine without a microphone: no stream opens, so the other calls never come

struct media_in *media_in_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "in open");
	return NULL;
}

int media_in_read(struct media_in *in, void *data, int frames)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "in read");
	return 0;
}

void media_in_wait(struct media_in *in, int max_ms)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "in wait");
}

void media_in_start(struct media_in *in)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "in start");
}

void media_in_stop(struct media_in *in)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "in stop");
}

void media_in_close(struct media_in *in)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "in close");
}
