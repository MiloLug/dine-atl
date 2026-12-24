#import <AVFAudio/AVFAudio.h>
#import <AudioToolbox/AudioToolbox.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#define STB_VORBIS_HEADER_ONLY
#include "stb_vorbis.c"

#include "src/backends/media/ios/setup.h"
#include "src/shared/media_hooks.h"
#include "src/shared/media_voices.h"
#include "src/shared/upcall.h"
#include "src/slots/media.h"

void media_voices_queue(void (*load)(void *data), void *data)
{
	static dispatch_once_t once;
	static dispatch_queue_t queue;
	dispatch_once(&once, ^{
		queue = dispatch_queue_create("dine.media.sounds", DISPATCH_QUEUE_SERIAL);
	});
	dispatch_async(queue, ^{
		load(data);
	});
}

static bool decode_vorbis(int fd, float **pcm, uint64_t *count, int *channels, int *rate)
{
	int copy = dup(fd);
	FILE *file = copy < 0 ? NULL : fdopen(copy, "rb");
	if (!file) {
		if (copy >= 0)
			close(copy);
		return false;
	}
	int error;
	stb_vorbis *vorbis = stb_vorbis_open_file(file, true, &error, NULL);
	if (!vorbis)
		return false;
	stb_vorbis_info info = stb_vorbis_get_info(vorbis);
	*channels = info.channels;
	*rate = (int)info.sample_rate;
	bool ok = media_voices_fit(*rate, *channels);
	uint64_t cap = ok ? media_voices_cap(*channels) : 0;
	*pcm = ok ? malloc(cap * *channels * sizeof(float)) : NULL;
	ok = *pcm != NULL;
	*count = 0;
	while (ok && *count < cap) {
		int n = stb_vorbis_get_samples_float_interleaved(vorbis, *channels, *pcm + *count * *channels, (int)((cap - *count) * *channels));
		if (n <= 0)
			break;
		*count += n;
	}
	stb_vorbis_close(vorbis);
	return ok;
}

static AudioFileTypeID type_of(const unsigned char *magic)
{
	// an MP4 file begins with ftyp, a QuickTime one with any of these
	static const char *const atoms[] = {"ftyp", "moov", "mdat", "wide", "free", "skip"};
	for (int i = 0; i < sizeof(atoms) / sizeof(*atoms); i++)
		if (!memcmp(magic + 4, atoms[i], 4))
			return kAudioFileM4AType;
	if (!memcmp(magic, "RIFF", 4))
		return kAudioFileWAVEType;
	if (!memcmp(magic, "FORM", 4))
		return kAudioFileAIFFType;
	if (!memcmp(magic, "caff", 4))
		return kAudioFileCAFType;
	if (!memcmp(magic, "fLaC", 4))
		return kAudioFileFLACType;
	if (!memcmp(magic, "#!AMR", 5))
		return kAudioFileAMRType;
	if (magic[0] == 0xff && (magic[1] & 0xf6) == 0xf0)
		return kAudioFileAAC_ADTSType;
	if (magic[0] == 0xff && (magic[1] & 0xe0) == 0xe0)
		return kAudioFileMP3Type;
	return 0;
}

AudioFileTypeID media_ios_file_type(int fd, off_t *start)
{
	unsigned char magic[10] = {0};
	off_t at = 0;
	while (pread(fd, magic, sizeof(magic), at) == sizeof(magic) && !memcmp(magic, "ID3", 3)) {
		at += 10 + (magic[5] & 0x10 ? 10 : 0); // the header, and a footer
		at += (magic[6] & 0x7f) << 21 | (magic[7] & 0x7f) << 14 | (magic[8] & 0x7f) << 7 | (magic[9] & 0x7f);
		memset(magic, 0, sizeof(magic));
	}
	if (start)
		*start = at;
	AudioFileTypeID type = type_of(magic);
	return at && type != kAudioFileFLACType && type != kAudioFileAAC_ADTSType ? kAudioFileMP3Type : type;
}

NSString *media_ios_mime(AudioFileTypeID type)
{
	switch (type) {
	case kAudioFileWAVEType:
		return @"audio/wav";
	case kAudioFileAIFFType:
		return @"audio/aiff";
	case kAudioFileCAFType:
		return @"audio/x-caf";
	case kAudioFileFLACType:
		return @"audio/flac";
	case kAudioFileM4AType:
		return @"video/mp4"; // of its sound and a QuickTime file too
	case kAudioFileAMRType:
		return @"audio/amr";
	case kAudioFileAAC_ADTSType:
		return @"audio/aac";
	case kAudioFileMP3Type:
		return @"audio/mpeg";
	default:
		return nil;
	}
}

static OSStatus read_at(void *data, SInt64 position, UInt32 count, void *buffer, UInt32 *got)
{
	ssize_t n = pread(*(int *)data, buffer, count, position);
	*got = n > 0 ? (UInt32)n : 0;
	return n < 0 ? kAudioFileUnspecifiedError : noErr;
}

static SInt64 size_of(void *data)
{
	struct stat st;
	return fstat(*(int *)data, &st) ? 0 : st.st_size;
}

static bool decode_file(int fd, AudioFileTypeID type, float **pcm, uint64_t *count, int *channels, int *rate)
{
	AudioFileID file;
	if (AudioFileOpenWithCallbacks(&fd, read_at, NULL, size_of, NULL, type, &file))
		return false;
	ExtAudioFileRef ext;
	if (ExtAudioFileWrapAudioFileID(file, false, &ext)) {
		AudioFileClose(file);
		return false;
	}
	AudioStreamBasicDescription in;
	UInt32 size = sizeof(in);
	bool ok = !ExtAudioFileGetProperty(ext, kExtAudioFileProperty_FileDataFormat, &size, &in);
	*channels = ok ? (int)in.mChannelsPerFrame : 0;
	*rate = ok ? (int)lround(in.mSampleRate) : 0;
	ok = ok && media_voices_fit(*rate, *channels);
	AudioStreamBasicDescription client = {
	    .mSampleRate = in.mSampleRate,
	    .mFormatID = kAudioFormatLinearPCM,
	    .mFormatFlags = kAudioFormatFlagIsFloat | kAudioFormatFlagIsPacked,
	    .mBytesPerPacket = (UInt32)(*channels * sizeof(float)),
	    .mFramesPerPacket = 1,
	    .mBytesPerFrame = (UInt32)(*channels * sizeof(float)),
	    .mChannelsPerFrame = (UInt32)*channels,
	    .mBitsPerChannel = 32,
	};
	ok = ok && !ExtAudioFileSetProperty(ext, kExtAudioFileProperty_ClientDataFormat, sizeof(client), &client);
	uint64_t cap = ok ? media_voices_cap(*channels) : 0;
	*pcm = ok ? malloc(cap * *channels * sizeof(float)) : NULL;
	ok = *pcm != NULL;
	*count = 0;
	while (ok && *count < cap) {
		UInt32 n = (UInt32)(cap - *count);
		AudioBufferList list = {1, {{(UInt32)*channels, (UInt32)(n * *channels * sizeof(float)), *pcm + *count * *channels}}};
		if (ExtAudioFileRead(ext, &n, &list))
			ok = false;
		if (n == 0)
			break;
		*count += n;
	}
	ExtAudioFileDispose(ext);
	AudioFileClose(file);
	if (!ok) {
		free(*pcm);
		*pcm = NULL;
	}
	return ok;
}

bool media_voices_decode(int fd, struct media_pcm *pcm)
{
	char magic[4];
	ssize_t got = pread(fd, magic, sizeof(magic), 0);
	if (got < 0)
		return false;
	return got >= 4 && !memcmp(magic, "OggS", 4)
	           ? decode_vorbis(fd, &pcm->samples, &pcm->frames, &pcm->channels, &pcm->rate)
	           : decode_file(fd, media_ios_file_type(fd, NULL), &pcm->samples, &pcm->frames, &pcm->channels, &pcm->rate);
}

// the render thread's
static void render(AVAudioFrameCount frames, AudioBufferList *data, BOOL *silence)
{
	float *left = data->mBuffers[0].mData;
	float *right = data->mNumberBuffers > 1 ? data->mBuffers[1].mData : NULL;
	bool any = media_voices_mix(left, right, 1, (int)frames);
	static float gain = 1;
	media_ios_fade(&gain, left, right, frames, MEDIA_VOICES_RATE);
	*silence = !any;
#ifdef ATL_TEST_HOOKS
	if (any)
		atl_upcall_media_rendered(frames);
#endif
}

void media_ios_attach_voices(AVAudioEngine *engine)
{
	AVAudioFormat *format = [[AVAudioFormat alloc] initStandardFormatWithSampleRate:MEDIA_VOICES_RATE channels:2];
	AVAudioSourceNode *node = [[AVAudioSourceNode alloc]
	    initWithFormat:format
	       renderBlock:^OSStatus(BOOL *silence, const AudioTimeStamp *timestamp, AVAudioFrameCount frames, AudioBufferList *data) {
		       render(frames, data, silence);
		       return noErr;
	       }];
	[engine attachNode:node];
	[engine connect:node to:engine.mainMixerNode format:format];
}

void media_voices_started(void)
{
	media_ios_set_up();
	media_ios_voices_started();
}
