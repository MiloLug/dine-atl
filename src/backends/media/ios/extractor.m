#import <AVFoundation/AVFoundation.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "src/backends/media/ios/setup.h"
#include "src/slots/media.h"

/* A file's audio tracks only, as iOS's codec list has no video. The packets' own times are Android's: they
 * count from the track's first packet, whatever an edit list says; the reader's range counts by the edit list. */

// a guess where nothing better is known, AOSP's
#define MAX_SAMPLE (128 * 1024 * 11 / 10)
// a sample of single PCM frames is at most this part of a second
#define PCM_PART 10
// iOS ends every reader when Dine leaves the screen; a new one is tried this often, this far apart, while Dine runs
#define TRIES 600
#define TRY_NS 100000000

static const struct {
	AudioFormatID id;
	const char *mime;
} known[] = {
	{kAudioFormatMPEG4AAC, "audio/mp4a-latm"},
	{kAudioFormatMPEG4AAC_HE, "audio/mp4a-latm"},
	{kAudioFormatMPEG4AAC_HE_V2, "audio/mp4a-latm"},
	{kAudioFormatMPEG4AAC_LD, "audio/mp4a-latm"},
	{kAudioFormatMPEG4AAC_ELD, "audio/mp4a-latm"},
	{kAudioFormatMPEG4AAC_ELD_SBR, "audio/mp4a-latm"},
	{kAudioFormatMPEG4AAC_ELD_V2, "audio/mp4a-latm"},
	{kAudioFormatMPEGD_USAC, "audio/mp4a-latm"},
	{kAudioFormatMPEGLayer3, "audio/mpeg"},
	{kAudioFormatOpus, "audio/opus"},
	{kAudioFormatFLAC, "audio/flac"},
	{kAudioFormatAMR, "audio/3gpp"},
	{kAudioFormatAMR_WB, "audio/amr-wb"},
	{kAudioFormatAC3, "audio/ac3"},
	{kAudioFormatEnhancedAC3, "audio/eac3"},
	{kAudioFormatALaw, "audio/g711-alaw"},
	{kAudioFormatULaw, "audio/g711-mlaw"},
	{kAudioFormatLinearPCM, "audio/raw"},
};

struct track {
	int64_t last_us; // the last packet's time
	CMTime shift;    // from a packet's own time to the asset's
	void *csd;       // csd-0
	int64_t delay_ns, preroll_ns;
	char *language;
};

struct media_extractor {
	CFTypeRef asset;     // AVURLAsset
	CFTypeRef cancelled; // dispatch_semaphore_t, signalled for good
	CFTypeRef found;     // NSArray<AVAssetTrack *>, one for each format
	int n;
	struct track *tracks;
	struct media_track_format *formats;
};

struct media_track {
	const struct media_extractor *extractor;
	int index;
	CFTypeRef reader, output; // AVAssetReader, AVAssetReaderTrackOutput; NULL: it reads no further
	CMSampleBufferRef buffer; // packets
	CMSampleBufferRef next;   // the ones behind buffer, if they were read already
	CMItemIndex at;           // the current sample's first packet in buffer
	CMItemCount packets;      // the current sample's, several where they are single PCM frames
	bool held;                // the current sample wasn't given yet
	bool interrupted;         // iOS ended the reader, not the file
	CMTime given;             // the last given packet's own time; invalid: none since the seek
	int64_t sought_us;
	enum media_player_seek_mode sought_mode;
	void *data;
	size_t room;
};

static void log_error(const char *what, NSError *error)
{
	NSLog(@"media: ios extractor %s: %@", what, error);
}

static const char *mime_of(AudioFormatID id)
{
	for (size_t i = 0; i < sizeof(known) / sizeof(*known); i++)
		if (known[i].id == id)
			return known[i].mime;
	return NULL;
}

static CMAudioFormatDescriptionRef description_of(AVAssetTrack *track)
{
	return (__bridge CMAudioFormatDescriptionRef)track.formatDescriptions.firstObject;
}

static const AudioStreamBasicDescription *format_of(AVAssetTrack *track)
{
	CMAudioFormatDescriptionRef description = description_of(track);
	return description ? CMAudioFormatDescriptionGetStreamBasicDescription(description) : NULL;
}

static AVAssetTrack *source_of(const struct media_track *track)
{
	return ((__bridge NSArray<AVAssetTrack *> *)track->extractor->found)[track->index];
}

static int64_t us_of(CMTime time, CMTimeRoundingMethod rounding)
{
	return CMTIME_IS_NUMERIC(time) ? CMTimeConvertScale(time, 1000000, rounding).value : -1;
}

/* The file. */

static NSArray<AVAssetTrack *> *load_tracks(AVURLAsset *asset)
{
	__block NSArray<AVAssetTrack *> *tracks;
	dispatch_semaphore_t loaded = dispatch_semaphore_create(0);
	[asset loadTracksWithMediaType:AVMediaTypeAudio
	             completionHandler:^(NSArray<AVAssetTrack *> *found, NSError *error) {
		             if (!found)
			             log_error("open", error);
		             tracks = found;
		             dispatch_semaphore_signal(loaded);
	             }];
	dispatch_semaphore_wait(loaded, DISPATCH_TIME_FOREVER);
	return tracks;
}

// the content of the descriptor of that tag, *left the bytes from there on; NULL: another one is there
static const uint8_t *descriptor(const uint8_t *at, size_t *left, uint8_t tag, size_t *size)
{
	if (!*left || *at != tag)
		return NULL;
	*size = 0;
	for (size_t i = 1; i < *left && i < 5; i++) {
		*size = *size << 7 | (at[i] & 0x7f);
		if (at[i] & 0x80)
			continue;
		*left -= i + 1;
		return *size <= *left ? at + i + 1 : NULL;
	}
	return NULL;
}

static void set_csd(struct track *track, struct media_track_format *format, const void *data, size_t size)
{
	if (!(track->csd = malloc(size + 1)))
		abort();
	memcpy(track->csd, data, size);
	format->csd[0].data = track->csd;
	format->csd[0].size = size;
}

// AAC's cookie is an ES descriptor, whose DecoderSpecificInfo is csd-0
static void aac_data(struct track *track, struct media_track_format *format, const uint8_t *cookie, size_t left)
{
	const size_t es = 3, config = 13; // the fields before the descriptors within; MP4 files have no optional ones
	size_t size;
	const uint8_t *at = descriptor(cookie, &left, 3, &size);
	if (!at || size < es)
		return;
	left -= es;
	at = descriptor(at + es, &left, 4, &size);
	if (!at || size < config)
		return;
	left -= config;
	at = descriptor(at + config, &left, 5, &size);
	if (at)
		set_csd(track, format, at, size);
}

// the cookie is a dfLa box, with STREAMINFO as its first block
static void flac_data(struct track *track, struct media_track_format *format, const uint8_t *cookie, size_t size)
{
	const uint8_t *info = cookie + 16;
	if (size < 16 + 34 || memcmp(cookie + 4, "dfLa", 4))
		return;
	uint8_t csd[8 + 34] = "fLaC\x80\0\0\x22"; // with the header of the last block
	memcpy(csd + 8, info, 34);
	set_csd(track, format, csd, sizeof(csd));
	int largest = info[7] << 16 | info[8] << 8 | info[9];
	format->max_sample = MAX(format->max_sample, largest);
}

static void opus_data(struct track *track, struct media_track_format *format, const uint8_t *cookie, size_t size)
{
	if (size < 19 || memcmp(cookie, "OpusHead", 8))
		return;
	track->delay_ns = (cookie[10] | cookie[11] << 8) * 1000000000LL / 48000;
	track->preroll_ns = 80000000;
	set_csd(track, format, cookie, size);
	format->csd[1].data = &track->delay_ns;
	format->csd[1].size = sizeof(track->delay_ns);
	format->csd[2].data = &track->preroll_ns;
	format->csd[2].size = sizeof(track->preroll_ns);
}

static void describe(AVAssetTrack *source, struct track *track, struct media_track_format *format)
{
	CMAudioFormatDescriptionRef description = description_of(source);
	const AudioStreamBasicDescription *base = format_of(source);
	const AudioFormatListItem *richest = CMAudioFormatDescriptionGetRichestDecodableFormat(description); // HE-AAC's own rate
	const AudioStreamBasicDescription *whole = richest ? &richest->mASBD : base;
	format->mime = mime_of(base->mFormatID);
	format->rate = (int)whole->mSampleRate;
	format->channels = (int)whole->mChannelsPerFrame;
	format->max_sample = MAX(MAX_SAMPLE, format->rate / PCM_PART * format->channels * 2);
	if (source.languageCode && !(track->language = strdup(source.languageCode.UTF8String)))
		abort();
	format->language = track->language;

	AVSampleCursor *last = [source makeSampleCursorAtLastSampleInDecodeOrder];
	CMTimeRange range = source.timeRange;
	track->last_us = us_of(last ? last.presentationTimeStamp : range.duration, kCMTimeRoundingMethod_RoundTowardZero);
	// the range leaves out what an encoder put around the sound, which is given here too; FLAC has none of it, and
	// its last packet's duration is a whole block's
	bool all = last && base->mFormatID != kAudioFormatFLAC;
	format->duration_us = us_of(all ? CMTimeAdd(last.presentationTimeStamp, last.currentSampleDuration) : range.duration, kCMTimeRoundingMethod_Default);
	track->shift = kCMTimeZero;
	for (AVAssetTrackSegment *segment in source.segments) {
		if (segment.empty)
			continue;
		track->shift = CMTimeSubtract(segment.timeMapping.target.start, segment.timeMapping.source.start);
		break;
	}

	size_t size = 0;
	const uint8_t *cookie = CMAudioFormatDescriptionGetMagicCookie(description, &size);
	if (!cookie)
		return;
	if (!strcmp(format->mime, "audio/mp4a-latm"))
		aac_data(track, format, cookie, size);
	else if (base->mFormatID == kAudioFormatFLAC)
		flac_data(track, format, cookie, size);
	else if (base->mFormatID == kAudioFormatOpus)
		opus_data(track, format, cookie, size);
}

struct media_extractor *media_extractor_open(const char *path)
{
	FILE *file = fopen(path, "rb");
	if (!file) {
		perror("media: ios extractor open");
		return NULL;
	}
	uint32_t type = media_ios_file_type(fileno(file), NULL);
	fclose(file);
	@autoreleasepool {
		NSString *mime = media_ios_mime(type);
		if (!mime) { // by its name alone it could be a playlist, which opens other files and URLs
			NSLog(@"media: ios extractor open: no known file type");
			return NULL;
		}
		AVURLAsset *asset = [AVURLAsset URLAssetWithURL:[NSURL fileURLWithFileSystemRepresentation:path isDirectory:NO relativeToURL:nil]
		                                        options:@{
			                                        AVURLAssetPreferPreciseDurationAndTimingKey: @YES,
			                                        AVURLAssetReferenceRestrictionsKey: @(AVAssetReferenceRestrictionForbidAll),
			                                        AVURLAssetOverrideMIMETypeKey: mime,
		                                        }];
		NSArray<AVAssetTrack *> *loaded = load_tracks(asset);
		if (!loaded)
			return NULL;
		NSMutableArray<AVAssetTrack *> *found = [NSMutableArray new];
		for (AVAssetTrack *track in loaded) {
			const AudioStreamBasicDescription *format = format_of(track);
			if (format && mime_of(format->mFormatID))
				[found addObject:track];
		}
		struct media_extractor *extractor = calloc(1, sizeof(*extractor));
		if (!extractor)
			abort();
		extractor->asset = CFBridgingRetain(asset);
		extractor->cancelled = CFBridgingRetain(dispatch_semaphore_create(0));
		extractor->found = CFBridgingRetain(found);
		extractor->n = (int)found.count;
		extractor->tracks = calloc(extractor->n + 1, sizeof(*extractor->tracks));
		extractor->formats = calloc(extractor->n + 1, sizeof(*extractor->formats));
		if (!extractor->tracks || !extractor->formats)
			abort();
		for (int i = 0; i < extractor->n; i++)
			describe(found[i], &extractor->tracks[i], &extractor->formats[i]);
		return extractor;
	}
}

AVURLAsset *media_ios_asset(const struct media_extractor *extractor)
{
	return (__bridge AVURLAsset *)extractor->asset;
}

int media_extractor_tracks(struct media_extractor *extractor, const struct media_track_format **formats)
{
	*formats = extractor->formats;
	return extractor->n;
}

void media_extractor_cancel(struct media_extractor *extractor)
{
	dispatch_semaphore_signal((__bridge dispatch_semaphore_t)extractor->cancelled);
}

void media_extractor_close(struct media_extractor *extractor)
{
	for (int i = 0; i < extractor->n; i++) {
		free(extractor->tracks[i].language);
		free(extractor->tracks[i].csd);
	}
	free(extractor->tracks);
	free(extractor->formats);
	@autoreleasepool {
		CFRelease(extractor->found);
		CFRelease(extractor->asset);
		CFRelease(extractor->cancelled);
	}
	free(extractor);
}

/* A track's reading. */

static void drop(CMSampleBufferRef *buffer)
{
	if (*buffer)
		CFRelease(*buffer);
	*buffer = NULL;
}

static void stop(struct media_track *track)
{
	drop(&track->buffer);
	drop(&track->next);
	track->at = track->packets = 0;
	track->held = false;
	if (!track->reader)
		return;
	[(__bridge AVAssetReader *)track->reader cancelReading];
	CFRelease(track->output);
	CFRelease(track->reader);
	track->reader = track->output = NULL;
}

static void failed(struct media_track *track, NSError *error)
{
	track->interrupted = [error.domain isEqualToString:AVFoundationErrorDomain] && error.code == AVErrorOperationInterrupted;
	if (!track->interrupted)
		log_error("read", error);
}

// Its first packets may be from before time_us, in the packets' own time.
static bool start(struct media_track *track, int64_t time_us)
{
	stop(track);
	track->interrupted = false;
	AVAssetTrack *source = source_of(track);
	const struct track *about = &track->extractor->tracks[track->index];
	NSDictionary *settings = format_of(source)->mFormatID != kAudioFormatLinearPCM ? nil : @{
		AVFormatIDKey: @(kAudioFormatLinearPCM),
		AVLinearPCMBitDepthKey: @16,
		AVLinearPCMIsFloatKey: @NO,
		AVLinearPCMIsBigEndianKey: @NO,
		AVLinearPCMIsNonInterleaved: @NO,
	};
	NSError *error;
	AVAssetReader *reader = [AVAssetReader assetReaderWithAsset:(__bridge AVURLAsset *)track->extractor->asset error:&error];
	AVAssetReaderTrackOutput *output = [AVAssetReaderTrackOutput assetReaderTrackOutputWithTrack:source outputSettings:settings];
	output.alwaysCopiesSampleData = NO;
	if (!reader || ![reader canAddOutput:output]) {
		log_error("read", error);
		return false;
	}
	[reader addOutput:output];
	// past the last packet's time the range would be empty, which is an error
	CMTime own = CMTimeMake(MIN(time_us, about->last_us), 1000000);
	if (format_of(source)->mFramesPerPacket == 1) // to the frame whose time, rounded down, is time_us
		own = CMTimeConvertScale(CMTimeMake(own.value + 1, 1000000), (int32_t)format_of(source)->mSampleRate, kCMTimeRoundingMethod_RoundTowardZero);
	CMTime from = CMTimeAdd(own, about->shift);
	reader.timeRange = CMTimeRangeMake(CMTimeMaximum(from, kCMTimeZero), kCMTimePositiveInfinity);
	if (![reader startReading]) {
		failed(track, reader.error);
		return false;
	}
	track->reader = CFBridgingRetain(reader);
	track->output = CFBridgingRetain(output);
	return true;
}

static CMSampleBufferRef next_buffer(struct media_track *track)
{
	CMSampleBufferRef buffer = track->next;
	track->next = NULL;
	if (buffer || !track->reader)
		return buffer;
#ifdef ATL_TEST_HOOKS
	static atomic_int buffers;
	const char *env = getenv("ATL_TEST_EXTRACTOR_INTERRUPTS"); // every nth read fails as in the background, 0: none
	int every = env ? atoi(env) : 0;
	if (every && atomic_fetch_add(&buffers, 1) % every == every - 1) {
		fprintf(stderr, "media: ios extractor interrupted\n");
		track->interrupted = true;
		return NULL;
	}
#endif
	while ((buffer = [(__bridge AVAssetReaderTrackOutput *)track->output copyNextSampleBuffer])) {
		if (CMSampleBufferGetNumSamples(buffer) && CMSampleBufferGetDataBuffer(buffer))
			return buffer;
		CFRelease(buffer); // a marker
	}
	AVAssetReader *reader = (__bridge AVAssetReader *)track->reader;
	if (reader.status == AVAssetReaderStatusFailed)
		failed(track, reader.error);
	return NULL;
}

// to the next sample; false: there is none, and the current one stays
static bool step(struct media_track *track)
{
	CMItemIndex at = track->at + track->packets;
	if (!track->buffer || at >= CMSampleBufferGetNumSamples(track->buffer)) {
		CMSampleBufferRef buffer = next_buffer(track);
		if (!buffer)
			return false;
		drop(&track->buffer);
		track->buffer = buffer;
		at = 0;
	}
	track->at = at;
	const AudioStreamBasicDescription *format = CMAudioFormatDescriptionGetStreamBasicDescription(CMSampleBufferGetFormatDescription(track->buffer));
	CMItemCount part = format->mFramesPerPacket == 1 ? (CMItemCount)format->mSampleRate / PCM_PART : 1;
	track->packets = MIN(MAX(part, 1), CMSampleBufferGetNumSamples(track->buffer) - at);
	return true;
}

static CMTime packet_time(const struct media_track *track, CMItemIndex at)
{
	CMSampleTimingInfo timing;
	return CMSampleBufferGetSampleTimingInfo(track->buffer, at, &timing) ? kCMTimeInvalid : timing.presentationTimeStamp;
}

static int64_t time_of(const struct media_track *track)
{
	return MAX(us_of(packet_time(track, track->at), kCMTimeRoundingMethod_RoundTowardZero), 0);
}

static void seek_once(struct media_track *track, int64_t time_us, enum media_player_seek_mode mode)
{
	// where the reader starts is not always before time_us
	static const int64_t BACK_US[] = {0, 1000000, 10000000, INT64_MAX};
	CMSampleBufferRef before = NULL; // the sample before the current one, at or before time_us
	CMItemIndex before_at = 0;
	CMItemCount before_packets = 0;
	int64_t before_us = 0;
	bool found = false;
	for (int i = 0; !before; i++) {
		int64_t from = time_us > BACK_US[i] ? time_us - BACK_US[i] : 0;
		start(track, from);
		while ((found = step(track)) && time_of(track) <= time_us) {
			drop(&before);
			before = (CMSampleBufferRef)CFRetain(track->buffer);
			before_at = track->at;
			before_packets = track->packets;
			before_us = time_of(track);
		}
		if (!from)
			break;
	}
	int64_t after_us = found ? time_of(track) : 0;
	bool back = before && (mode == MEDIA_PLAYER_SEEK_PREVIOUS_SYNC || before_us == time_us
	                       || (mode == MEDIA_PLAYER_SEEK_CLOSEST_SYNC && (!found || after_us - time_us > time_us - before_us)));
	if (back) {
		if (before != track->buffer) {
			track->next = track->buffer;
			track->buffer = (CMSampleBufferRef)CFRetain(before);
		}
		track->at = before_at;
		track->packets = before_packets;
	}
	track->held = back || found;
	drop(&before);
}

// to what follows the given packets, of which a new reader may give some again
static void skip_given(struct media_track *track)
{
	while (track->held && CMTimeCompare(packet_time(track, track->at + track->packets - 1), track->given) <= 0)
		track->held = step(track);
	while (track->held && CMTimeCompare(packet_time(track, track->at), track->given) <= 0)
		track->at++, track->packets--;
}

// true at once when the extractor is cancelled, else false after a while
static bool wait_cancelled(const struct media_extractor *extractor)
{
	dispatch_semaphore_t cancelled = (__bridge dispatch_semaphore_t)extractor->cancelled;
	if (dispatch_semaphore_wait(cancelled, dispatch_time(DISPATCH_TIME_NOW, TRY_NS)))
		return false;
	dispatch_semaphore_signal(cancelled);
	return true;
}

static int tries(void)
{
#ifdef ATL_TEST_HOOKS
	const char *env = getenv("ATL_TEST_EXTRACTOR_TRIES");
	if (env)
		return atoi(env);
#endif
	return TRIES;
}

// to the next sample, from its place before the interruption
static void go_on(struct media_track *track)
{
	for (int i = 0, n = tries(); track->interrupted && i < n; i++) {
		if (i && wait_cancelled(track->extractor)) {
			track->held = false;
			return;
		}
		if (CMTIME_IS_INVALID(track->given)) {
			seek_once(track, track->sought_us, track->sought_mode);
			continue;
		}
		seek_once(track, us_of(track->given, kCMTimeRoundingMethod_RoundTowardZero), MEDIA_PLAYER_SEEK_PREVIOUS_SYNC);
		skip_given(track);
	}
	if (track->interrupted) {
		NSLog(@"media: ios extractor read: Dine is away for too long");
		track->held = false;
	}
}

void media_track_seek(struct media_track *track, int64_t time_us, enum media_player_seek_mode mode)
{
	@autoreleasepool {
		track->given = kCMTimeInvalid;
		track->sought_us = MIN(MAX(time_us, 0), INT64_MAX / 1000000);
		track->sought_mode = mode;
		seek_once(track, track->sought_us, mode);
		go_on(track);
	}
}

struct media_track *media_track_open(struct media_extractor *extractor, int index)
{
	struct media_track *track = calloc(1, sizeof(*track));
	if (!track)
		abort();
	track->extractor = extractor;
	track->index = index;
	track->given = kCMTimeInvalid;
	track->sought_mode = MEDIA_PLAYER_SEEK_PREVIOUS_SYNC;
	bool ok;
	@autoreleasepool {
		ok = start(track, 0) || track->interrupted; // the read goes on
	}
	if (ok)
		return track;
	media_track_close(track);
	return NULL;
}

enum media_track_result media_track_read(struct media_track *track, struct media_sample *sample)
{
	@autoreleasepool {
		if (!track->held && !track->interrupted)
			track->held = step(track);
		if (!track->held)
			go_on(track);
		if (!track->held)
			return track->interrupted ? MEDIA_TRACK_LATER : MEDIA_TRACK_END;
		track->held = false;
		track->given = packet_time(track, track->at + track->packets - 1);
		CMBlockBufferRef block = CMSampleBufferGetDataBuffer(track->buffer);
		const AudioStreamPacketDescription *packets = NULL;
		size_t offset, size;
		CMSampleBufferGetAudioStreamPacketDescriptionsPtr(track->buffer, &packets, &size);
		if (packets) {
			offset = packets[track->at].mStartOffset;
			size = packets[track->at].mDataByteSize;
		} else {
			size_t each = CMBlockBufferGetDataLength(block) / CMSampleBufferGetNumSamples(track->buffer);
			offset = track->at * each;
			size = track->packets * each;
		}
		if (size > track->room) {
			free(track->data);
			if (!(track->data = malloc(size)))
				abort();
			track->room = size;
		}
		OSStatus status = CMBlockBufferCopyDataBytes(block, offset, size, track->data);
		if (status) {
			NSLog(@"media: ios extractor data: %d", (int)status);
			return MEDIA_TRACK_END;
		}
		*sample = (struct media_sample){track->data, size, time_of(track), true};
		return MEDIA_TRACK_SAMPLE;
	}
}

void media_track_close(struct media_track *track)
{
	@autoreleasepool {
		stop(track);
	}
	free(track->data);
	free(track);
}
