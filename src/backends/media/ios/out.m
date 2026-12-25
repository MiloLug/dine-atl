/* SPDX-License-Identifier: MIT */
#import <AVFAudio/AVFAudio.h>
#import <UIKit/UIKit.h>
#include <mach/mach_time.h>
#include <math.h>
#include <sched.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "src/backends/media/ios/setup.h"
#include "src/shared/media_hooks.h"
#include "src/shared/media_voices.h"
#include "src/shared/upcall.h"
#include "src/slots/media.h"

#define NS 1000000000LL
// a stream the engine hasn't rendered for this long plays on the clock: an interruption, Dine in
// the background, an engine being rebuilt. Above the 4096-frame passes iOS renders while locked
#define STALL_NS (250 * 1000000LL)
// a configuration change comes in bursts: one rebuild this long after the first
#define REBUILD_DELAY_NS (100 * 1000000LL)
// the engine runs on this long after the last stream closed and the last voice ended: a track that
// comes soon after skips the engine's start, about 100 ms
#define IDLE_STOP_NS (2 * NS)
#define WAIT_FLOOR_NS 1000000LL
#define FADE_NS (5 * 1000000LL)
// the most frames the engine's output asks for in one pass, at the device's rate (while locked)
#define MAX_PASS 4096

/* The ring holds stereo float frames, the write converts into it. The render block reads the ring
 * and atomics only. busy makes one consumer at a time: the render block, which renders silence
 * while it's taken, the clock's credit, which skips while a pass runs, or a pause, flush or close,
 * which waits out a pass, so the change holds when the call returns. */
struct media_out {
	int rate;
	int channels;
	bool is_float;
	// the ring's frames: two of the largest pass at the open's device rate, short of two by the
	// converter's few frames or after a rate change, still over one
	uint64_t capacity;
	// the writer's room: the open's, raised by the render block toward two of the passes it gets
	_Atomic uint64_t size;
	float *ring;
	_Atomic uint64_t written;
	atomic_bool started, holding;
	_Atomic uint64_t hold_at;     // while holding: the play-out of a stop ends here
	_Atomic int64_t started_ns;   // the last start from paused
	_Atomic float left, right;
	atomic_bool busy;
	_Atomic uint64_t read, played;
	_Atomic int64_t rendered_ns;  // the last render pass, with frames or not
	int64_t credited_ns;          // under busy
	// the first frame of the last pass that played any and that pass's host time, a seqlock
	atomic_uint anchor_seq;
	_Atomic uint64_t anchor_frame, anchor_host;
	float fade; // the render block's
	// on the session queue
	struct media_out *next;
	void *node; // AVAudioSourceNode, retained
	void *box;  // DineOutBox, retained
};

// render blocks hold it: the engine may run one after media_out_close until it lets the node go
@interface DineOutBox : NSObject {
@public
	struct media_out *out;
}
@end

@implementation DineOutBox
- (void)dealloc
{
	free(out->ring);
	free(out);
}
@end

static dispatch_once_t once;
static mach_timebase_info_data_t timebase;
static dispatch_queue_t queue; // the session queue: the engine and the session
static AVAudioEngine *engine;  // on queue
static id engine_observer;     // on queue
static bool rebuild_pending;   // on queue
static unsigned idles;         // on queue
static struct media_out *streams; // on queue
static atomic_int device_rate, device_frames;
static _Atomic int64_t latency_ns; // from a pass's host time to its first frame heard

static atomic_bool fading_out;

void media_ios_fade(float *gain, float *left, float *right, unsigned frames, int rate)
{
	float to = atomic_load_explicit(&fading_out, memory_order_relaxed) ? 0 : 1;
	float at = *gain;
	if (at == 1 && to == 1)
		return;
	float step = (float)NS / FADE_NS / rate;
	for (unsigned i = 0; i < frames; i++) {
		if (at < to)
			at = fminf(at + step, to);
		else if (at > to)
			at = fmaxf(at - step, to);
		left[i] *= at;
		if (right)
			right[i] *= at;
	}
	*gain = at;
}

static int64_t ns_of(uint64_t ticks)
{
	return (int64_t)(ticks * timebase.numer / timebase.denom);
}

// System.nanoTime's clock
static int64_t now_ns(void)
{
	return (int64_t)clock_gettime_nsec_np(CLOCK_UPTIME_RAW);
}

// frames at rate in ns, ns up to days apart
static int64_t frames_in(int64_t ns, int rate)
{
	return ns / NS * rate + ns % NS * rate / NS;
}

static bool try_take(struct media_out *out)
{
	return !atomic_exchange_explicit(&out->busy, true, memory_order_acquire);
}

static void take(struct media_out *out)
{
	while (!try_take(out))
		sched_yield();
}

static void give(struct media_out *out)
{
	atomic_store_explicit(&out->busy, false, memory_order_release);
}

static uint64_t limit_of(struct media_out *out)
{
	if (atomic_load_explicit(&out->holding, memory_order_acquire))
		return atomic_load_explicit(&out->hold_at, memory_order_relaxed);
	return atomic_load_explicit(&out->written, memory_order_acquire);
}

// the render thread's
static void render(struct media_out *out, const AudioTimeStamp *timestamp, AVAudioFrameCount frames, AudioBufferList *data,
                   BOOL *silence)
{
	uint64_t host = mach_absolute_time();
	atomic_store_explicit(&out->rendered_ns, ns_of(host), memory_order_relaxed);
	uint64_t want = 2 * (uint64_t)frames < out->capacity ? 2 * (uint64_t)frames : out->capacity;
	uint64_t size = atomic_load_explicit(&out->size, memory_order_relaxed);
	while (want > size && !atomic_compare_exchange_weak_explicit(&out->size, &size, want, memory_order_relaxed, memory_order_relaxed))
		;
	float *left = data->mBuffers[0].mData;
	float *right = data->mNumberBuffers > 1 ? data->mBuffers[1].mData : NULL;
	uint64_t n = 0;
	if (try_take(out)) {
		uint64_t read = atomic_load_explicit(&out->read, memory_order_relaxed);
		if (atomic_load_explicit(&out->started, memory_order_relaxed)) {
			uint64_t limit = limit_of(out);
			n = limit > read ? limit - read : 0;
			if (n > frames)
				n = frames;
			float gain_left = atomic_load_explicit(&out->left, memory_order_relaxed);
			float gain_right = atomic_load_explicit(&out->right, memory_order_relaxed);
			for (uint64_t i = 0; i < n; i++) {
				const float *frame = out->ring + (read + i) % out->capacity * 2;
				left[i] = frame[0] * gain_left;
				if (right)
					right[i] = frame[1] * gain_right;
			}
		}
		if (n > 0) {
			atomic_store_explicit(&out->read, read + n, memory_order_release);
			uint64_t played = atomic_load_explicit(&out->played, memory_order_relaxed);
			unsigned seq = atomic_load_explicit(&out->anchor_seq, memory_order_relaxed);
			atomic_store_explicit(&out->anchor_seq, seq + 1, memory_order_relaxed);
			atomic_thread_fence(memory_order_release);
			atomic_store_explicit(&out->anchor_frame, played, memory_order_relaxed);
			atomic_store_explicit(&out->anchor_host, timestamp->mFlags & kAudioTimeStampHostTimeValid ? timestamp->mHostTime : host,
			                      memory_order_relaxed);
			atomic_store_explicit(&out->anchor_seq, seq + 2, memory_order_release);
			atomic_store_explicit(&out->played, played + n, memory_order_release);
#ifdef ATL_TEST_HOOKS
			atl_upcall_media_rendered(n);
#endif
		}
		give(out);
	}
	memset(left + n, 0, (frames - n) * sizeof(float));
	if (right)
		memset(right + n, 0, (frames - n) * sizeof(float));
	media_ios_fade(&out->fade, left, right, frames, out->rate);
	*silence = n == 0;
}

// a stream no render pass reached for STALL_NS plays on the clock, from the last pass or credit
static void credit(struct media_out *out)
{
	int64_t now = now_ns();
	int64_t rendered = atomic_load_explicit(&out->rendered_ns, memory_order_relaxed);
	if (!atomic_load(&out->started) || now - rendered < STALL_NS || !try_take(out))
		return;
	int64_t since = out->credited_ns;
	int64_t started = atomic_load(&out->started_ns);
	since = since > rendered ? since : rendered;
	since = since > started ? since : started;
	if (since >= now) {
		give(out);
		return;
	}
	uint64_t due = (uint64_t)frames_in(now - since, out->rate);
	uint64_t read = atomic_load_explicit(&out->read, memory_order_relaxed);
	uint64_t limit = limit_of(out);
	uint64_t n = limit > read ? limit - read : 0;
	if (due < n)
		n = due;
	atomic_store_explicit(&out->read, read + n, memory_order_release);
	atomic_store_explicit(&out->played, atomic_load(&out->played) + n, memory_order_release);
	// a starved stream's time is lost: what comes next plays from its write on
	out->credited_ns = n == due ? since + (int64_t)(n * NS / out->rate) : now;
	give(out);
}

static void read_route(void)
{
	AVAudioSession *session = AVAudioSession.sharedInstance;
	atomic_store(&device_rate, (int)session.sampleRate);
	atomic_store(&device_frames, (int)lround(session.IOBufferDuration * session.sampleRate));
	atomic_store(&latency_ns, (int64_t)(session.outputLatency * NS));
}

// on queue
static void attach(struct media_out *out)
{
	DineOutBox *box = (__bridge DineOutBox *)out->box;
	AVAudioFormat *format = [[AVAudioFormat alloc] initStandardFormatWithSampleRate:out->rate channels:2];
	AVAudioSourceNode *node = [[AVAudioSourceNode alloc]
	    initWithFormat:format
	       renderBlock:^OSStatus(BOOL *silence, const AudioTimeStamp *timestamp, AVAudioFrameCount frames, AudioBufferList *data) {
		       render(box->out, timestamp, frames, data, silence);
		       return noErr;
	       }];
	[engine attachNode:node];
	[engine connect:node to:engine.mainMixerNode format:format];
	if (out->node)
		CFRelease(out->node);
	out->node = (__bridge_retained void *)node;
}

static void schedule_rebuild(void);

// on queue: an inactive session's IO buffer can be another client's (256 frames, where the engine
// renders 1024), and getMinBufferSize sizes tracks by it
static void activate(void)
{
	media_ios_activate();
	read_route();
}

// on queue: starts the engine for the open streams, building it first when there is none; while
// session.m holds it the streams play on the clock
static void start_engine(void)
{
	if (engine.isRunning || media_ios_engine_held())
		return;
	NSError *error;
	activate();
	if (!engine) {
		engine = [AVAudioEngine new];
		media_ios_attach_voices(engine);
		for (struct media_out *out = streams; out; out = out->next)
			attach(out);
	}
	atomic_store(&fading_out, false);
	if (![engine startAndReturnError:&error]) {
		NSLog(@"media: ios engine didn't start: %@", error);
		return;
	}
	// observed once started: a change the start itself posts can't start a rebuild loop
	if (!engine_observer) {
		engine_observer = [NSNotificationCenter.defaultCenter addObserverForName:AVAudioEngineConfigurationChangeNotification
		                                                                  object:engine
		                                                                   queue:nil
		                                                              usingBlock:^(NSNotification *note) {
			                                                              // drops a note queued before a rebuild removed its observer
			                                                              dispatch_async(queue, ^{
				                                                              if (note.object == engine)
					                                                              schedule_rebuild();
			                                                              });
		                                                              }];
	}
}

// on queue
static bool wanted(void)
{
	return streams || media_voices_playing();
}

// on queue
static void restart(void)
{
	if (wanted() && !engine.isRunning)
		start_engine();
}

// on queue: stops the engine IDLE_STOP_NS after nothing plays; a voice ends on the render thread
// with no word to the queue, so the check comes again while one plays
static void schedule_idle_stop(void)
{
	unsigned idle = ++idles;
	dispatch_after(dispatch_time(DISPATCH_TIME_NOW, IDLE_STOP_NS), queue, ^{
		if (idle != idles || streams)
			return;
		if (media_voices_playing())
			schedule_idle_stop();
		else
			[engine stop];
	});
}

// on queue: the engine stopped itself; a new one takes the streams, with new nodes
static void schedule_rebuild(void)
{
	if (rebuild_pending)
		return;
	rebuild_pending = true;
	dispatch_after(dispatch_time(DISPATCH_TIME_NOW, REBUILD_DELAY_NS), queue, ^{
		rebuild_pending = false;
		NSLog(@"media: ios engine configuration changed, rebuilding");
		[NSNotificationCenter.defaultCenter removeObserver:engine_observer];
		engine_observer = nil;
		[engine stop];
		engine = nil;
		for (struct media_out *out = streams; out; out = out->next) {
			if (out->node)
				CFRelease(out->node);
			out->node = NULL;
		}
		if (wanted())
			start_engine();
	});
}

dispatch_queue_t media_ios_queue(void)
{
	return queue;
}

void media_ios_engine_stop(void)
{
	media_ios_players_hold();
	if (engine.isRunning) {
		// a pass that was under way, the rest of one, the fade, and what the device still plays
		int rate = atomic_load(&device_rate);
		int64_t wait = (rate > 0 ? 2 * NS * atomic_load(&device_frames) / rate : 0) + FADE_NS + atomic_load(&latency_ns);
		atomic_store(&fading_out, true);
		usleep((useconds_t)((wait < NS / 10 ? wait : NS / 10) / 1000));
	}
	[engine stop];
	media_ios_capture_stop();
	media_ios_speech_hold();
}

void media_ios_reactivate(void)
{
	activate();
	restart();
	media_ios_capture_restart();
	media_ios_speech_resume();
	media_ios_players_resume();
}

static void setup(void *context)
{
	mach_timebase_info(&timebase);
	queue = dispatch_queue_create("dine.media.session", DISPATCH_QUEUE_SERIAL);
	dispatch_sync(queue, ^{
		activate();
	});
	media_ios_observe_session();
	NSNotificationCenter *center = NSNotificationCenter.defaultCenter;
	[center addObserverForName:AVAudioSessionRouteChangeNotification object:nil queue:nil usingBlock:^(NSNotification *note) {
		dispatch_async(queue, ^{
			read_route();
			restart();
			// iOS pauses an AVPlayer whose headphones went; Android plays on
			media_ios_players_resume();
		});
	}];
	[center addObserverForName:UIApplicationDidBecomeActiveNotification object:nil queue:nil usingBlock:^(NSNotification *note) {
		dispatch_async(queue, ^{
			restart();
			media_ios_capture_restart();
		});
	}];
}

void media_ios_set_up(void)
{
	@autoreleasepool {
		dispatch_once_f(&once, NULL, setup);
	}
}

struct media_out *media_out_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	if (rate <= 0 || channels < 1 || channels > MEDIA_MAX_CHANNELS || buffer_frames <= 0)
		return NULL;
	media_ios_set_up();
	struct media_out *out = calloc(1, sizeof(*out));
	if (!out)
		abort();
	out->rate = rate;
	out->channels = channels;
	out->is_float = encoding == MEDIA_ENCODING_PCM_FLOAT;
	int device = atomic_load(&device_rate);
	uint64_t passes = device > 0 ? 2 * ((uint64_t)MAX_PASS * rate / device + 1) : 0;
	out->capacity = passes > (uint64_t)buffer_frames ? passes : (uint64_t)buffer_frames;
	out->size = buffer_frames;
	out->ring = malloc(out->capacity * 2 * sizeof(float));
	if (!out->ring)
		abort();
	out->left = out->right = out->fade = 1;
	out->rendered_ns = now_ns(); // the engine gets STALL_NS to start before the clock plays the stream
	@autoreleasepool {
		DineOutBox *box = [DineOutBox new];
		box->out = out;
		out->box = (__bridge_retained void *)box;
		dispatch_async(queue, ^{
			out->next = streams;
			streams = out;
			if (engine)
				attach(out);
			start_engine();
		});
	}
	return out;
}

int media_out_frames(struct media_out *out)
{
	return (int)atomic_load(&out->size);
}

static float sample_at(const struct media_out *out, const char *frame, int channel)
{
	if (out->is_float) {
		float f;
		memcpy(&f, frame + channel * sizeof(float), sizeof(f));
		return f;
	}
	int16_t s;
	memcpy(&s, frame + channel * sizeof(int16_t), sizeof(s));
	return s / 32768.0f;
}

int media_out_write(struct media_out *out, const void *data, int frames)
{
	credit(out);
	uint64_t written = atomic_load_explicit(&out->written, memory_order_relaxed);
	uint64_t room = atomic_load_explicit(&out->size, memory_order_relaxed) - (written - atomic_load_explicit(&out->read, memory_order_acquire));
	int n = frames < 0 ? 0 : (uint64_t)frames < room ? frames : (int)room;
	size_t frame_bytes = (size_t)out->channels * (out->is_float ? sizeof(float) : sizeof(int16_t));
	for (int i = 0; i < n; i++) {
		const char *in = (const char *)data + i * frame_bytes;
		// AudioFormat's order: front left, front right, then the rest, which both sides share
		float l = sample_at(out, in, 0);
		float r = out->channels > 1 ? sample_at(out, in, 1) : l;
		if (out->channels > 2) {
			float rest = 0;
			for (int c = 2; c < out->channels; c++)
				rest += sample_at(out, in, c);
			rest /= out->channels - 2;
			l = (l + rest) / 2;
			r = (r + rest) / 2;
		}
		float *slot = out->ring + (written + i) % out->capacity * 2;
		slot[0] = l;
		slot[1] = r;
	}
	atomic_store_explicit(&out->written, written + n, memory_order_release);
	return n;
}

void media_out_wait(struct media_out *out, int max_ms)
{
	credit(out);
	uint64_t size = atomic_load(&out->size);
	uint64_t room = size - (atomic_load(&out->written) - atomic_load(&out->read));
	// a pass frees up to a buffer's worth at once: a wait lasts until a quarter is free, worth a write
	uint64_t want = size / 4 + 1;
	if (room >= want)
		return;
	int64_t max_ns = max_ms * 1000000LL;
	int64_t ns = (int64_t)((want - room) * NS / out->rate);
	if (!atomic_load(&out->started) || ns > max_ns)
		ns = max_ns;
	else if (ns < WAIT_FLOOR_NS)
		ns = WAIT_FLOOR_NS;
	struct timespec ts = {ns / NS, ns % NS};
	while (nanosleep(&ts, &ts))
		;
}

uint64_t media_out_played(struct media_out *out)
{
	credit(out);
	return atomic_load(&out->played);
}

bool media_out_timestamp(struct media_out *out, uint64_t *frame, int64_t *time_ns)
{
	credit(out);
	int64_t now = now_ns();
	uint64_t played = atomic_load(&out->played);
	*time_ns = now;
	// the clock's: a frame is heard when it's played, as none's
	if (now - atomic_load_explicit(&out->rendered_ns, memory_order_relaxed) >= STALL_NS) {
		*frame = played;
		return true;
	}
	unsigned seq;
	uint64_t first, host;
	do {
		seq = atomic_load_explicit(&out->anchor_seq, memory_order_acquire);
		first = atomic_load_explicit(&out->anchor_frame, memory_order_relaxed);
		host = atomic_load_explicit(&out->anchor_host, memory_order_relaxed);
		atomic_thread_fence(memory_order_acquire);
	} while (seq & 1 || seq != atomic_load_explicit(&out->anchor_seq, memory_order_relaxed));
	if (seq == 0)
		return false;
	int64_t heard_ns = ns_of(host) + atomic_load(&latency_ns);
	int64_t at = (int64_t)first + (now >= heard_ns ? frames_in(now - heard_ns, out->rate) : -frames_in(heard_ns - now, out->rate));
	if (at < 0)
		return false;
	*frame = (uint64_t)at < played ? (uint64_t)at : played;
	return true;
}

void media_out_start(struct media_out *out)
{
	// a stop's play-out that ended starts the clock again, as a pause does
	bool drained = atomic_load(&out->holding) && atomic_load(&out->read) >= atomic_load(&out->hold_at);
	if (!atomic_load(&out->started) || drained)
		atomic_store(&out->started_ns, now_ns());
	atomic_store(&out->holding, false);
	atomic_store(&out->started, true);
}

void media_out_pause(struct media_out *out)
{
	credit(out);
	take(out);
	atomic_store(&out->started, false);
	give(out);
}

void media_out_stop(struct media_out *out)
{
	if (atomic_load(&out->started) && !atomic_load(&out->holding)) {
		atomic_store(&out->hold_at, atomic_load(&out->written));
		atomic_store(&out->holding, true);
	}
}

void media_out_flush(struct media_out *out)
{
	credit(out);
	take(out);
	uint64_t written = atomic_load(&out->written);
	atomic_store(&out->read, written);
	if (atomic_load(&out->holding))
		atomic_store(&out->hold_at, written);
	give(out);
}

void media_out_gain(struct media_out *out, float left, float right)
{
	atomic_store(&out->left, left);
	atomic_store(&out->right, right);
}

void media_out_close(struct media_out *out)
{
	take(out);
	atomic_store(&out->started, false);
	give(out);
	dispatch_async(queue, ^{
		for (struct media_out **at = &streams; *at; at = &(*at)->next) {
			if (*at == out) {
				*at = out->next;
				break;
			}
		}
		if (out->node) {
			[engine detachNode:(__bridge AVAudioSourceNode *)out->node];
			CFRelease(out->node);
		}
		if (!streams)
			schedule_idle_stop();
		CFRelease(out->box); // frees out once the engine let its render blocks go
	});
}

void media_ios_voices_started(void)
{
	dispatch_async(queue, ^{
		start_engine();
		if (!streams)
			schedule_idle_stop();
	});
}

int media_out_rate(void)
{
	media_ios_set_up();
	return atomic_load(&device_rate);
}

int media_out_frames_per_buffer(void)
{
	media_ios_set_up();
	return atomic_load(&device_frames);
}

#ifdef ATL_TEST_HOOKS
int atl_test_media_device_pass(int frames)
{
	media_ios_set_up();
	__block int now;
	dispatch_sync(queue, ^{
		static double own; // the IO buffer before the first ask
		AVAudioSession *session = AVAudioSession.sharedInstance;
		if (!own)
			own = session.IOBufferDuration;
		NSError *error;
		if (![session setPreferredIOBufferDuration:frames > 0 ? frames / session.sampleRate : own error:&error])
			NSLog(@"media: ios preferred IO buffer: %@", error);
		now = (int)lround(session.IOBufferDuration * session.sampleRate);
	});
	return now;
}
#endif
