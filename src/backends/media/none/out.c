/* SPDX-License-Identifier: MIT */
#include "src/backends/none_log.h"
#include "src/shared/media_clock.h"
#include "src/shared/media_hooks.h"
#include "src/slots/media.h"

// a stream here is a media_clock on the monotonic clock: silent, at its real-time pace

struct media_out *media_out_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "out open");
	return (struct media_out *)media_clock_open(MEDIA_CLOCK_REAL, rate, buffer_frames);
}

int media_out_frames(struct media_out *out)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "out frames");
	return media_clock_frames((struct media_clock *)out);
}

int media_out_write(struct media_out *out, const void *data, int frames)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "out write");
	return media_clock_write((struct media_clock *)out, frames);
}

void media_out_wait(struct media_out *out, int max_ms)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "out wait");
	media_clock_wait((struct media_clock *)out, max_ms);
}

uint64_t media_out_played(struct media_out *out)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "out played");
	return media_clock_played((struct media_clock *)out);
}

bool media_out_timestamp(struct media_out *out, uint64_t *frame, int64_t *time_ns)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "out timestamp");
	media_clock_timestamp((struct media_clock *)out, frame, time_ns);
	return true;
}

void media_out_start(struct media_out *out)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "out start");
	media_clock_start((struct media_clock *)out);
}

void media_out_pause(struct media_out *out)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "out pause");
	media_clock_pause((struct media_clock *)out);
}

void media_out_stop(struct media_out *out)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "out stop");
	media_clock_stop((struct media_clock *)out);
}

void media_out_flush(struct media_out *out)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "out flush");
	media_clock_flush((struct media_clock *)out);
}

void media_out_gain(struct media_out *out, float left, float right)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "out gain");
}

void media_out_close(struct media_out *out)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "out close");
	media_clock_close((struct media_clock *)out);
}

int media_out_rate(void)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "out rate");
	return 48000;
}

int media_out_frames_per_buffer(void)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "out frames_per_buffer");
	return 256;
}

#ifdef ATL_TEST_HOOKS
int atl_test_media_device_pass(int frames)
{
	return 0;
}
#endif
