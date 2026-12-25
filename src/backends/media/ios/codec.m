/* SPDX-License-Identifier: MIT */
#import <AudioToolbox/AudioToolbox.h>
#import <Foundation/Foundation.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "src/backends/media/ios/setup.h"
#include "src/slots/media.h"

#define N_TYPES (sizeof(known) / sizeof(*known))
#define MAX_LISTED 8
#define MAX_ADTS 8191 // its length field's
#define ADTS_HEADER 7
#define OPUS_SKIP 120
#define NO_MORE_NOW 'wait' // the input proc's own status: it ends a call without ending the stream

static const struct {
	AudioFormatID id;
	struct media_codec_type type;
} known[] = {
	{kAudioFormatMPEG4AAC, {"aac", "audio/mp4a-latm"}},
	{kAudioFormatMPEGLayer3, {"mp3", "audio/mpeg"}},
	{kAudioFormatOpus, {"opus", "audio/opus"}},
	{kAudioFormatFLAC, {"flac", "audio/flac"}},
};

struct media_codec {
	AudioFormatID id;            // known's
	AudioConverterRef converter; // NULL: a packet's header is to tell the format
	AudioStreamBasicDescription format;
	uint32_t header; // that the converter was made from
	// AAC whose csd names no SBR at a rate that may have it, which only the first packet shows
	bool maybe_sbr;
	uint8_t csd[2];

	bool skips;    // a new Opus converter leaves out its first OPUS_SKIP frames; one that was reset doesn't
	bool heard;    // a frame came since the start or a flush
	int lag;       // frames the converter holds back until the next packet (HE-AAC 962, MP3 529)
	int64_t last;  // the time of the last packet decoded
	bool draining; // no packet follows
	bool finished; // the converter gave what it held back

	// the frames of the last send, given from at on
	int16_t *pcm;
	int room, frames, at;
	int64_t pts_us; // of the frame at at
};

static struct media_codec_type types[N_TYPES];
static int n_types;

int media_codec_types(const struct media_codec_type **list)
{
	static dispatch_once_t once;
	dispatch_once(&once, ^{
		@autoreleasepool {
			UInt32 size = 0;
			AudioFormatGetPropertyInfo(kAudioFormatProperty_DecodeFormatIDs, 0, NULL, &size);
			AudioFormatID *ids = calloc(1, size + sizeof(*ids));
			if (!ids)
				abort();
			if (AudioFormatGetProperty(kAudioFormatProperty_DecodeFormatIDs, 0, NULL, &size, ids))
				size = 0;
			for (size_t i = 0; i < N_TYPES; i++)
				for (UInt32 k = 0; k < size / sizeof(*ids); k++)
					if (ids[k] == known[i].id)
						types[n_types++] = known[i].type;
			free(ids);
		}
	});
	*list = types;
	return n_types;
}

static void log_error(const char *what, OSStatus status)
{
	fprintf(stderr, "media: ios codec %s: %d (0x%08x)\n", what, (int)status, (unsigned)status);
}

// the first format of the list, richest first, that this iOS decodes
static bool pick(const AudioFormatListItem *list, UInt32 size, AudioFormatListItem *item)
{
	UInt32 index = 0, index_size = sizeof(index);
	if (size < sizeof(*list) || AudioFormatGetProperty(kAudioFormatProperty_FirstPlayableFormatFromList, size, list, &index_size, &index))
		return false;
	*item = list[index];
	return true;
}

static bool cookie_format(AudioFormatID id, const void *cookie, UInt32 cookie_size, AudioFormatListItem *item)
{
	AudioFormatInfo info = {.mASBD = {.mFormatID = id}, .mMagicCookie = cookie, .mMagicCookieSize = cookie_size};
	AudioFormatListItem list[MAX_LISTED];
	UInt32 size = sizeof(list);
	OSStatus status = AudioFormatGetProperty(kAudioFormatProperty_FormatList, sizeof(info), &info, &size, list);
	if (status) {
		log_error("csd", status);
		return false;
	}
	return pick(list, size, item);
}

static void on_property(void *data, AudioFileStreamID stream, AudioFileStreamPropertyID property, AudioFileStreamPropertyFlags *flags) {}

static void on_packets(void *data, UInt32 size, UInt32 count, const void *bytes, AudioStreamPacketDescription *packets) {}

// the format of an AAC packet with its ADTS header, SBR and PS found in the packet itself
static bool adts_format(const void *packet, size_t size, AudioFormatListItem *item)
{
	AudioFileStreamID stream;
	if (AudioFileStreamOpen(NULL, on_property, on_packets, kAudioFileAAC_ADTSType, &stream))
		return false;
	AudioFormatListItem list[MAX_LISTED];
	UInt32 list_size = sizeof(list);
	bool found = !AudioFileStreamParseBytes(stream, (UInt32)size, packet, 0)
	             && !AudioFileStreamGetProperty(stream, kAudioFileStreamProperty_FormatList, &list_size, list) && pick(list, list_size, item);
	AudioFileStreamClose(stream);
	return found;
}

// CoreAudio's labels go up in the order of AudioFormat's channel bits, but for the rear pair of 7.1, which is Android's BACK
static int channel_rank(AudioChannelLabel label)
{
	switch (label) {
		case kAudioChannelLabel_RearSurroundLeft:
			return 10 * kAudioChannelLabel_LFEScreen + 1;
		case kAudioChannelLabel_RearSurroundRight:
			return 10 * kAudioChannelLabel_LFEScreen + 2;
		default:
			return 10 * (int)label;
	}
}

void media_ios_order_channels(AudioChannelLayout *layout)
{
	layout->mChannelLayoutTag = kAudioChannelLayoutTag_UseChannelDescriptions;
	qsort_b(layout->mChannelDescriptions, layout->mNumberChannelDescriptions, sizeof(*layout->mChannelDescriptions), ^(const void *a, const void *b) {
		return channel_rank(((const AudioChannelDescription *)a)->mChannelLabel) - channel_rank(((const AudioChannelDescription *)b)->mChannelLabel);
	});
}

static void order_channels(AudioConverterRef converter, AudioChannelLayoutTag tag)
{
	UInt32 size = 0;
	OSStatus status = AudioFormatGetPropertyInfo(kAudioFormatProperty_ChannelLayoutForTag, sizeof(tag), &tag, &size);
	AudioChannelLayout *layout = calloc(1, size + sizeof(*layout));
	if (!layout)
		abort();
	if (!status)
		status = AudioFormatGetProperty(kAudioFormatProperty_ChannelLayoutForTag, sizeof(tag), &tag, &size, layout);
	if (!status) {
		media_ios_order_channels(layout);
		status = AudioConverterSetProperty(converter, kAudioConverterOutputChannelLayout, size, layout);
	}
	if (status)
		log_error("channel order", status);
	free(layout);
}

// Takes the place of the converter before, whose frames were all given.
static bool start(struct media_codec *codec, const AudioFormatListItem *item, const void *cookie, UInt32 cookie_size)
{
	if (codec->converter)
		AudioConverterDispose(codec->converter);
	codec->converter = NULL;
	free(codec->pcm);
	codec->pcm = NULL;
	codec->room = 0; // in frames of the format before
	const AudioStreamBasicDescription *in = &item->mASBD;
	UInt32 channels = in->mChannelsPerFrame;
	if (channels < 1 || channels > MEDIA_MAX_CHANNELS || in->mSampleRate < 1)
		return false;
	AudioStreamBasicDescription out = {
		.mSampleRate = in->mSampleRate,
		.mFormatID = kAudioFormatLinearPCM,
		.mFormatFlags = kAudioFormatFlagIsSignedInteger | kAudioFormatFlagIsPacked,
		.mBytesPerPacket = channels * sizeof(int16_t),
		.mFramesPerPacket = 1,
		.mBytesPerFrame = channels * sizeof(int16_t),
		.mChannelsPerFrame = channels,
		.mBitsPerChannel = 16,
	};
	OSStatus status = AudioConverterNew(in, &out, &codec->converter);
	if (!status && cookie_size)
		status = AudioConverterSetProperty(codec->converter, kAudioConverterDecompressionMagicCookie, cookie_size, cookie);
	if (status) {
		log_error("open", status);
		if (codec->converter)
			AudioConverterDispose(codec->converter);
		codec->converter = NULL;
		return false;
	}
	if (channels > 2)
		order_channels(codec->converter, item->mChannelLayoutTag);
	codec->format = *in;
	codec->skips = codec->id == kAudioFormatOpus;
	codec->heard = codec->finished = false;
	codec->lag = 0;
	return true;
}

// The ES descriptor around csd, an AudioSpecificConfig; the bare one is no cookie.
static bool start_aac(struct media_codec *codec, const uint8_t *csd, size_t size)
{
	uint8_t cookie[128] = {
		0x03, (uint8_t)(3 + 2 + 13 + 2 + size + 3), 0, 0, 0,                              // ES_Descriptor, no id, no flags
		0x04, (uint8_t)(13 + 2 + size), 0x40, 0x15, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,     // DecoderConfigDescriptor: AAC, audio
		0x05, (uint8_t)size,                                                              // DecoderSpecificInfo
	};
	const size_t head = 22;
	if (size < 2 || size > 64)
		return false;
	memcpy(cookie + head, csd, size);
	memcpy(cookie + head + size, (uint8_t[]){0x06, 1, 2}, 3); // SLConfigDescriptor, MP4's
	AudioFormatListItem item;
	UInt32 cookie_size = (UInt32)(head + size + 3);
	if (!cookie_format(codec->id, cookie, cookie_size, &item) || !start(codec, &item, cookie, cookie_size))
		return false;
	codec->maybe_sbr = item.mASBD.mFormatID == kAudioFormatMPEG4AAC && item.mASBD.mSampleRate <= 24000 && csd[0] >> 3 == 2;
	memcpy(codec->csd, csd, 2);
	return true;
}

// The dfLa box around csd's STREAMINFO; "fLaC" is no cookie.
static bool start_flac(struct media_codec *codec, const uint8_t *csd, size_t size)
{
	uint8_t cookie[50] = {0, 0, 0, sizeof(cookie), 'd', 'f', 'L', 'a', 0, 0, 0, 0, 0x80, 0, 0, 34}; // the last block, STREAMINFO
	if (size < 42 || memcmp(csd, "fLaC", 4) || (csd[4] & 0x7f) != 0)
		return false;
	memcpy(cookie + 16, csd + 8, 34);
	AudioFormatListItem item;
	return cookie_format(codec->id, cookie, sizeof(cookie), &item) && start(codec, &item, cookie, sizeof(cookie));
}

static bool start_opus(struct media_codec *codec, int channels, const void *csd, size_t size)
{
	AudioFormatListItem item = {.mASBD = {.mSampleRate = 48000, .mFormatID = codec->id, .mChannelsPerFrame = channels}};
	if (!size)
		return channels <= 2 && start(codec, &item, NULL, 0);
	return cookie_format(codec->id, csd, (UInt32)size, &item) && start(codec, &item, csd, (UInt32)size);
}

struct media_codec *media_codec_open(const char *mime, int rate, int channels, const void *csd, size_t size)
{
	const struct media_codec_type *listed;
	int n = media_codec_types(&listed);
	AudioFormatID id = 0;
	for (int i = 0; i < n; i++)
		for (size_t k = 0; k < N_TYPES; k++)
			if (!strcmp(listed[i].mime, mime) && !strcmp(known[k].type.mime, mime))
				id = known[k].id;
	if (!id)
		return NULL;
	struct media_codec *codec = calloc(1, sizeof(*codec));
	if (!codec)
		abort();
	codec->id = id;
	bool ok = true;
	@autoreleasepool {
		if (id == kAudioFormatOpus)
			ok = start_opus(codec, channels, csd, size);
		else if (id == kAudioFormatMPEG4AAC && size)
			ok = start_aac(codec, csd, size);
		else if (id == kAudioFormatFLAC && size)
			ok = start_flac(codec, csd, size);
	}
	if (!ok) {
		media_codec_close(codec);
		return NULL;
	}
	return codec;
}

struct packet {
	const void *data; // NULL: given
	UInt32 size;
	bool end;
	AudioStreamPacketDescription description;
};

static OSStatus next_packet(AudioConverterRef converter, UInt32 *count, AudioBufferList *buffers, AudioStreamPacketDescription **descriptions, void *data)
{
	struct packet *packet = data;
	buffers->mBuffers[0].mData = (void *)packet->data;
	buffers->mBuffers[0].mDataByteSize = packet->data ? packet->size : 0;
	*count = packet->data ? 1 : 0;
	if (!packet->data)
		return packet->end ? noErr : NO_MORE_NOW;
	packet->description = (AudioStreamPacketDescription){.mDataByteSize = packet->size};
	if (descriptions)
		*descriptions = &packet->description;
	packet->data = NULL;
	return noErr;
}

static void make_room(struct media_codec *codec, int frames)
{
	if (codec->frames + frames <= codec->room)
		return;
	codec->room = codec->frames + frames;
	codec->pcm = realloc(codec->pcm, (size_t)codec->room * codec->format.mChannelsPerFrame * sizeof(*codec->pcm));
	if (!codec->pcm)
		abort();
}

// Appends the frames that the packet, or the end, brings; how many.
static int convert(struct media_codec *codec, struct packet packet)
{
	int before = codec->frames, channels = (int)codec->format.mChannelsPerFrame;
	for (;;) {
		UInt32 frames = 4096;
		make_room(codec, (int)frames);
		AudioBufferList buffers = {1, {{channels, frames * channels * sizeof(*codec->pcm), codec->pcm + (size_t)codec->frames * channels}}};
		OSStatus status = AudioConverterFillComplexBuffer(codec->converter, next_packet, &packet, &frames, &buffers, NULL);
		codec->frames += (int)frames;
		if (status && status != NO_MORE_NOW)
			log_error("decode", status);
		if (status || !frames)
			return codec->frames - before;
	}
}

// the time of the frame that comes next: in the last packet, if the converter holds back a part of it
static int64_t next_time(const struct media_codec *codec, int64_t pts_us)
{
	if (!codec->lag)
		return pts_us;
	int given = (int)codec->format.mFramesPerPacket - codec->lag;
	return codec->last + (given > 0 ? given * 1000000LL / (int)codec->format.mSampleRate : 0);
}

// What the converter held back, before the end or another converter.
static void finish(struct media_codec *codec)
{
	codec->frames = codec->at = 0;
	codec->pts_us = next_time(codec, codec->last);
	if (codec->converter && !codec->finished)
		convert(codec, (struct packet){.end = true});
	codec->finished = true;
}

// an Opus packet's frames at 48000 Hz (RFC 6716, 3.1); 0: it is none
static int opus_frames(const uint8_t *packet, size_t size)
{
	int config = packet[0] >> 3, code = packet[0] & 3;
	int frames = config >= 16 ? 120 << (config & 3) : config >= 12 ? 480 << (config & 1) : (config & 3) == 3 ? 2880 : 480 << (config & 3);
	int count = code == 0 ? 1 : code < 3 ? 2 : size > 1 ? packet[1] & 63 : 0;
	return frames * count <= 5760 ? frames * count : 0;
}

struct frame {
	size_t size;     // with its header
	uint32_t header; // what a change of format changes
	AudioFormatListItem item;
};

// an MP3 frame's header; false: it is none
static bool read_mp3(const uint8_t *data, size_t size, struct frame *frame)
{
	static const int rates[] = {44100, 48000, 32000};
	static const int bitrates[2][16] = {
		{0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320}, // MPEG-1
		{0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160},     // MPEG-2, 2.5
	};
	if (size < 4 || data[0] != 0xff || (data[1] & 0xe6) != 0xe2) // layer III
		return false;
	int version = data[1] >> 3 & 3, bitrate = data[2] >> 4, rate = data[2] >> 2 & 3;
	if (version == 1 || bitrate == 15 || rate == 3)
		return false;
	bool half = version != 3;
	int hz = rates[rate] >> (version == 3 ? 0 : version == 2 ? 1 : 2), length = (half ? 72 : 144) * 1000 * bitrates[half][bitrate] / hz + (data[2] >> 1 & 1);
	frame->size = bitrate && (size_t)length < size ? (size_t)length : size;
	bool mono = data[3] >> 6 == 3;
	frame->header = (uint32_t)(version << 3 | rate << 1 | mono);
	frame->item = (AudioFormatListItem){
		.mASBD = {.mSampleRate = hz, .mFormatID = kAudioFormatMPEGLayer3, .mFramesPerPacket = half ? 576 : 1152, .mChannelsPerFrame = mono ? 1 : 2},
	};
	return true;
}

// An ADTS frame's header; false: it is none. item is left to adts_format.
static bool read_adts(const uint8_t *data, size_t size, struct frame *frame, size_t *header_size)
{
	if (size < ADTS_HEADER || data[0] != 0xff || (data[1] & 0xf6) != 0xf0)
		return false;
	size_t length = (size_t)(data[3] & 3) << 11 | (size_t)data[4] << 3 | data[5] >> 5, head = data[1] & 1 ? ADTS_HEADER : ADTS_HEADER + 2;
	if (length <= head || length > size)
		return false;
	frame->size = length;
	frame->header = (uint32_t)((data[2] & 0xfd) << 8 | data[3] >> 6);
	*header_size = head;
	return true;
}

// SBR that the csd doesn't name: the first packet, as an ADTS stream would have it, shows it.
static void look_for_sbr(struct media_codec *codec, const uint8_t *data, size_t size)
{
	size_t length = size + ADTS_HEADER;
	codec->maybe_sbr = false;
	int rate = (codec->csd[0] & 7) << 1 | codec->csd[1] >> 7, channels = codec->csd[1] >> 3 & 15;
	if (length > MAX_ADTS || rate > 12 || channels < 1 || channels > 7)
		return;
	uint8_t *packet = malloc(length);
	if (!packet)
		abort();
	memcpy(packet, (uint8_t[ADTS_HEADER]){0xff, 0xf1, (uint8_t)(1 << 6 | rate << 2 | channels >> 2), (uint8_t)((channels & 3) << 6 | length >> 11),
	                                      (uint8_t)(length >> 3), (uint8_t)((length & 7) << 5 | 0x1f), 0xfc},
	       ADTS_HEADER);
	memcpy(packet + ADTS_HEADER, data, size);
	AudioFormatListItem item;
	if (adts_format(packet, length, &item) && item.mASBD.mFormatID != kAudioFormatMPEG4AAC)
		start(codec, &item, NULL, 0);
	free(packet);
}

// One access unit from the start of data; *used: its size.
static enum media_codec_result decode(struct media_codec *codec, const uint8_t *data, size_t size, int64_t pts_us, size_t *used)
{
	struct frame frame = {.size = size};
	size_t header_size = 0;
	bool mp3 = codec->id == kAudioFormatMPEGLayer3, adts = codec->id == kAudioFormatMPEG4AAC && read_adts(data, size, &frame, &header_size);
	if ((mp3 && !read_mp3(data, size, &frame)) || (codec->header && !mp3 && !adts))
		return MEDIA_CODEC_FAILED;
	if ((mp3 || adts) && (!codec->converter || (codec->header && (codec->finished || codec->header != frame.header + 1)))) {
		if (codec->frames)
			return MEDIA_CODEC_FAILED; // another format within one packet
		if (adts && !adts_format(data, frame.size, &frame.item))
			return MEDIA_CODEC_FAILED;
		if (codec->converter && !codec->finished) {
			finish(codec);
			if (codec->frames)
				return MEDIA_CODEC_WAIT;
		}
		if (!start(codec, &frame.item, NULL, 0))
			return MEDIA_CODEC_FAILED;
		codec->header = frame.header + 1; // 0: the converter came from a csd
	}
	if (codec->maybe_sbr)
		look_for_sbr(codec, data + header_size, frame.size - header_size);
	int opus = codec->id == kAudioFormatOpus ? opus_frames(data, size) : 0;
	if (!codec->converter || (codec->id == kAudioFormatOpus && !opus))
		return MEDIA_CODEC_FAILED;
	*used = frame.size;

	if (!codec->frames)
		codec->pts_us = next_time(codec, pts_us);
	int start = codec->frames, got = convert(codec, (struct packet){.data = data + header_size, .size = (UInt32)(frame.size - header_size)});
	if (codec->skips && got < opus && opus - got <= OPUS_SKIP) {
		size_t missing = opus - got, channels = codec->format.mChannelsPerFrame;
		make_room(codec, (int)missing);
		int16_t *pcm = codec->pcm + start * channels;
		memmove(pcm + missing * channels, pcm, got * channels * sizeof(*pcm));
		memset(pcm, 0, missing * channels * sizeof(*pcm));
		codec->frames += (int)missing;
		got = opus;
	}
	codec->last = pts_us;
	if (!got) {
		if (codec->id == kAudioFormatFLAC)
			AudioConverterReset(codec->converter); // else no packet after a broken one decodes
		return MEDIA_CODEC_FAILED;
	}
	if (!codec->heard && codec->id != kAudioFormatOpus && codec->id != kAudioFormatFLAC)
		codec->lag = (int)codec->format.mFramesPerPacket - got;
	codec->heard = true;
	codec->skips = false;
	return MEDIA_CODEC_OK;
}

enum media_codec_result media_codec_send(struct media_codec *codec, const void *packet, size_t size, int64_t pts_us)
{
	if (!size)
		return MEDIA_CODEC_OK;
	if (codec->at < codec->frames)
		return MEDIA_CODEC_WAIT;
	codec->frames = codec->at = 0;
	const uint8_t *data = packet;
	size_t used = 0;
	enum media_codec_result result;
	@autoreleasepool {
		result = decode(codec, data, size, pts_us, &used);
		// MP3 and ADTS frames may share a packet
		for (size_t at = used; result == MEDIA_CODEC_OK && at < size; at += used)
			if (decode(codec, data + at, size - at, codec->last + codec->format.mFramesPerPacket * 1000000LL / (int)codec->format.mSampleRate, &used))
				break;
	}
	return result;
}

enum media_codec_result media_codec_receive(struct media_codec *codec, int16_t *pcm, size_t capacity, struct media_codec_frames *frames)
{
	if (codec->at == codec->frames && codec->draining && !codec->finished) {
		@autoreleasepool {
			finish(codec);
		}
	}
	if (codec->at == codec->frames)
		return codec->draining ? MEDIA_CODEC_END : MEDIA_CODEC_WAIT;
	int channels = (int)codec->format.mChannelsPerFrame, rate = (int)codec->format.mSampleRate;
	size_t room = capacity / (channels * sizeof(*pcm));
	int left = codec->frames - codec->at, count = room < (size_t)left ? (int)room : left;
	memcpy(pcm, codec->pcm + (size_t)codec->at * channels, (size_t)count * channels * sizeof(*pcm));
	*frames = (struct media_codec_frames){count, codec->pts_us, rate, channels};
	codec->at += count;
	codec->pts_us += count * 1000000LL / rate;
	return MEDIA_CODEC_OK;
}

void media_codec_drain(struct media_codec *codec)
{
	codec->draining = true;
}

void media_codec_flush(struct media_codec *codec)
{
	if (codec->converter)
		AudioConverterReset(codec->converter);
	codec->frames = codec->at = codec->lag = 0;
	codec->heard = codec->draining = codec->finished = false;
}

void media_codec_close(struct media_codec *codec)
{
	@autoreleasepool {
		if (codec->converter)
			AudioConverterDispose(codec->converter);
	}
	free(codec->pcm);
	free(codec);
}
