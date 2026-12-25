/* SPDX-License-Identifier: MIT */
#import <AVFoundation/AVFoundation.h>
#import <MediaToolbox/MediaToolbox.h>
#include <math.h>
#include <stdatomic.h>
#include <stdlib.h>

#include "src/backends/media/ios/setup.h"
#include "src/shared/upcall.h"
#include "src/slots/media.h"

/* A player is an AVQueuePlayer with one item, and while it loops with further ones of the same source
 * behind it. All of it runs on the session queue; AVPlayer's calls back hop there. */

// a URL that isn't prepared after this long, or waits this long for data, has failed
#define STALL_MS 60000
// from iOS pausing a player to it playing on
#define PLAY_ON_MS 500
// a looping player's queue holds at least this much sound, for the time a passed item takes to be replaced
#define LOOP_AHEAD_MS 1000
#define LOOP_ITEMS_MAX 20
// a place this near to the end is the end
#define END_MS 5

/* The gains of a player with two different ones: AVPlayer has a single volume, so a tap in the items
 * lowers the quieter side. */
struct balance {
	atomic_int refs;
	_Atomic float left, right; // of the volume
};

static void balance_drop(struct balance *balance)
{
	if (atomic_fetch_sub(&balance->refs, 1) == 1)
		free(balance);
}

struct tap {
	struct balance *balance;
	bool interleaved, usable;
};

static void tap_init(MTAudioProcessingTapRef tap, void *balance, void **storage)
{
	struct tap *own = calloc(1, sizeof(*own));
	if (!own)
		abort();
	own->balance = balance;
	*storage = own;
}

static void tap_finalize(MTAudioProcessingTapRef tap)
{
	struct tap *own = MTAudioProcessingTapGetStorage(tap);
	balance_drop(own->balance);
	free(own);
}

static void one_volume(void)
{
	static dispatch_once_t once;
	dispatch_once(&once, ^{
		NSLog(@"media: ios player: this source has one volume, the louder side's");
	});
}

static void tap_prepare(MTAudioProcessingTapRef tap, CMItemCount max, const AudioStreamBasicDescription *format)
{
	struct tap *own = MTAudioProcessingTapGetStorage(tap);
	own->interleaved = !(format->mFormatFlags & kAudioFormatFlagIsNonInterleaved);
	own->usable = format->mFormatFlags & kAudioFormatFlagIsFloat && format->mBitsPerChannel == 32 && format->mChannelsPerFrame == 2;
	if (!own->usable)
		one_volume();
}

static void scale(float *samples, CMItemCount n, int step, float gain)
{
	for (CMItemCount i = 0; i < n; i++)
		samples[i * step] *= gain;
}

// the render thread's
static void tap_process(MTAudioProcessingTapRef tap, CMItemCount wanted, MTAudioProcessingTapFlags flags, AudioBufferList *data,
                        CMItemCount *frames, MTAudioProcessingTapFlags *flags_out)
{
	if (MTAudioProcessingTapGetSourceAudio(tap, wanted, data, flags_out, NULL, frames)) {
		*frames = 0;
		return;
	}
	struct tap *own = MTAudioProcessingTapGetStorage(tap);
	if (!own->usable || data->mNumberBuffers < (own->interleaved ? 1 : 2))
		return;
	float left = atomic_load_explicit(&own->balance->left, memory_order_relaxed);
	float right = atomic_load_explicit(&own->balance->right, memory_order_relaxed);
	float *first = data->mBuffers[0].mData;
	scale(first, *frames, own->interleaved ? 2 : 1, left);
	scale(own->interleaved ? first + 1 : data->mBuffers[1].mData, *frames, own->interleaved ? 2 : 1, right);
}

@interface DinePlayer : NSObject {
@public
	uint64_t token;
	struct media_ios_vorbis *vorbis; // plays in place of the rest
	bool ended;                      // failed or closed: no event any more
	AVURLAsset *asset;
	AVQueuePlayer *player;
	NSMutableArray<AVPlayerItem *> *items; // the observed ones, in the player's queue
	bool remote, prepared;
	bool playing, loop, completed;
	bool end_untold; // reached as a pause came
	int duration;    // ms, -1: unknown
	int percent;
	struct balance *balance; // NULL until the sides differ
	atomic_uint seeks;
	bool seeking;            // the last one of them is under way
	bool tell;               // it gets a SEEKED
	int target;              // its place in ms
	int played_on_at;        // where it stood as iOS paused it, -1: it didn't
	unsigned waits;
	bool waiting;
}
@end

static NSMutableArray<DinePlayer *> *players; // on the session queue
static char status_context, loaded_context, control_context;

static DinePlayer *of(struct media_player *player)
{
	return (__bridge DinePlayer *)(void *)player;
}

static void on_queue(void (^block)(void))
{
	@autoreleasepool {
		dispatch_async(media_ios_queue(), block);
	}
}

static void on_queue_wait(void (^block)(void))
{
	@autoreleasepool {
		dispatch_sync(media_ios_queue(), block);
	}
}

static int ms_of(CMTime time)
{
	return CMTIME_IS_NUMERIC(time) ? (int)lround(CMTimeGetSeconds(time) * 1000) : -1;
}

/* The items. */

static int channels_of(AVAssetTrack *track)
{
	CMAudioFormatDescriptionRef format = (__bridge CMAudioFormatDescriptionRef)track.formatDescriptions.firstObject;
	const AudioStreamBasicDescription *basic = format ? CMAudioFormatDescriptionGetStreamBasicDescription(format) : NULL;
	return basic ? (int)basic->mChannelsPerFrame : 0;
}

/* A mono source has two sides only in a stereo tap. iOS 27.2 ignores what a PostEffects tap with a
 * preferred format writes, and PreEffects lengthens a loop's gap: a stereo source takes the plain one. */
static OSStatus create_tap(int channels, const MTAudioProcessingTapCallbacks *callbacks, MTAudioProcessingTapRef *tap)
{
	if (channels != 2) {
		if (@available(iOS 27, *)) {
			AVAudioFormat *stereo = [[AVAudioFormat alloc] initStandardFormatWithSampleRate:44100 channels:2];
			return MTAudioProcessingTapCreateWithPreferredFormat(NULL, callbacks, kMTAudioProcessingTapCreationFlag_PreEffects, stereo.formatDescription, tap);
		}
	}
	return MTAudioProcessingTapCreate(NULL, callbacks, kMTAudioProcessingTapCreationFlag_PostEffects, tap);
}

static void add_tap(DinePlayer *p, AVPlayerItem *item)
{
	NSMutableArray<AVAudioMixInputParameters *> *inputs = [NSMutableArray new];
	for (AVAssetTrack *track in p->asset.tracks) {
		if (![track.mediaType isEqualToString:AVMediaTypeAudio])
			continue;
		MTAudioProcessingTapCallbacks callbacks = {.version = kMTAudioProcessingTapCallbacksVersion_0};
		callbacks.clientInfo = p->balance;
		callbacks.init = tap_init;
		callbacks.finalize = tap_finalize;
		callbacks.prepare = tap_prepare;
		callbacks.process = tap_process;
		MTAudioProcessingTapRef tap;
		atomic_fetch_add(&p->balance->refs, 1);
		if (create_tap(channels_of(track), &callbacks, &tap)) {
			balance_drop(p->balance);
			continue;
		}
		AVMutableAudioMixInputParameters *input = [AVMutableAudioMixInputParameters audioMixInputParametersWithTrack:track];
		input.audioTapProcessor = tap;
		CFRelease(tap);
		[inputs addObject:input];
	}
	if (!inputs.count) { // HLS: no tap gets its sound
		one_volume();
		return;
	}
	AVMutableAudioMix *mix = [AVMutableAudioMix audioMix];
	mix.inputParameters = inputs;
	item.audioMix = mix;
}

static AVPlayerItem *new_item(DinePlayer *p)
{
	AVPlayerItem *item = [AVPlayerItem playerItemWithAsset:p->asset automaticallyLoadedAssetKeys:@[@"duration", @"tracks"]];
	item.audioTimePitchAlgorithm = AVAudioTimePitchAlgorithmTimeDomain;
	if (p->balance)
		add_tap(p, item);
	[item addObserver:p forKeyPath:@"status" options:0 context:&status_context];
	if (p->remote)
		[item addObserver:p forKeyPath:@"loadedTimeRanges" options:0 context:&loaded_context];
	NSNotificationCenter *center = NSNotificationCenter.defaultCenter;
	[center addObserver:p selector:@selector(playedToEnd:) name:AVPlayerItemDidPlayToEndTimeNotification object:item];
	[center addObserver:p selector:@selector(failedToPlay:) name:AVPlayerItemFailedToPlayToEndTimeNotification object:item];
	[p->items addObject:item];
	return item;
}

static void forget_item(DinePlayer *p, AVPlayerItem *item)
{
	[item removeObserver:p forKeyPath:@"status" context:&status_context];
	if (p->remote)
		[item removeObserver:p forKeyPath:@"loadedTimeRanges" context:&loaded_context];
	[NSNotificationCenter.defaultCenter removeObserver:p name:nil object:item];
	[p->items removeObjectIdenticalTo:item];
}

static void complete(DinePlayer *p)
{
	p->completed = true;
	p->playing = p->end_untold = false;
	[p->player pause];
	atl_upcall_media_player(p->token, MEDIA_PLAYER_COMPLETED, 0, 0);
}

static void reach_end(DinePlayer *p)
{
	if (p->playing)
		complete(p);
	else
		p->end_untold = true;
}

// a looping player's queue is full again, one that loops no more keeps the item that plays
static void set_queue(DinePlayer *p)
{
	bool loops = p->loop && p->duration > 0;
	NSArray<AVPlayerItem *> *queued = p->player.items;
	if (loops) {
		NSUInteger wanted = MIN(2 + LOOP_AHEAD_MS / p->duration, LOOP_ITEMS_MAX);
		for (NSUInteger n = queued.count; n < wanted; n++)
			[p->player insertItem:new_item(p) afterItem:nil];
		p->player.actionAtItemEnd = AVPlayerActionAtItemEndAdvance;
	} else {
		p->player.actionAtItemEnd = AVPlayerActionAtItemEndPause;
		AVPlayerItem *current = p->player.currentItem;
		for (AVPlayerItem *item in queued) {
			if (item != current)
				[p->player removeItem:item];
		}
		// current ended meanwhile and its successor went with the rest
		if (!p->player.currentItem) {
			[p->player insertItem:new_item(p) afterItem:nil];
			if (!p->seeking)
				reach_end(p);
		}
	}
	queued = p->player.items;
	for (AVPlayerItem *item in [p->items copy]) {
		if (![queued containsObject:item])
			forget_item(p, item);
	}
}

/* The states. */

static void let_go(DinePlayer *p)
{
	p->ended = true;
	if (p->player) {
		[p->player removeObserver:p forKeyPath:@"timeControlStatus" context:&control_context];
		for (AVPlayerItem *item in [p->items copy])
			forget_item(p, item);
		[p->player pause];
		[p->player removeAllItems];
		p->player = nil;
	}
	if (p->vorbis)
		media_ios_vorbis_close(p->vorbis);
	p->vorbis = NULL;
	if (p->balance)
		balance_drop(p->balance);
	p->balance = NULL;
}

static enum media_player_error error_of(NSError *error)
{
	for (; error; error = error.userInfo[NSUnderlyingErrorKey]) {
		if ([error.domain isEqualToString:NSURLErrorDomain])
			return error.code == NSURLErrorTimedOut ? MEDIA_PLAYER_ERROR_TIMED_OUT : MEDIA_PLAYER_ERROR_IO;
		if ([error.domain isEqualToString:NSPOSIXErrorDomain] || [error.domain isEqualToString:NSCocoaErrorDomain])
			return MEDIA_PLAYER_ERROR_IO;
		if (![error.domain isEqualToString:AVFoundationErrorDomain])
			continue;
		switch (error.code) {
		case AVErrorFileFormatNotRecognized:
		case AVErrorDecoderNotFound:
		case AVErrorOperationNotSupportedForAsset:
		case AVErrorIncompatibleAsset:
		case AVErrorContentIsProtected:
		case AVErrorFormatUnsupported:
			return MEDIA_PLAYER_ERROR_UNSUPPORTED;
		case AVErrorFileFailedToParse:
		case AVErrorFailedToParse:
		case AVErrorDecodeFailed:
		case AVErrorInvalidSourceMedia:
		case AVErrorUndecodableMediaData:
			return MEDIA_PLAYER_ERROR_MALFORMED;
		case AVErrorServerIncorrectlyConfigured:
		case AVErrorContentIsUnavailable:
			return MEDIA_PLAYER_ERROR_IO;
		}
	}
	return MEDIA_PLAYER_ERROR_UNKNOWN;
}

static void fail(DinePlayer *p, enum media_player_error error)
{
	let_go(p);
	atl_upcall_media_player(p->token, MEDIA_PLAYER_ERROR, MEDIA_PLAYER_ERROR_UNKNOWN, error);
}

static void fail_with(DinePlayer *p, NSError *error)
{
	NSLog(@"media: ios player: %@", error);
	fail(p, error_of(error));
}

static int stall_ms(void)
{
#ifdef ATL_TEST_HOOKS
	const char *env = getenv("ATL_TEST_PLAYER_STALL_MS");
	if (env)
		return atoi(env);
#endif
	return STALL_MS;
}

static void watch_stall(DinePlayer *p, bool waiting)
{
	if (waiting == p->waiting)
		return;
	p->waiting = waiting;
	unsigned wait = ++p->waits;
	if (!waiting)
		return;
	__weak DinePlayer *weak = p;
	dispatch_after(dispatch_time(DISPATCH_TIME_NOW, stall_ms() * (int64_t)NSEC_PER_MSEC), media_ios_queue(), ^{
		DinePlayer *still = weak;
		if (still && !still->ended && still->waiting && still->waits == wait)
			fail(still, MEDIA_PLAYER_ERROR_TIMED_OUT);
	});
}

// a paused player that prepares or seeks may wait for data too; in the background none gets any
static void check_stall(DinePlayer *p)
{
	bool waits = !p->prepared || p->seeking || p->player.timeControlStatus == AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate;
	watch_stall(p, waits && !media_ios_engine_held());
}

static void item_status(DinePlayer *p, AVPlayerItem *item);

// plays if it should; starting an AVPlayer activates the session, so none starts while that is held
static void run(DinePlayer *p)
{
	if (!p->playing || !p->prepared || p->seeking || media_ios_engine_held())
		return;
	if (p->end_untold) {
		if (!p->loop || p->duration <= 0) {
			complete(p);
			return;
		}
		p->end_untold = false;
		[p->player advanceToNextItem];
		set_queue(p);
		item_status(p, p->player.currentItem); // it may have failed while it waited
	}
	[p->player play];
#ifdef ATL_TEST_HOOKS
	const char *pauses = getenv("ATL_TEST_PLAYER_PAUSES_MS"); // as iOS may, that long after a start by the app
	if (pauses && p->played_on_at == -1) {
		__weak DinePlayer *weak = p;
		dispatch_after(dispatch_time(DISPATCH_TIME_NOW, atoi(pauses) * (int64_t)NSEC_PER_MSEC), media_ios_queue(), ^{
			DinePlayer *still = weak;
			[still->player pause];
		});
	}
#endif
}

static bool stopped_by_host(DinePlayer *p)
{
	return !p->ended && p->playing && p->prepared && !p->seeking && !p->end_untold && !media_ios_engine_held()
	       && p->player.timeControlStatus == AVPlayerTimeControlStatusPaused;
}

// iOS may pause a player by itself; at once an interruption or an end may still be about to be told. One that
// got nowhere since stays paused.
static void play_on(DinePlayer *p)
{
	if (!stopped_by_host(p))
		return;
	__weak DinePlayer *weak = p;
	dispatch_after(dispatch_time(DISPATCH_TIME_NOW, PLAY_ON_MS * (int64_t)NSEC_PER_MSEC), media_ios_queue(), ^{
		DinePlayer *still = weak;
		if (!still || !stopped_by_host(still))
			return;
		int at = ms_of(still->player.currentTime);
		if (at == still->played_on_at)
			return;
		still->played_on_at = at;
		NSLog(@"media: ios player: iOS paused it at %d ms", at);
		run(still);
	});
}

static void seek_item(DinePlayer *p, int ms, CMTime before, CMTime after, bool again)
{
	unsigned seek = ++p->seeks;
	[p->player seekToTime:CMTimeMake(ms, 1000) toleranceBefore:before toleranceAfter:after completionHandler:^(BOOL finished) {
		on_queue(^{
			if (p->ended || seek != p->seeks)
				return;
			// the item it was for ended under it: a loop's next one takes it
			if (!finished && !again) {
				seek_item(p, ms, before, after, true);
				return;
			}
			p->seeking = false;
			check_stall(p);
			p->end_untold = p->duration >= 0 && ms_of(p->player.currentTime) >= p->duration - END_MS;
			if (p->tell)
				atl_upcall_media_player(p->token, MEDIA_PLAYER_SEEKED, 0, 0);
			run(p);
		});
	}];
}

static void seek(DinePlayer *p, int ms, CMTime before, CMTime after, bool tell)
{
	p->seeking = true;
	p->tell = tell;
	p->target = ms;
	p->completed = p->end_untold = false;
	[p->player pause]; // so an end that comes before the SEEKED is an old one
	watch_stall(p, false); // its own time to wait
	check_stall(p);
	seek_item(p, ms, before, after, false);
}

// seeks: the player's as it ended; after a later one the player went on from there
static void item_ended(DinePlayer *p, AVPlayerItem *item, unsigned seeks)
{
	if (p->ended || p->completed)
		return;
	bool stands = item == p->player.currentItem && !p->seeking && seeks == p->seeks;
	if (p->loop && p->duration > 0) {
		// one that began to loop at its end is paused there
		if (stands && p->player.rate == 0)
			p->end_untold = true;
		set_queue(p);
		item_status(p, p->player.currentItem);
		run(p);
	} else if (stands) {
		reach_end(p);
	}
}

static void item_loaded(DinePlayer *p, AVPlayerItem *item)
{
	if (p->ended || !p->prepared || p->duration <= 0 || item != p->player.currentItem)
		return;
	CMTime now = item.currentTime;
	for (NSValue *value in item.loadedTimeRanges) {
		CMTimeRange range = value.CMTimeRangeValue;
		if (!CMTimeRangeContainsTime(range, now))
			continue;
		int percent = MIN(100, (int)(100LL * ms_of(CMTimeRangeGetEnd(range)) / p->duration));
		if (percent > p->percent) {
			p->percent = percent;
			atl_upcall_media_player(p->token, MEDIA_PLAYER_BUFFERED, percent, 0);
		}
	}
}

static void item_status(DinePlayer *p, AVPlayerItem *item)
{
	if (p->ended || item != p->player.currentItem)
		return;
	if (item.status == AVPlayerItemStatusFailed) {
		fail_with(p, item.error);
	} else if (item.status == AVPlayerItemStatusReadyToPlay && !p->prepared) {
		p->prepared = true;
		p->duration = ms_of(item.duration);
		if (p->duration < 0 && p->player.defaultRate != 1) {
			NSLog(@"media: ios player: a live source plays at speed 1");
			p->player.defaultRate = 1;
		}
		if (p->balance)
			add_tap(p, item);
		set_queue(p);
		check_stall(p);
		atl_upcall_media_player(p->token, MEDIA_PLAYER_PREPARED, p->duration, p->duration < 0);
		if (p->remote)
			item_loaded(p, item);
	}
}

@implementation DinePlayer

- (void)observeValueForKeyPath:(NSString *)path ofObject:(id)object change:(NSDictionary *)change context:(void *)context
{
	on_queue(^{
		if (context == &status_context)
			item_status(self, object);
		else if (context == &loaded_context)
			item_loaded(self, object);
		else if (!self->ended) {
			check_stall(self);
			play_on(self);
		}
	});
}

- (void)playedToEnd:(NSNotification *)note
{
	unsigned at = seeks;
	on_queue(^{
		item_ended(self, note.object, at);
	});
}

- (void)failedToPlay:(NSNotification *)note
{
	on_queue(^{
		if (!self->ended && note.object == self->player.currentItem)
			fail_with(self, note.userInfo[AVPlayerItemFailedToPlayToEndTimeErrorKey]);
	});
}

@end

void media_ios_players_hold(void)
{
	for (DinePlayer *p in players) {
		[p->player pause];
		watch_stall(p, false);
		if (p->vorbis)
			media_ios_vorbis_hold(p->vorbis, true);
	}
}

void media_ios_players_resume(void)
{
	bool held = media_ios_engine_held();
	for (DinePlayer *p in players) {
		if (p->player) {
			check_stall(p);
			run(p);
		}
		if (p->vorbis)
			media_ios_vorbis_hold(p->vorbis, held);
	}
}

/* The slot. */

static void open_asset(DinePlayer *p, NSURL *url, NSDictionary *options)
{
	p->asset = [AVURLAsset URLAssetWithURL:url options:options];
	p->items = [NSMutableArray new];
	p->player = [AVQueuePlayer new];
	p->player.actionAtItemEnd = AVPlayerActionAtItemEndPause;
	[p->player addObserver:p forKeyPath:@"timeControlStatus" options:0 context:&control_context];
	[p->player insertItem:new_item(p) afterItem:nil];
	check_stall(p);
}

static void open_file(DinePlayer *p, NSString *path)
{
	char magic[4] = {0};
	FILE *file = fopen(path.fileSystemRepresentation, "rb");
	if (!file) {
		fail(p, MEDIA_PLAYER_ERROR_IO);
		return;
	}
	fread(magic, 1, sizeof(magic), file);
	rewind(file);
	if (!memcmp(magic, "OggS", 4)) {
		p->vorbis = media_ios_vorbis_open(p->token, file, media_ios_engine_held());
		return;
	}
	uint32_t type = media_ios_file_type(fileno(file), NULL);
	fclose(file);
	NSMutableDictionary *options = [@{AVURLAssetPreferPreciseDurationAndTimingKey: @YES} mutableCopy];
	// a resource's copy has no extension
	options[AVURLAssetOverrideMIMETypeKey] = media_ios_mime(type);
	open_asset(p, [NSURL fileURLWithPath:path], options);
}

static void open_url(DinePlayer *p, NSString *address, NSString *user_agent, NSArray<NSString *> *cookies)
{
	NSURL *url = [NSURL URLWithString:address];
	if (!url) {
		fail(p, MEDIA_PLAYER_ERROR_IO);
		return;
	}
	NSMutableDictionary *options = [NSMutableDictionary new];
	options[AVURLAssetHTTPUserAgentKey] = user_agent;
	NSMutableArray<NSHTTPCookie *> *parsed = [NSMutableArray new];
	for (NSString *cookie in cookies)
		[parsed addObjectsFromArray:[NSHTTPCookie cookiesWithResponseHeaderFields:@{@"Set-Cookie": cookie} forURL:url]];
	if (parsed.count)
		options[AVURLAssetHTTPCookiesKey] = parsed;
	p->remote = true;
	open_asset(p, url, options);
}

struct media_player *media_player_open(uint64_t token, const struct media_player_source *source)
{
	media_ios_set_up();
	@autoreleasepool {
		DinePlayer *p = [DinePlayer new];
		p->token = token;
		p->duration = -1;
		bool remote = !strncasecmp(source->path, "http://", 7) || !strncasecmp(source->path, "https://", 8);
		NSString *path = remote ? [NSString stringWithUTF8String:source->path]
		                        : [NSFileManager.defaultManager stringWithFileSystemRepresentation:source->path length:strlen(source->path)];
		NSString *user_agent = source->user_agent ? [NSString stringWithUTF8String:source->user_agent] : nil;
		NSMutableArray<NSString *> *cookies = [NSMutableArray new];
		for (const char *const *cookie = source->cookies; cookie && *cookie; cookie++) {
			NSString *string = [NSString stringWithUTF8String:*cookie];
			if (string)
				[cookies addObject:string];
		}
		on_queue(^{
			if (!players)
				players = [NSMutableArray new];
			[players addObject:p];
			if (remote)
				open_url(p, path ?: @"", user_agent, cookies);
			else
				open_file(p, path);
		});
		return (__bridge_retained void *)p;
	}
}

void media_player_start(struct media_player *player)
{
	DinePlayer *p = of(player);
	on_queue(^{
		if (p->vorbis)
			media_ios_vorbis_start(p->vorbis);
		if (!p->player)
			return;
		p->playing = true;
		p->played_on_at = -1;
		if (p->completed)
			seek(p, 0, kCMTimeZero, kCMTimeZero, false);
		else
			run(p);
	});
}

void media_player_pause(struct media_player *player)
{
	DinePlayer *p = of(player);
	// waits: an end from before it must not be told after it
	on_queue_wait(^{
		if (p->vorbis)
			media_ios_vorbis_pause(p->vorbis);
		p->playing = false;
		[p->player pause];
	});
}

void media_player_seek(struct media_player *player, int ms, enum media_player_seek_mode mode)
{
	DinePlayer *p = of(player);
	bool exact = mode == MEDIA_PLAYER_SEEK_CLOSEST;
	CMTime before = exact || mode == MEDIA_PLAYER_SEEK_NEXT_SYNC ? kCMTimeZero : kCMTimePositiveInfinity;
	CMTime after = exact || mode == MEDIA_PLAYER_SEEK_PREVIOUS_SYNC ? kCMTimeZero : kCMTimePositiveInfinity;
	on_queue(^{
		if (p->vorbis)
			media_ios_vorbis_seek(p->vorbis, ms);
		if (p->player)
			seek(p, ms, before, after, true);
	});
}

void media_player_loop(struct media_player *player, bool loop)
{
	DinePlayer *p = of(player);
	on_queue(^{
		if (p->vorbis)
			media_ios_vorbis_loop(p->vorbis, loop);
		p->loop = loop;
		if (p->player && p->prepared) {
			set_queue(p);
			item_status(p, p->player.currentItem);
		}
	});
}

void media_player_gain(struct media_player *player, float left, float right)
{
	DinePlayer *p = of(player);
	on_queue(^{
		if (p->vorbis)
			media_ios_vorbis_gain(p->vorbis, left, right);
		if (!p->player)
			return;
		float volume = fmaxf(left, right);
		p->player.volume = volume;
		if (left != right && !p->balance) {
			p->balance = calloc(1, sizeof(*p->balance));
			if (!p->balance)
				abort();
			p->balance->refs = 1;
			p->balance->left = p->balance->right = 1;
			for (AVPlayerItem *item in p->prepared ? p->items : nil)
				add_tap(p, item);
		}
		if (p->balance && volume > 0) {
			atomic_store(&p->balance->left, left / volume);
			atomic_store(&p->balance->right, right / volume);
		}
	});
}

bool media_player_speed(struct media_player *player, float speed)
{
	DinePlayer *p = of(player);
	__block bool plays = true;
	on_queue_wait(^{
		// a live stream comes as fast as it plays
		plays = speed == 1 || (!p->vorbis && !(p->prepared && p->duration < 0));
		if (!plays || !p->player)
			return;
		p->player.defaultRate = speed;
		if (p->player.rate != 0)
			p->player.rate = speed;
	});
	return plays;
}

int media_player_position(struct media_player *player)
{
	DinePlayer *p = of(player);
	__block int ms = 0;
	on_queue_wait(^{
		if (p->vorbis)
			ms = media_ios_vorbis_position(p->vorbis);
		else if (p->completed)
			ms = p->duration;
		else if (p->seeking)
			ms = p->target;
		else if (p->prepared)
			ms = ms_of(p->player.currentTime);
		if (!p->vorbis && p->duration >= 0)
			ms = MIN(ms, p->duration);
		ms = MAX(ms, 0);
	});
	return ms;
}

void media_player_close(struct media_player *player)
{
	DinePlayer *p = (__bridge_transfer DinePlayer *)(void *)player;
	on_queue(^{
		let_go(p);
		[players removeObjectIdenticalTo:p];
		// KVO on the main queue may still be in p's observer: the last reference goes there
		dispatch_async(dispatch_get_main_queue(), ^{
			(void)p;
		});
	});
}
