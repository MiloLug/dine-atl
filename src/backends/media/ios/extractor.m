/* SPDX-License-Identifier: MIT */
#import <AVFoundation/AVFoundation.h>
#import <AudioToolbox/AudioToolbox.h>
#include <errno.h>
#include <fcntl.h>
#include <math.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include "src/backends/media/ios/setup.h"
#include "src/slots/media.h"

#define MIN_GUESS (128 * 1024)        // of max_sample
#define MAX_MOOV (256 * 1024 * 1024)
#define MAX_TIME_US 100000000000000LL // three years
#define FIRST_BACK_US 20000           // how far before the place a reader starts next, then 4 times that
#define RETRY_MS 250
#define TRIES (60 * 1000 / RETRY_MS)
#define SEEK_PREROLL_NS 80000000      // Opus's, which RFC 7845 recommends
#define STREAMINFO 34

#define N(array) (int)(sizeof(array) / sizeof(*(array)))

static const struct {
	AudioFormatID id;
	const char *mime;
} TYPES[] = {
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

struct span {
	const uint8_t *data;
	size_t size;
};

struct bytes {
	uint8_t *data;
	size_t size;
};

struct sound {
	AVAssetTrack *track;
	bool aac;
	int frame_bytes; // of PCM, A-law and mu-law, whose frames are packed into samples; else 0
	bool pcm;
	int chunk;       // the most of those frames in a sample
	int rate;
	int64_t duration_us;
	char *language;
	struct bytes csd[MEDIA_TRACK_CSD];
};

struct media_extractor {
	AVURLAsset *asset;
	int n;
	struct sound *sounds;
	struct media_track_format *formats;
	pthread_mutex_t lock;
	pthread_cond_t changed;
	bool cancelled; // under lock
};

/* A reader gives buffers of items: packets, or frames where frame_bytes is set. Its next item is never behind
 * place, so a new reader goes on where one broke off. */
struct media_track {
	struct media_extractor *extractor;
	const struct sound *sound;
	AVAssetReader *reader;
	AVAssetReaderTrackOutput *output;
	CMSampleBufferRef buffer;
	CMBlockBufferRef block; // buffer's bytes in one piece
	const uint8_t *data;    // block's
	const AudioStreamPacketDescription *packets; // buffer's; NULL: all of item_size
	size_t size, item_size;
	CMItemIndex at, count;
	CMTime origin; // the first item's time in the asset; invalid: not known yet
	int64_t place; // no item before it is given any more
	bool seeking;
	int64_t seek_us;
	enum media_player_seek_mode mode;
	bool ended;
	int16_t *converted;
};

enum step { ITEM, END, REFUSED };

static uint32_t big_endian(const uint8_t *bytes, int n)
{
	uint32_t value = 0;
	for (int i = 0; i < n; i++)
		value = value << 8 | bytes[i];
	return value;
}

static void append(struct bytes *bytes, const void *data, size_t size)
{
	bytes->data = realloc(bytes->data, bytes->size + size);
	if (!bytes->data)
		abort();
	memcpy(bytes->data + bytes->size, data, size);
	bytes->size += size;
}

/* An MP4's own words, that AVFoundation leaves out: a track's whole length is there without the edits. */

// the next box of rest, which goes on behind it; false: there is none
static bool next_box(struct span *rest, char type[4], struct span *body)
{
	if (rest->size < 8)
		return false;
	uint64_t size = big_endian(rest->data, 4), head = 8;
	if (size == 1 && rest->size >= 16) {
		size = (uint64_t)big_endian(rest->data + 8, 4) << 32 | big_endian(rest->data + 12, 4);
		head = 16;
	} else if (size == 0) {
		size = rest->size;
	}
	if (size < head || size > rest->size)
		return false;
	memcpy(type, rest->data + 4, 4);
	*body = (struct span){rest->data + head, size - head};
	rest->data += size;
	rest->size -= size;
	return true;
}

static bool find_box(struct span in, const char *wanted, struct span *body)
{
	char type[4];
	while (next_box(&in, type, body))
		if (!memcmp(type, wanted, 4))
			return true;
	return false;
}

// empty: there is none
static struct bytes read_moov(int fd, off_t end)
{
	uint8_t head[16];
	for (off_t at = 0; pread(fd, head, sizeof(head), at) == sizeof(head);) {
		uint64_t size = big_endian(head, 4);
		if (size == 1)
			size = (uint64_t)big_endian(head + 8, 4) << 32 | big_endian(head + 12, 4);
		else if (size == 0)
			size = end - at;
		if (size < 8 || size > (uint64_t)(end - at))
			break;
		if (memcmp(head + 4, "moov", 4)) {
			at += size;
			continue;
		}
		uint8_t *moov = size <= MAX_MOOV ? malloc(size) : NULL;
		if (moov && pread(fd, moov, size, at) == (ssize_t)size)
			return (struct bytes){moov, size};
		free(moov);
		break;
	}
	return (struct bytes){0};
}

// the track's mdhd; false: moov has none
static bool find_media_header(struct span moov, uint32_t id, struct span *mdhd)
{
	char type[4];
	struct span trak, tkhd, mdia;
	if (!find_box(moov, "moov", &moov))
		return false;
	while (next_box(&moov, type, &trak)) {
		if (memcmp(type, "trak", 4) || !find_box(trak, "tkhd", &tkhd) || tkhd.size < 24 || big_endian(tkhd.data + (tkhd.data[0] ? 20 : 12), 4) != id)
			continue;
		return find_box(trak, "mdia", &mdia) && find_box(mdia, "mdhd", mdhd) && mdhd->size >= (mdhd->data[0] ? 34 : 22);
	}
	return false;
}

// 0: it doesn't say
static int64_t header_duration_us(struct span mdhd)
{
	bool wide = mdhd.data[0];
	const uint8_t *at = mdhd.data + (wide ? 20 : 12);
	uint32_t scale = big_endian(at, 4);
	uint64_t length = wide ? (uint64_t)big_endian(at + 4, 4) << 32 | big_endian(at + 8, 4) : big_endian(at + 4, 4);
	if (!scale || length == (wide ? UINT64_MAX : UINT32_MAX) || length / scale > MAX_TIME_US / 1000000)
		return 0;
	return (int64_t)(length / scale * 1000000 + (length % scale * 1000000 + scale / 2) / scale);
}

// NULL: a number of QuickTime's in place of the three letters
static char *header_language(struct span mdhd)
{
	uint32_t packed = big_endian(mdhd.data + (mdhd.data[0] ? 32 : 20), 2);
	if (packed < 0x400 || packed == 0x7fff)
		return NULL;
	char letters[] = {(char)(0x60 + (packed >> 10 & 31)), (char)(0x60 + (packed >> 5 & 31)), (char)(0x60 + (packed & 31)), 0};
	return strdup(letters);
}

/* Codec data in Android's form out of iOS's magic cookies. */

// The body of the MPEG-4 descriptor that in starts with, which goes on behind it.
static bool next_descriptor(struct span *in, uint8_t tag, struct span *body)
{
	size_t size = 0, at = 1;
	if (!in->size || in->data[0] != tag)
		return false;
	bool more = true;
	for (; more && at < in->size && at < 5; at++) {
		size = size << 7 | (in->data[at] & 0x7f);
		more = in->data[at] & 0x80;
	}
	if (more || size > in->size - at)
		return false;
	*body = (struct span){in->data + at, size};
	in->data += at + size;
	in->size -= at + size;
	return true;
}

static bool skip(struct span *span, size_t n)
{
	if (span->size < n)
		return false;
	span->data += n;
	span->size -= n;
	return true;
}

// the AudioSpecificConfig in an ES descriptor
static bool find_config(struct span cookie, struct span *config)
{
	struct span es, decoder;
	if (!next_descriptor(&cookie, 3, &es) || !skip(&es, 3))
		return false;
	uint8_t flags = es.data[-1];
	if ((flags & 0x80 && !skip(&es, 2)) || (flags & 0x40 && (!es.size || !skip(&es, 1 + es.data[0]))) || (flags & 0x20 && !skip(&es, 2)))
		return false;
	return next_descriptor(&es, 4, &decoder) && skip(&decoder, 13) && next_descriptor(&decoder, 5, config);
}

// core: what AAC decoders without SBR hear, for a stream that has no cookie, as ADTS
static void aac_csd(struct sound *sound, struct span cookie, const AudioStreamBasicDescription *core)
{
	static const int RATES[] = {96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350};
	struct span config;
	if (find_config(cookie, &config)) {
		append(&sound->csd[0], config.data, config.size);
		return;
	}
	if (cookie.size >= 2 && cookie.data[0] != 3) {
		append(&sound->csd[0], cookie.data, cookie.size);
		return;
	}
	int rate = 0, channels = (int)core->mChannelsPerFrame;
	while (rate < N(RATES) && RATES[rate] != (int)core->mSampleRate)
		rate++;
	if (core->mFormatID != kAudioFormatMPEG4AAC || rate == N(RATES) || channels < 1 || channels > 8 || channels == 7)
		return;
	int bits = 2 << 11 | rate << 7 | (channels == 8 ? 7 : channels) << 3; // AAC-LC
	append(&sound->csd[0], (uint8_t[]){bits >> 8, bits & 0xff}, 2);
}

static void opus_csd(struct sound *sound, struct span cookie)
{
	uint8_t head[19] = "OpusHead";
	struct bytes *csd = &sound->csd[0];
	if (cookie.size >= sizeof(head) && !memcmp(cookie.data, "OpusHead", 8)) {
		append(csd, cookie.data, cookie.size);
	} else {
		if (cookie.size >= 8 && !memcmp(cookie.data + 4, "dOps", 4))
			skip(&cookie, 8);
		if (cookie.size < 11)
			return;
		const uint8_t *in = cookie.data; // big-endian, where OpusHead is little-endian
		memcpy(head + 8, (uint8_t[]){1, in[1], in[3], in[2], in[7], in[6], in[5], in[4], in[9], in[8], in[10]}, 11);
		append(csd, head, sizeof(head));
		append(csd, in + 11, cookie.size - 11);
	}
	int64_t pre_skip = (csd->data[10] | csd->data[11] << 8) * 1000000000LL / 48000, preroll = SEEK_PREROLL_NS;
	append(&sound->csd[1], &pre_skip, sizeof(pre_skip));
	append(&sound->csd[2], &preroll, sizeof(preroll));
}

static void flac_csd(struct sound *sound, struct span cookie)
{
	if (cookie.size >= 12 && !memcmp(cookie.data + 4, "dfLa", 4))
		skip(&cookie, 12);
	else if (cookie.size >= 4 && !memcmp(cookie.data, "fLaC", 4))
		skip(&cookie, 4);
	if (cookie.size >= 4 + STREAMINFO && !(cookie.data[0] & 0x7f) && big_endian(cookie.data + 1, 3) == STREAMINFO)
		skip(&cookie, 4);
	if (cookie.size < STREAMINFO)
		return;
	append(&sound->csd[0], "fLaC\x80\0\0\x22", 8);
	append(&sound->csd[0], cookie.data, STREAMINFO);
}

/* The file. */

static const char *mime_of(AudioFormatID id)
{
	for (int i = 0; i < N(TYPES); i++)
		if (TYPES[i].id == id)
			return TYPES[i].mime;
	return NULL;
}

static void add_track(struct media_extractor *extractor, AVAssetTrack *track, struct span moov)
{
	CMFormatDescriptionRef description = (__bridge CMFormatDescriptionRef)track.formatDescriptions.firstObject;
	const AudioStreamBasicDescription *stored = description ? CMAudioFormatDescriptionGetStreamBasicDescription(description) : NULL;
	if (!stored)
		return;
	const AudioFormatListItem *richest = CMAudioFormatDescriptionGetRichestDecodableFormat(description);
	const AudioFormatListItem *simplest = CMAudioFormatDescriptionGetMostCompatibleFormat(description);
	// the richest may be of a type Android doesn't know, where the stored one is known
	const AudioStreamBasicDescription *full = richest && mime_of(richest->mASBD.mFormatID) ? &richest->mASBD : stored;
	const char *mime = mime_of(full->mFormatID);
	if (!mime || full->mSampleRate < 1 || full->mChannelsPerFrame < 1)
		return;

	AudioFormatID id = full->mFormatID;
	bool frames = id == kAudioFormatLinearPCM || id == kAudioFormatALaw || id == kAudioFormatULaw;
	if (frames && stored->mBytesPerFrame < stored->mChannelsPerFrame)
		return;

	struct sound *sound = &extractor->sounds[extractor->n];
	struct media_track_format *format = &extractor->formats[extractor->n];
	sound->track = track;
	sound->rate = (int)full->mSampleRate;
	sound->pcm = id == kAudioFormatLinearPCM;
	sound->aac = !strcmp(mime, "audio/mp4a-latm");
	if (frames) {
		sound->frame_bytes = (int)stored->mBytesPerFrame;
		sound->chunk = MAX(sound->rate / 10, 1);
	}

	size_t size = 0;
	const void *cookie = CMAudioFormatDescriptionGetMagicCookie(description, &size);
	struct span codec = {cookie, cookie ? size : 0};
	if (sound->aac)
		aac_csd(sound, codec, simplest ? &simplest->mASBD : stored);
	else if (id == kAudioFormatOpus)
		opus_csd(sound, codec);
	else if (id == kAudioFormatFLAC)
		flac_csd(sound, codec);

	struct span mdhd;
	if (find_media_header(moov, (uint32_t)track.trackID, &mdhd)) {
		sound->duration_us = header_duration_us(mdhd);
		sound->language = header_language(mdhd);
	}
	CMTime length = track.timeRange.duration;
	if (!sound->duration_us)
		sound->duration_us = CMTIME_IS_NUMERIC(length) ? CMTimeConvertScale(length, 1000000, kCMTimeRoundingMethod_RoundHalfAwayFromZero).value : -1;
	if (!sound->language && track.languageCode)
		sound->language = strdup(track.languageCode.UTF8String);

	*format = (struct media_track_format){
		.mime = mime,
		.language = sound->language,
		.duration_us = sound->duration_us,
		.max_sample = MAX(MIN_GUESS, sound->chunk * (int)full->mChannelsPerFrame * 2),
		.rate = sound->rate,
		.channels = (int)full->mChannelsPerFrame,
	};
	for (int i = 0; i < MEDIA_TRACK_CSD; i++) {
		format->csd[i].data = sound->csd[i].data;
		format->csd[i].size = sound->csd[i].size;
	}
	extractor->n++;
}

static AVURLAsset *load_asset(const char *path, uint32_t type)
{
	AVURLAsset *asset = [AVURLAsset URLAssetWithURL:[NSURL fileURLWithPath:@(path)] options:@{
		AVURLAssetPreferPreciseDurationAndTimingKey: @YES,
		AVURLAssetOverrideMIMETypeKey: media_ios_mime(type), // a resource's copy has no extension
		AVURLAssetReferenceRestrictionsKey: @(AVAssetReferenceRestrictionForbidAll),
	}];
	dispatch_semaphore_t loaded = dispatch_semaphore_create(0);
	[asset loadValuesAsynchronouslyForKeys:@[@"tracks"]
	                     completionHandler:^{
		                     dispatch_semaphore_signal(loaded);
	                     }];
	dispatch_semaphore_wait(loaded, DISPATCH_TIME_FOREVER);
	NSError *error;
	if ([asset statusOfValueForKey:@"tracks" error:&error] == AVKeyValueStatusLoaded && asset.tracks.count)
		return asset;
	NSLog(@"media: ios extractor open: %@", error);
	return nil;
}

struct media_extractor *media_extractor_open(const char *path)
{
	struct stat file;
	int fd = open(path, O_RDONLY | O_CLOEXEC | O_NONBLOCK); // a pipe's open would wait
	if (fd < 0)
		return NULL;
	struct media_extractor *extractor = NULL;
	@autoreleasepool {
		uint32_t type = !fstat(fd, &file) && S_ISREG(file.st_mode) ? media_ios_file_type(fd, NULL) : 0;
		AVURLAsset *asset = type ? load_asset(path, type) : nil;
		if (asset) {
			struct bytes moov = type == kAudioFileMPEG4Type ? read_moov(fd, file.st_size) : (struct bytes){0};
			NSArray<AVAssetTrack *> *tracks = [asset tracksWithMediaType:AVMediaTypeAudio];
			extractor = calloc(1, sizeof(*extractor));
			if (!extractor)
				abort();
			extractor->asset = asset;
			extractor->sounds = calloc(tracks.count + 1, sizeof(*extractor->sounds));
			extractor->formats = calloc(tracks.count + 1, sizeof(*extractor->formats));
			if (!extractor->sounds || !extractor->formats)
				abort();
			pthread_mutex_init(&extractor->lock, NULL);
			pthread_cond_init(&extractor->changed, NULL);
			for (AVAssetTrack *track in tracks)
				add_track(extractor, track, (struct span){moov.data, moov.size});
			free(moov.data);
		}
	}
	close(fd);
	return extractor;
}

AVURLAsset *media_ios_asset(const struct media_extractor *extractor)
{
	return extractor->asset;
}

int media_extractor_tracks(struct media_extractor *extractor, const struct media_track_format **formats)
{
	*formats = extractor->formats;
	return extractor->n;
}

void media_extractor_cancel(struct media_extractor *extractor)
{
	pthread_mutex_lock(&extractor->lock);
	extractor->cancelled = true;
	pthread_cond_signal(&extractor->changed);
	pthread_mutex_unlock(&extractor->lock);
}

void media_extractor_close(struct media_extractor *extractor)
{
	@autoreleasepool {
		for (int i = 0; i < extractor->n; i++) {
			struct sound *sound = &extractor->sounds[i];
			sound->track = nil;
			free(sound->language);
			for (int k = 0; k < MEDIA_TRACK_CSD; k++)
				free(sound->csd[k].data);
		}
		extractor->asset = nil;
	}
	pthread_mutex_destroy(&extractor->lock);
	pthread_cond_destroy(&extractor->changed);
	free(extractor->sounds);
	free(extractor->formats);
	free(extractor);
}

/* A track's samples. */

static void drop_buffer(struct media_track *track)
{
	if (track->block)
		CFRelease(track->block);
	if (track->buffer)
		CFRelease(track->buffer);
	track->block = NULL;
	track->buffer = NULL;
	track->at = track->count = 0;
}

static void drop_reader(struct media_track *track)
{
	drop_buffer(track);
	[track->reader cancelReading];
	track->reader = nil;
	track->output = nil;
}

// in whole microseconds from the first item on
static int64_t time_at(const struct media_track *track, CMItemIndex index)
{
	CMSampleTimingInfo timing;
	if (CMSampleBufferGetSampleTimingInfo(track->buffer, index, &timing) || !CMTIME_IS_NUMERIC(timing.presentationTimeStamp))
		return track->place;
	CMTime time = CMTimeSubtract(timing.presentationTimeStamp, track->origin);
	int rate = track->sound->rate;
	if (CMTIME_HAS_BEEN_ROUNDED(time)) // else a time just below its frame's would lose a microsecond
		time = CMTimeMake(llround(CMTimeGetSeconds(time) * rate), rate);
	return MAX(CMTimeConvertScale(time, 1000000, kCMTimeRoundingMethod_RoundTowardZero).value, 0);
}

// Takes track->buffer apart; count stays 0 for one without items.
static void take_buffer(struct media_track *track)
{
	CMBlockBufferRef data = CMSampleBufferGetDataBuffer(track->buffer);
	if (!data || !CMSampleBufferGetNumSamples(track->buffer))
		return;
	char *bytes;
	size_t whole = 0, length = 0;
	if (CMBlockBufferIsRangeContiguous(data, 0, 0))
		track->block = (CMBlockBufferRef)CFRetain(data);
	else if (CMBlockBufferCreateContiguous(NULL, data, NULL, NULL, 0, 0, 0, &track->block))
		return;
	if (CMBlockBufferGetDataPointer(track->block, 0, &whole, &length, &bytes))
		return;
	track->data = (const uint8_t *)bytes;
	track->size = length;
	track->count = CMSampleBufferGetNumSamples(track->buffer);
	track->packets = NULL;
	if (track->sound->frame_bytes) {
		track->item_size = track->sound->frame_bytes;
		track->count = MIN(track->count, (CMItemCount)(length / track->item_size));
		return;
	}
	size_t described = 0;
	if (CMSampleBufferGetAudioStreamPacketDescriptionsPtr(track->buffer, &track->packets, &described) || !described)
		track->packets = NULL;
	if (track->packets)
		track->count = MIN(track->count, (CMItemCount)(described / sizeof(*track->packets)));
	else
		track->item_size = CMSampleBufferGetSampleSize(track->buffer, 0);
}

static enum step failed(struct media_track *track)
{
	NSError *error = track->reader.error;
	bool refused = track->reader.status == AVAssetReaderStatusFailed && [error.domain isEqualToString:AVFoundationErrorDomain]
	               && error.code == AVErrorOperationInterrupted;
	if (track->reader.status == AVAssetReaderStatusFailed && !refused)
		NSLog(@"media: ios extractor read: %@", error);
	return refused ? REFUSED : END;
}

// A buffer with an item at track->at.
static enum step fill(struct media_track *track)
{
	while (track->at >= track->count) {
		drop_buffer(track);
		if (!(track->buffer = [track->output copyNextSampleBuffer]))
			return failed(track);
		take_buffer(track);
	}
	return ITEM;
}

// a reader from from_us on; ITEM: it reads
static enum step start_reader(struct media_track *track, int64_t from_us)
{
	drop_reader(track);
	NSError *error;
	track->reader = [AVAssetReader assetReaderWithAsset:track->extractor->asset error:&error];
	if (!track->reader) {
		if ([error.domain isEqualToString:AVFoundationErrorDomain] && error.code == AVErrorOperationInterrupted)
			return REFUSED;
		NSLog(@"media: ios extractor reader: %@", error);
		return END;
	}
	track->output = [AVAssetReaderTrackOutput assetReaderTrackOutputWithTrack:track->sound->track outputSettings:nil];
	track->output.alwaysCopiesSampleData = NO;
	if (![track->reader canAddOutput:track->output])
		return END;
	[track->reader addOutput:track->output];
	if (from_us > 0) {
		CMTime from = CMTimeAdd(track->origin, CMTimeMake(from_us, 1000000));
		track->reader.timeRange = CMTimeRangeMake(CMTimeMaximum(from, kCMTimeZero), kCMTimePositiveInfinity);
	}
	return [track->reader startReading] ? ITEM : failed(track);
}

// a new reader whose first item isn't behind place, unless it is the track's first
static enum step land(struct media_track *track)
{
	enum step step = ITEM;
	if (!CMTIME_IS_VALID(track->origin)) {
		CMSampleTimingInfo first;
		if ((step = start_reader(track, 0)) != ITEM || (step = fill(track)) != ITEM)
			return step;
		if (CMSampleBufferGetSampleTimingInfo(track->buffer, 0, &first) || !CMTIME_IS_NUMERIC(first.presentationTimeStamp))
			return END;
		track->origin = first.presentationTimeStamp;
		if (track->place == 0)
			return ITEM;
	}
	int64_t last = track->sound->duration_us, near = last >= 0 ? MIN(track->place, last) : track->place;
	for (int64_t back = 0;; back = back ? back * 4 : FIRST_BACK_US) {
		int64_t from = MAX(near - back, 0);
		if ((step = start_reader(track, from)) == ITEM)
			step = fill(track);
		if (step == REFUSED || from == 0 || (step == ITEM && time_at(track, track->at) <= track->place))
			return step;
	}
}

// To the first item at place or later; *before, if there is one: the time of the one before it.
static enum step go(struct media_track *track, int64_t *before)
{
	enum step step;
	if (!track->reader && (step = land(track)) != ITEM)
		return step;
	while ((step = fill(track)) == ITEM) {
		int64_t last = time_at(track, track->count - 1);
		if (last >= track->place) {
			int64_t time;
			while ((time = time_at(track, track->at)) < track->place) {
				*before = time;
				track->at++;
			}
			return ITEM;
		}
		*before = last;
		track->at = track->count;
	}
	return step;
}

// Settles the place that a seek asked for.
static enum step seek(struct media_track *track)
{
	int64_t before = -1, wanted = track->seek_us;
	drop_reader(track);
	track->place = wanted;
	enum step step = go(track, &before);
	if (step == REFUSED)
		return step;
	bool back = before >= 0 && track->mode != MEDIA_PLAYER_SEEK_NEXT_SYNC;
	if (step == ITEM) {
		int64_t after = time_at(track, track->at);
		if (after == wanted || (track->mode == MEDIA_PLAYER_SEEK_CLOSEST_SYNC && after - wanted <= wanted - before))
			back = false;
		track->place = back ? before : after;
	} else if (back) {
		track->place = before;
	}
	track->seeking = false;
	if (!back)
		return step;
	if (step == ITEM && track->at > 0)
		track->at--;
	else
		drop_reader(track);
	return go(track, &before);
}

static int16_t sample_16(const AudioStreamBasicDescription *format, const uint8_t *from, int bytes)
{
	uint64_t bits = 0;
	for (int i = 0; i < bytes; i++)
		bits = bits << 8 | from[format->mFormatFlags & kAudioFormatFlagIsBigEndian ? i : bytes - 1 - i];
	if (format->mFormatFlags & kAudioFormatFlagIsFloat) {
		uint32_t low = (uint32_t)bits;
		float narrow;
		double value;
		memcpy(&narrow, &low, sizeof(narrow));
		memcpy(&value, &bits, sizeof(value));
		value = (bytes == 4 ? narrow : value) * 32768;
		return isnan(value) ? INT16_MIN : (int16_t)lrint(fmax(INT16_MIN, fmin(value, INT16_MAX)));
	}
	uint16_t top = (uint16_t)(bytes == 1 ? bits << 8 : bits >> (bytes - 2) * 8);
	return (int16_t)(format->mFormatFlags & kAudioFormatFlagIsSignedInteger ? top : top ^ 0x8000);
}

static void convert(struct media_track *track, const uint8_t *data, int frames, struct media_sample *sample)
{
	const struct sound *sound = track->sound;
	const AudioStreamBasicDescription *format = CMAudioFormatDescriptionGetStreamBasicDescription(CMSampleBufferGetFormatDescription(track->buffer));
	int channels = (int)format->mChannelsPerFrame, bytes = sound->frame_bytes / channels, n = frames * channels;
	if (!track->converted && !(track->converted = malloc((size_t)sound->chunk * channels * sizeof(int16_t))))
		abort();
	for (int i = 0; i < n; i++)
		track->converted[i] = sample_16(format, data + (size_t)i * bytes, bytes);
	sample->data = track->converted;
	sample->size = n * sizeof(int16_t);
}

// Gives the item at track->at, or a sample full of frames, and goes behind it.
static void give(struct media_track *track, struct media_sample *sample)
{
	const struct sound *sound = track->sound;
	CMItemIndex at = track->at, n = 1;
	*sample = (struct media_sample){.time_us = time_at(track, at), .sync = true};
	if (sound->frame_bytes)
		n = MIN(track->count - at, sound->chunk);
	size_t start = track->packets ? (size_t)track->packets[at].mStartOffset : at * track->item_size;
	size_t size = track->packets ? track->packets[at].mDataByteSize : n * track->item_size;
	const uint8_t *data = track->data + start;
	if (start > track->size || size > track->size - start)
		size = 0;
	if (sound->aac && size >= 7 && data[0] == 0xff && (data[1] & 0xf6) == 0xf0) {
		size_t header = data[1] & 1 ? 7 : 9; // 9: with a checksum
		header = MIN(header, size);
		data += header;
		size -= header;
	}
	sample->data = data;
	sample->size = size;
	if (sound->pcm && size)
		convert(track, data, (int)n, sample);
	track->at += n;
	track->place = time_at(track, track->at - 1) + 1;
}

static bool test_refuses(void)
{
#ifdef ATL_TEST_HOOKS
	static atomic_int reads;
	const char *every = getenv("ATL_TEST_EXTRACTOR_INTERRUPTS");
	int n = every ? atoi(every) : 0;
	if (n > 0 && atomic_fetch_add(&reads, 1) % n == n - 1) {
		fprintf(stderr, "media: ios extractor interrupted\n");
		return true;
	}
#endif
	return false;
}

static int tries(void)
{
#ifdef ATL_TEST_HOOKS
	const char *text = getenv("ATL_TEST_EXTRACTOR_TRIES");
	if (text)
		return atoi(text);
#endif
	return TRIES;
}

// false: cancelled, or that was the last try
static bool wait_for_host(struct media_extractor *extractor, int tried)
{
	if (tried >= tries()) {
		NSLog(@"media: ios extractor: Dine is away for too long");
		return false;
	}
	struct timespec pause = {0, RETRY_MS * 1000000};
	pthread_mutex_lock(&extractor->lock);
	// the first try comes at once: Dine may be back already
	int error = tried == 1 ? ETIMEDOUT : 0;
	while (!extractor->cancelled && error != ETIMEDOUT)
		error = pthread_cond_timedwait_relative_np(&extractor->changed, &extractor->lock, &pause);
	bool go_on = !extractor->cancelled;
	pthread_mutex_unlock(&extractor->lock);
	return go_on;
}

struct media_track *media_track_open(struct media_extractor *extractor, int index)
{
	struct media_track *track = calloc(1, sizeof(*track));
	if (!track)
		abort();
	track->extractor = extractor;
	track->sound = &extractor->sounds[index];
	track->origin = kCMTimeInvalid;
	return track;
}

// takes effect at the next read, which can wait for the host and say so
void media_track_seek(struct media_track *track, int64_t time_us, enum media_player_seek_mode mode)
{
	track->seeking = true;
	track->seek_us = MIN(MAX(time_us, 0), MAX_TIME_US);
	track->mode = mode;
	track->ended = false;
}

enum media_track_result media_track_read(struct media_track *track, struct media_sample *sample)
{
	int tried = 0;
	while (!track->ended) {
		@autoreleasepool {
			int64_t before;
			enum step step = test_refuses() ? REFUSED : track->seeking ? seek(track) : go(track, &before);
			if (step == ITEM) {
				give(track, sample);
				if (sample->size)
					return MEDIA_TRACK_SAMPLE;
				continue;
			}
			drop_reader(track);
			if (step == END)
				track->ended = true;
			else if (!wait_for_host(track->extractor, ++tried))
				return MEDIA_TRACK_LATER;
		}
	}
	return MEDIA_TRACK_END;
}

void media_track_close(struct media_track *track)
{
	@autoreleasepool {
		drop_reader(track);
	}
	free(track->converted);
	free(track);
}
