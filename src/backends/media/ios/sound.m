/* SPDX-License-Identifier: MIT */
#import <AVFAudio/AVFAudio.h>
#import <AudioToolbox/AudioToolbox.h>
#import <Foundation/Foundation.h>
#include <sys/stat.h>
#include <unistd.h>

#define STB_VORBIS_HEADER_ONLY
#include "stb_vorbis.c"

#include "src/backends/media/ios/setup.h"
#include "src/shared/media_voices.h"
#include "src/shared/upcall.h"

#define READ_FRAMES 4096
#define MAX_LISTED 8
#define ID3_HEADER 10

/* The file type by its first bytes. */

static bool is_adts(const uint8_t *data)
{
	int length = (data[3] & 3) << 11 | data[4] << 3 | data[5] >> 5;
	return data[0] == 0xff && (data[1] & 0xf6) == 0xf0 && (data[2] >> 2 & 15) < 13 && length > 7;
}

// of any MPEG audio layer
static bool is_mp3(const uint8_t *data)
{
	return data[0] == 0xff && (data[1] & 0xe0) == 0xe0 && (data[1] & 6) && (data[1] >> 3 & 3) != 1 && data[2] >> 4 != 15 && (data[2] >> 2 & 3) != 3;
}

uint32_t media_ios_file_type(int fd, off_t *start)
{
	// QuickTime's files need no ftyp
	static const char ATOMS[][5] = {"ftyp", "moov", "mdat", "free", "skip", "wide"};
	uint8_t data[12];
	off_t at = 0;
	bool tagged = false;
	for (;;) {
		memset(data, 0, sizeof(data));
		if (pread(fd, data, sizeof(data), at) <= 0)
			return 0;
		if (memcmp(data, "ID3", 3))
			break;
		tagged = true;
		at += ID3_HEADER + ((data[6] & 0x7f) << 21 | (data[7] & 0x7f) << 14 | (data[8] & 0x7f) << 7 | (data[9] & 0x7f));
		if (data[5] & 0x10) // a footer
			at += ID3_HEADER;
	}
	if (start)
		*start = at;
	if (!memcmp(data, "fLaC", 4))
		return kAudioFileFLACType;
	if (is_adts(data))
		return kAudioFileAAC_ADTSType;
	if (tagged || is_mp3(data))
		return kAudioFileMP3Type;
	if (!memcmp(data, "RIFF", 4) && !memcmp(data + 8, "WAVE", 4))
		return kAudioFileWAVEType;
	if (!memcmp(data, "FORM", 4) && !memcmp(data + 8, "AIFF", 4))
		return kAudioFileAIFFType;
	if (!memcmp(data, "FORM", 4) && !memcmp(data + 8, "AIFC", 4))
		return kAudioFileAIFCType;
	if (!memcmp(data, "caff", 4))
		return kAudioFileCAFType;
	if (!memcmp(data, "#!AMR", 5))
		return kAudioFileAMRType;
	for (size_t i = 0; i < sizeof(ATOMS) / sizeof(*ATOMS); i++)
		if (!memcmp(data + 4, ATOMS[i], 4))
			return kAudioFileMPEG4Type;
	return 0;
}

NSString *media_ios_mime(uint32_t type)
{
	switch (type) {
		case kAudioFileWAVEType:
			return @"audio/wav";
		case kAudioFileAIFFType:
		case kAudioFileAIFCType:
			return @"audio/aiff";
		case kAudioFileCAFType:
			return @"audio/x-caf";
		case kAudioFileFLACType:
			return @"audio/flac";
		case kAudioFileAMRType:
			return @"audio/amr";
		case kAudioFileAAC_ADTSType:
			return @"audio/aac";
		case kAudioFileMP3Type:
			return @"audio/mpeg";
		case kAudioFileMPEG4Type:
			return @"video/mp4";
		default:
			return nil;
	}
}

/* The decode. */

// room for media_voices_cap frames; false: SoundPool doesn't take the shape
static bool make_room(struct media_pcm *pcm, int rate, int channels)
{
	if (!media_voices_fit(rate, channels))
		return false;
	pcm->rate = rate;
	pcm->channels = channels;
	pcm->samples = malloc(media_voices_cap(channels) * channels * sizeof(float));
	return pcm->samples;
}

// what the next read may write, at most READ_FRAMES
static int room(const struct media_pcm *pcm)
{
	return (int)MIN(media_voices_cap(pcm->channels) - pcm->frames, READ_FRAMES);
}

// Vorbis' order, by the count of channels, to AudioFormat's
static void reorder_vorbis(float *samples, int frames, int channels)
{
	static const uint8_t FROM[][MEDIA_MAX_CHANNELS] = {
		[3] = {0, 2, 1},
		[5] = {0, 2, 1, 3, 4},
		[6] = {0, 2, 1, 5, 3, 4},
		[7] = {0, 2, 1, 6, 5, 3, 4},
		[8] = {0, 2, 1, 7, 5, 6, 3, 4},
	};
	if (channels < 3 || channels == 4)
		return;
	for (float *frame = samples; frames > 0; frames--, frame += channels) {
		float before[MEDIA_MAX_CHANNELS];
		memcpy(before, frame, channels * sizeof(float));
		for (int i = 0; i < channels; i++)
			frame[i] = before[FROM[channels][i]];
	}
}

static void decode_vorbis(int fd, struct media_pcm *pcm)
{
	int own = dup(fd), error = 0;
	FILE *file = own >= 0 ? fdopen(own, "rb") : NULL;
	if (!file) {
		if (own >= 0)
			close(own);
		return;
	}
	rewind(file);
	stb_vorbis *vorbis = stb_vorbis_open_file(file, true, &error, NULL); // closes file, also when it fails
	if (!vorbis) {
		NSLog(@"media: ios sound vorbis: error %d", error);
		return;
	}
	stb_vorbis_info info = stb_vorbis_get_info(vorbis);
	if (make_room(pcm, (int)info.sample_rate, info.channels)) {
		int frames;
		do {
			float *to = pcm->samples + pcm->frames * pcm->channels;
			frames = stb_vorbis_get_samples_float_interleaved(vorbis, pcm->channels, to, room(pcm) * pcm->channels);
			reorder_vorbis(to, frames, pcm->channels);
			pcm->frames += frames;
		} while (frames > 0);
	}
	stb_vorbis_close(vorbis);
}

static OSStatus read_file(void *data, SInt64 at, UInt32 size, void *buffer, UInt32 *got)
{
	ssize_t n = pread(*(int *)data, buffer, size, at);
	*got = n > 0 ? (UInt32)n : 0;
	return n < 0 ? kAudioFileUnspecifiedError : noErr;
}

static SInt64 file_size(void *data)
{
	struct stat file;
	return fstat(*(int *)data, &file) ? 0 : file.st_size;
}

// the rate and channels of the richest format that this iOS decodes: HE-AAC's own is its core's
static bool find_shape(AudioFileID file, AudioStreamBasicDescription *format)
{
	AudioFormatListItem list[MAX_LISTED];
	UInt32 size = sizeof(list), index, index_size = sizeof(index);
	if (!AudioFileGetProperty(file, kAudioFilePropertyFormatList, &size, list) && size >= sizeof(*list)
	    && !AudioFormatGetProperty(kAudioFormatProperty_FirstPlayableFormatFromList, size, list, &index_size, &index)) {
		*format = list[index].mASBD;
		return true;
	}
	size = sizeof(*format);
	return !AudioFileGetProperty(file, kAudioFilePropertyDataFormat, &size, format);
}

static void order_channels(ExtAudioFileRef file)
{
	UInt32 size = 0;
	if (ExtAudioFileGetPropertyInfo(file, kExtAudioFileProperty_FileChannelLayout, &size, NULL) || !size)
		return;
	AudioChannelLayout *layout = calloc(1, size + sizeof(*layout));
	if (!layout)
		abort();
	OSStatus status = ExtAudioFileGetProperty(file, kExtAudioFileProperty_FileChannelLayout, &size, layout);
	AudioChannelLayoutTag tag = layout->mChannelLayoutTag;
	if (!status && tag != kAudioChannelLayoutTag_UseChannelDescriptions) {
		bool bitmap = tag == kAudioChannelLayoutTag_UseChannelBitmap;
		UInt32 from = bitmap ? layout->mChannelBitmap : tag;
		AudioFormatPropertyID property = bitmap ? kAudioFormatProperty_ChannelLayoutForBitmap : kAudioFormatProperty_ChannelLayoutForTag;
		free(layout);
		size = 0;
		status = AudioFormatGetPropertyInfo(property, sizeof(from), &from, &size);
		layout = calloc(1, size + sizeof(*layout));
		if (!layout)
			abort();
		if (!status)
			status = AudioFormatGetProperty(property, sizeof(from), &from, &size, layout);
	}
	if (!status) {
		media_ios_order_channels(layout);
		status = ExtAudioFileSetProperty(file, kExtAudioFileProperty_ClientChannelLayout, size, layout);
	}
	if (status)
		NSLog(@"media: ios sound channel order: %d", (int)status);
	free(layout);
}

static OSStatus read_frames(ExtAudioFileRef file, struct media_pcm *pcm)
{
	UInt32 frames, channels = (UInt32)pcm->channels;
	AudioStreamBasicDescription format = {
		.mSampleRate = pcm->rate,
		.mFormatID = kAudioFormatLinearPCM,
		.mFormatFlags = kAudioFormatFlagsNativeFloatPacked,
		.mBytesPerPacket = channels * sizeof(float),
		.mFramesPerPacket = 1,
		.mBytesPerFrame = channels * sizeof(float),
		.mChannelsPerFrame = channels,
		.mBitsPerChannel = 32,
	};
	OSStatus status = ExtAudioFileSetProperty(file, kExtAudioFileProperty_ClientDataFormat, sizeof(format), &format);
	if (!status && channels > 2)
		order_channels(file);
	do {
		frames = (UInt32)room(pcm);
		if (status || !frames)
			break;
		AudioBufferList buffers = {1, {{channels, frames * format.mBytesPerFrame, pcm->samples + pcm->frames * channels}}};
		status = ExtAudioFileRead(file, &frames, &buffers);
		if (!status)
			pcm->frames += frames;
	} while (frames);
	return status;
}

static void decode_file(int fd, struct media_pcm *pcm)
{
	AudioFileID file;
	ExtAudioFileRef reader;
	OSStatus status = AudioFileOpenWithCallbacks(&fd, read_file, NULL, file_size, NULL, media_ios_file_type(fd, NULL), &file);
	if (status) {
		NSLog(@"media: ios sound open: %d", (int)status);
		return;
	}
	AudioStreamBasicDescription format;
	if (find_shape(file, &format) && make_room(pcm, (int)format.mSampleRate, (int)format.mChannelsPerFrame)) {
		status = ExtAudioFileWrapAudioFileID(file, false, &reader);
		if (!status) {
			status = read_frames(reader, pcm);
			ExtAudioFileDispose(reader);
		}
		if (status)
			NSLog(@"media: ios sound decode: %d", (int)status);
	}
	AudioFileClose(file);
}

bool media_voices_decode(int fd, struct media_pcm *pcm)
{
	char magic[4] = {0};
	*pcm = (struct media_pcm){0};
	@autoreleasepool {
		if (pread(fd, magic, sizeof(magic), 0) == sizeof(magic) && !memcmp(magic, "OggS", 4))
			decode_vorbis(fd, pcm);
		else
			decode_file(fd, pcm);
	}
	// a file that breaks off plays up to there
	if (pcm->frames)
		return true;
	free(pcm->samples);
	return false;
}

void media_voices_queue(void (*load)(void *data), void *data)
{
	static dispatch_once_t once;
	static dispatch_queue_t loads;
	dispatch_once(&once, ^{
		loads = dispatch_queue_create("dine.media.sounds", DISPATCH_QUEUE_SERIAL);
	});
	dispatch_async_f(loads, data, load);
}

/* The output. */

void media_voices_started(void)
{
	media_ios_set_up();
	media_ios_voices_started();
}

void media_ios_attach_voices(AVAudioEngine *engine)
{
	AVAudioFormat *format = [[AVAudioFormat alloc] initStandardFormatWithSampleRate:MEDIA_VOICES_RATE channels:2];
	__block float gain = 1;
	AVAudioSourceNode *node = [[AVAudioSourceNode alloc]
	    initWithFormat:format
	       renderBlock:^OSStatus(BOOL *silence, const AudioTimeStamp *timestamp, AVAudioFrameCount frames, AudioBufferList *data) {
		       float *left = data->mBuffers[0].mData;
		       float *right = data->mNumberBuffers > 1 ? data->mBuffers[1].mData : NULL;
		       bool played = media_voices_mix(left, right, 1, (int)frames);
		       media_ios_fade(&gain, left, right, frames, MEDIA_VOICES_RATE);
#ifdef ATL_TEST_HOOKS
		       if (played)
			       atl_upcall_media_rendered(frames);
#endif
		       *silence = !played;
		       return noErr;
	       }];
	[engine attachNode:node];
	[engine connect:node to:engine.mainMixerNode format:format];
}
