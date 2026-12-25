/* SPDX-License-Identifier: MIT */
#ifndef SHARED_MEDIA_CLOCK_H
#define SHARED_MEDIA_CLOCK_H

#include <stdint.h>

/* A stream that plays on a clock instead of a device and keeps only counts: the none media
 * backend's output and the test sink's. Its calls keep media.h's rules for media_out's. */

enum media_clock_kind {
	MEDIA_CLOCK_REAL,    // frames at the stream's rate on the monotonic clock
	MEDIA_CLOCK_STEPPED, // only media_clock_step's frames
};

struct media_clock;
struct media_clock *media_clock_open(enum media_clock_kind kind, int rate, int buffer_frames);
int media_clock_frames(struct media_clock *clock);
int media_clock_write(struct media_clock *clock, int frames);
void media_clock_wait(struct media_clock *clock, int max_ms);
uint64_t media_clock_played(struct media_clock *clock);
/* played, at the call's time: a clock holds no queue */
void media_clock_timestamp(struct media_clock *clock, uint64_t *frame, int64_t *time_ns);
void media_clock_start(struct media_clock *clock);
void media_clock_pause(struct media_clock *clock);
void media_clock_stop(struct media_clock *clock);
void media_clock_flush(struct media_clock *clock);
void media_clock_close(struct media_clock *clock);
/* Every started stepped stream plays up to frames more of what it holds. Any thread. */
void media_clock_step(int frames);

#endif
