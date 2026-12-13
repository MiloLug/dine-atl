#include <pthread.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>

#include "media_clock.h"
#include "media_hooks.h"
#include "upcall.h"

enum sink { OFF, REALTIME, STEPPED };

static pthread_once_t once = PTHREAD_ONCE_INIT;
static enum sink start_sink;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static enum sink sink; // under lock, as the sink's streams
static struct media_clock **streams;
static int n_streams, cap_streams;
static _Atomic uint64_t rendered;
static atomic_int latency;

static void read_env(void)
{
	const char *env = getenv("ATL_TEST_MEDIA_SINK");
	start_sink = env && !strcmp(env, "realtime") ? REALTIME : OFF;
	pthread_mutex_lock(&lock);
	sink = start_sink;
	pthread_mutex_unlock(&lock);
}

static enum sink sink_now(void)
{
	pthread_once(&once, read_env);
	pthread_mutex_lock(&lock);
	enum sink now = sink;
	pthread_mutex_unlock(&lock);
	return now;
}

static struct media_clock *test_stream(struct media_out *out)
{
	struct media_clock *found = NULL;
	pthread_mutex_lock(&lock);
	for (int i = 0; i < n_streams && !found; i++) {
		if (streams[i] == (struct media_clock *)out)
			found = streams[i];
	}
	pthread_mutex_unlock(&lock);
	return found;
}

struct media_out *atl_media_out_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	enum sink now = sink_now();
	if (now == OFF)
		return media_out_open(rate, channels, encoding, buffer_frames);
	struct media_clock *clock = media_clock_open(now == STEPPED ? MEDIA_CLOCK_STEPPED : MEDIA_CLOCK_REAL, rate, buffer_frames);
	pthread_mutex_lock(&lock);
	if (n_streams == cap_streams) {
		cap_streams = cap_streams ? 2 * cap_streams : 8;
		streams = realloc(streams, cap_streams * sizeof(*streams));
		if (!streams)
			abort();
	}
	streams[n_streams++] = clock;
	pthread_mutex_unlock(&lock);
	return (struct media_out *)clock;
}

int atl_media_out_frames(struct media_out *out)
{
	struct media_clock *clock = test_stream(out);
	return clock ? media_clock_frames(clock) : media_out_frames(out);
}

int atl_media_out_write(struct media_out *out, const void *data, int frames)
{
	struct media_clock *clock = test_stream(out);
	return clock ? media_clock_write(clock, frames) : media_out_write(out, data, frames);
}

void atl_media_out_wait(struct media_out *out, int max_ms)
{
	struct media_clock *clock = test_stream(out);
	if (clock)
		media_clock_wait(clock, max_ms);
	else
		media_out_wait(out, max_ms);
}

uint64_t atl_media_out_played(struct media_out *out)
{
	struct media_clock *clock = test_stream(out);
	return clock ? media_clock_played(clock) : media_out_played(out);
}

bool atl_media_out_timestamp(struct media_out *out, uint64_t *frame, int64_t *time_ns)
{
	struct media_clock *clock = test_stream(out);
	if (!clock)
		return media_out_timestamp(out, frame, time_ns);
	media_clock_timestamp(clock, frame, time_ns);
	uint64_t queued = atomic_load(&latency);
	if (*frame < queued)
		return false;
	*frame -= queued;
	return true;
}

void atl_media_out_start(struct media_out *out)
{
	struct media_clock *clock = test_stream(out);
	if (clock)
		media_clock_start(clock);
	else
		media_out_start(out);
}

void atl_media_out_pause(struct media_out *out)
{
	struct media_clock *clock = test_stream(out);
	if (clock)
		media_clock_pause(clock);
	else
		media_out_pause(out);
}

void atl_media_out_stop(struct media_out *out)
{
	struct media_clock *clock = test_stream(out);
	if (clock)
		media_clock_stop(clock);
	else
		media_out_stop(out);
}

void atl_media_out_flush(struct media_out *out)
{
	struct media_clock *clock = test_stream(out);
	if (clock)
		media_clock_flush(clock);
	else
		media_out_flush(out);
}

void atl_media_out_gain(struct media_out *out, float left, float right)
{
	if (!test_stream(out))
		media_out_gain(out, left, right);
}

void atl_media_out_close(struct media_out *out)
{
	struct media_clock *clock = NULL;
	pthread_mutex_lock(&lock);
	for (int i = 0; i < n_streams; i++) {
		if (streams[i] == (struct media_clock *)out) {
			clock = streams[i];
			streams[i] = streams[--n_streams];
			break;
		}
	}
	pthread_mutex_unlock(&lock);
	if (clock)
		media_clock_close(clock);
	else
		media_out_close(out);
}

int atl_media_out_rate(void)
{
	return sink_now() == OFF ? media_out_rate() : 48000;
}

int atl_media_out_frames_per_buffer(void)
{
	return sink_now() == OFF ? media_out_frames_per_buffer() : 256;
}

void atl_test_media_take_sink(void)
{
	pthread_once(&once, read_env);
	pthread_mutex_lock(&lock);
	sink = STEPPED;
	pthread_mutex_unlock(&lock);
}

void atl_test_media_release_sink(void)
{
	pthread_once(&once, read_env);
	pthread_mutex_lock(&lock);
	sink = start_sink;
	pthread_mutex_unlock(&lock);
	atomic_store(&latency, 0);
}

void atl_test_media_step(int frames)
{
	media_clock_step(frames);
}

void atl_test_media_latency(int frames)
{
	atomic_store(&latency, frames > 0 ? frames : 0);
}

void atl_upcall_media_rendered(uint64_t frames)
{
	atomic_fetch_add_explicit(&rendered, frames, memory_order_relaxed);
}

uint64_t atl_test_media_rendered_frames(void)
{
	return atomic_load_explicit(&rendered, memory_order_relaxed);
}
