/* SPDX-License-Identifier: MIT */
#import <AVFAudio/AVFAudio.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "src/backends/media/ios/setup.h"
#include "src/slots/device.h"
#include "src/slots/media.h"

// a configuration change comes in bursts: one rebuild this long after the first
#define REBUILD_DELAY_NS (100 * 1000000LL)
#define TAP_FRAMES 4096
#define TAP_PASS_MAX_MS 400 // installTapOnBus's range is 100 to 400 ms a pass, whatever it is asked

/* The capture engine is apart from out.m's, which never touches an input node: it runs, and iOS's
 * microphone indicator shows, only while a stream captures. Its input tap runs on a thread of its
 * own, not a realtime one: it converts to each capturing stream's format into the stream's ring,
 * frames that don't fit are lost. The ring has one writer, the tap, and one reader at a time. */
struct media_in {
	int frame_bytes;
	uint64_t capacity;
	char *ring;
	_Atomic uint64_t written, read;
	pthread_mutex_t lock;
	pthread_cond_t came; // the tap's word to a waiter, with lock
	void *format;        // AVAudioFormat, retained
	// on the session queue, as capturing; the tap reads them under tap_lock
	struct media_in *next;
	void *converter; // AVAudioConverter, retained, from the tap's format
};

static pthread_mutex_t tap_lock = PTHREAD_MUTEX_INITIALIZER;
// on the session queue, as the rest
static struct media_in *capturing;
static AVAudioEngine *capture;
static AVAudioFormat *tap_format; // the input's while the tap is on
static id capture_observer;
static bool rebuild_pending;

static void write_ring(struct media_in *in, const char *frames, uint64_t n)
{
	uint64_t written = atomic_load_explicit(&in->written, memory_order_relaxed);
	uint64_t room = in->capacity - (written - atomic_load_explicit(&in->read, memory_order_acquire));
	if (n > room)
		n = room;
	for (uint64_t i = 0; i < n; i++)
		memcpy(in->ring + ((written + i) % in->capacity) * in->frame_bytes, frames + i * in->frame_bytes, in->frame_bytes);
	atomic_store_explicit(&in->written, written + n, memory_order_release);
	pthread_mutex_lock(&in->lock);
	pthread_cond_broadcast(&in->came);
	pthread_mutex_unlock(&in->lock);
}

// on the tap's thread
static void tap(AVAudioPCMBuffer *buffer)
{
	pthread_mutex_lock(&tap_lock);
	for (struct media_in *in = capturing; in; in = in->next) {
		AVAudioConverter *converter = (__bridge AVAudioConverter *)in->converter;
		if (!converter)
			continue;
		AVAudioFormat *format = (__bridge AVAudioFormat *)in->format;
		AVAudioFrameCount frames = (AVAudioFrameCount)((uint64_t)buffer.frameLength * format.sampleRate / buffer.format.sampleRate) + 16;
		AVAudioPCMBuffer *converted = [[AVAudioPCMBuffer alloc] initWithPCMFormat:format frameCapacity:frames];
		__block bool given = false;
		NSError *error;
		AVAudioConverterOutputStatus status = [converter convertToBuffer:converted
		                                                           error:&error
		                                              withInputFromBlock:^AVAudioBuffer *(AVAudioPacketCount count, AVAudioConverterInputStatus *input) {
			                                              if (given) {
				                                              *input = AVAudioConverterInputStatus_NoDataNow;
				                                              return nil;
			                                              }
			                                              given = true;
			                                              *input = AVAudioConverterInputStatus_HaveData;
			                                              return buffer;
		                                              }];
		if (status == AVAudioConverterOutputStatus_Error) {
			NSLog(@"media: ios capture didn't convert: %@", error);
			continue;
		}
		write_ring(in, converted.audioBufferList->mBuffers[0].mData, converted.frameLength);
	}
	pthread_mutex_unlock(&tap_lock);
}

// on the session queue, under tap_lock
static void make_converter(struct media_in *in)
{
	if (in->converter)
		CFRelease(in->converter);
	in->converter = NULL;
	if (!tap_format)
		return;
	AVAudioConverter *converter = [[AVAudioConverter alloc] initFromFormat:tap_format toFormat:(__bridge AVAudioFormat *)in->format];
	if (!converter) {
		NSLog(@"media: ios capture can't convert %@ to %@", tap_format, (__bridge AVAudioFormat *)in->format);
		return;
	}
	in->converter = (__bridge_retained void *)converter;
}

// on the session queue
static void stop_capture(void)
{
	if (!capture)
		return;
	if (tap_format) {
		[capture.inputNode removeTapOnBus:0];
		pthread_mutex_lock(&tap_lock);
		tap_format = nil;
		for (struct media_in *in = capturing; in; in = in->next)
			make_converter(in);
		pthread_mutex_unlock(&tap_lock);
	}
	[capture stop];
}

static void schedule_rebuild(void);

/* On the session queue: the engine starts for the capturing streams once the session can record:
 * an input node read before the category is the record one has no channels, and installing a tap
 * on it throws. */
static void start_capture(void)
{
	if (!capturing || capture.isRunning || media_ios_engine_held())
		return;
	AVAudioSession *session = AVAudioSession.sharedInstance;
	if (![session.category isEqualToString:AVAudioSessionCategoryPlayAndRecord] || !session.isInputAvailable) {
		NSLog(@"media: ios capture waits: category %@, input available %d", session.category, session.isInputAvailable);
		return;
	}
	if (!capture)
		capture = [AVAudioEngine new];
	AVAudioInputNode *input = capture.inputNode;
	if (!tap_format) {
		AVAudioFormat *format = [input outputFormatForBus:0];
		if (format.channelCount == 0 || format.sampleRate == 0) {
			NSLog(@"media: ios capture waits: the input has no format (%@)", format);
			return;
		}
		@try {
			[input installTapOnBus:0
			            bufferSize:TAP_FRAMES
			                format:format
			                 block:^(AVAudioPCMBuffer *buffer, AVAudioTime *when) {
				                 @autoreleasepool {
					                 tap(buffer);
				                 }
			                 }];
		} @catch (NSException *exception) {
			NSLog(@"media: ios capture's tap wasn't installed: %@", exception);
			return;
		}
		pthread_mutex_lock(&tap_lock);
		tap_format = format;
		for (struct media_in *in = capturing; in; in = in->next)
			make_converter(in);
		pthread_mutex_unlock(&tap_lock);
	}
	NSError *error;
	@try {
		if (![capture startAndReturnError:&error]) {
			NSLog(@"media: ios capture didn't start: %@", error);
			return;
		}
	} @catch (NSException *exception) {
		NSLog(@"media: ios capture didn't start: %@", exception);
		return;
	}
	// observed once started: a change the start itself posts can't start a rebuild loop
	if (!capture_observer) {
		capture_observer = [NSNotificationCenter.defaultCenter addObserverForName:AVAudioEngineConfigurationChangeNotification
		                                                                   object:capture
		                                                                    queue:nil
		                                                               usingBlock:^(NSNotification *note) {
			                                                               // drops a note queued before a rebuild removed its observer
			                                                               dispatch_async(media_ios_queue(), ^{
				                                                               if (note.object == capture)
					                                                               schedule_rebuild();
			                                                               });
		                                                               }];
	}
}

// on the session queue: the engine stopped itself; a new one reads the new input's format
static void schedule_rebuild(void)
{
	if (rebuild_pending)
		return;
	rebuild_pending = true;
	dispatch_after(dispatch_time(DISPATCH_TIME_NOW, REBUILD_DELAY_NS), media_ios_queue(), ^{
		rebuild_pending = false;
		NSLog(@"media: ios capture configuration changed, rebuilding");
		[NSNotificationCenter.defaultCenter removeObserver:capture_observer];
		capture_observer = nil;
		stop_capture();
		capture = nil;
		start_capture();
	});
}

void media_ios_capture_stop(void)
{
	stop_capture();
}

void media_ios_capture_restart(void)
{
	start_capture();
}

struct media_in *media_in_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	if (rate <= 0 || channels < 1 || buffer_frames <= 0)
		return NULL;
	if (device_access_get(DEVICE_ACCESS_MICROPHONE) != DEVICE_ACCESS_GRANTED)
		return NULL;
	media_ios_set_up();
	@autoreleasepool {
		bool is_float = encoding == MEDIA_ENCODING_PCM_FLOAT;
		// nil past two channels, which need a channel layout: the stream stays unopened
		AVAudioFormat *format = [[AVAudioFormat alloc] initWithCommonFormat:is_float ? AVAudioPCMFormatFloat32 : AVAudioPCMFormatInt16
		                                                         sampleRate:rate
		                                                           channels:channels
		                                                        interleaved:YES];
		if (!format)
			return NULL;
		struct media_in *in = calloc(1, sizeof(*in));
		if (!in)
			abort();
		in->frame_bytes = channels * (is_float ? sizeof(float) : sizeof(int16_t));
		// a tap pass comes at once: the ring holds the stream's buffer plus one pass
		in->capacity = (uint64_t)buffer_frames + (uint64_t)rate * TAP_PASS_MAX_MS / 1000;
		in->ring = malloc(in->capacity * in->frame_bytes);
		if (!in->ring)
			abort();
		pthread_mutex_init(&in->lock, NULL);
		pthread_cond_init(&in->came, NULL);
		in->format = (__bridge_retained void *)format;
		return in;
	}
}

int media_in_read(struct media_in *in, void *data, int frames)
{
	uint64_t read = atomic_load_explicit(&in->read, memory_order_relaxed);
	uint64_t ready = atomic_load_explicit(&in->written, memory_order_acquire) - read;
	uint64_t n = ready < (uint64_t)frames ? ready : (uint64_t)frames;
	for (uint64_t i = 0; i < n; i++)
		memcpy((char *)data + i * in->frame_bytes, in->ring + ((read + i) % in->capacity) * in->frame_bytes, in->frame_bytes);
	atomic_store_explicit(&in->read, read + n, memory_order_release);
	return (int)n;
}

void media_in_wait(struct media_in *in, int max_ms)
{
	struct timespec until;
	clock_gettime(CLOCK_REALTIME, &until); // Darwin condvars' clock
	until.tv_sec += max_ms / 1000;
	until.tv_nsec += (long)(max_ms % 1000) * 1000000;
	if (until.tv_nsec >= 1000000000) {
		until.tv_sec++;
		until.tv_nsec -= 1000000000;
	}
	pthread_mutex_lock(&in->lock);
	if (atomic_load(&in->written) == atomic_load(&in->read))
		pthread_cond_timedwait(&in->came, &in->lock, &until);
	pthread_mutex_unlock(&in->lock);
}

// on the session queue
static bool listed(struct media_in *in)
{
	for (struct media_in *at = capturing; at; at = at->next) {
		if (at == in)
			return true;
	}
	return false;
}

// on the session queue
static void unlist(struct media_in *in)
{
	pthread_mutex_lock(&tap_lock);
	for (struct media_in **at = &capturing; *at; at = &(*at)->next) {
		if (*at == in) {
			*at = in->next;
			break;
		}
	}
	pthread_mutex_unlock(&tap_lock);
	if (!capturing)
		stop_capture();
}

/* The session's record category comes first: ATLAudioFocus sets it before the start, on the same
 * queue. */
void media_in_start(struct media_in *in)
{
	@autoreleasepool {
		dispatch_async(media_ios_queue(), ^{
			if (listed(in))
				return;
			pthread_mutex_lock(&tap_lock);
			in->next = capturing;
			capturing = in;
			make_converter(in);
			pthread_mutex_unlock(&tap_lock);
			start_capture();
		});
	}
}

void media_in_stop(struct media_in *in)
{
	@autoreleasepool {
		dispatch_async(media_ios_queue(), ^{
			unlist(in);
		});
	}
}

void media_in_close(struct media_in *in)
{
	@autoreleasepool {
		dispatch_async(media_ios_queue(), ^{
			unlist(in);
			if (in->converter)
				CFRelease(in->converter);
			CFRelease(in->format);
			pthread_mutex_destroy(&in->lock);
			pthread_cond_destroy(&in->came);
			free(in->ring);
			free(in);
		});
	}
}
