#import <AVFAudio/AVFAudio.h>
#import <AudioToolbox/AudioToolbox.h>
#include <fcntl.h>
#include <math.h>
#include <sched.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#define STB_VORBIS_HEADER_ONLY
#include "stb_vorbis.c"

#include "src/backends/media/ios/setup.h"
#include "src/shared/media_hooks.h"
#include "src/shared/upcall.h"
#include "src/slots/media.h"

// SoundPool.cpp's kDefaultHeapSize (of 16-bit PCM), kMaxSampleRate and FCC_8
#define CAP_BYTES (1024 * 1024)
#define MAX_RATE 48000
#define MAX_CHANNELS 8
#define MIX_RATE 48000
#define MAX_VOICES 128

/* A sound is stereo float frames at the file's rate; the voices node mixes the playing voices
 * into one stream, resampling each by linear interpolation. Voices are static slots, so a render
 * pass reads them with no lock and no free under it: busy keeps a pass and a stop apart. */
struct media_sound {
	uint64_t token;
	atomic_int refs; // the load's, the unload's, each voice's
	atomic_bool unloaded;
	int fd; // the file's, opened at the load as AOSP dups it: the app may delete it next
	// set before the load's upcall
	float *frames;
	uint64_t count;
	int rate;
};

enum voice_state { FREE, CLAIMED, PLAYING, ENDED };

struct media_voice {
	_Atomic int state;
	atomic_bool busy, paused;
	_Atomic float left, right, rate;
	_Atomic int loops;
	struct media_sound *sound;
	double at; // under busy: the sound's frame it plays
};

static struct media_voice voices[MAX_VOICES];

static dispatch_queue_t decode_queue(void)
{
	static dispatch_once_t once;
	static dispatch_queue_t queue;
	dispatch_once(&once, ^{
		queue = dispatch_queue_create("dine.media.sounds", DISPATCH_QUEUE_SERIAL);
	});
	return queue;
}

static void sound_drop(struct media_sound *sound)
{
	if (atomic_fetch_sub(&sound->refs, 1) != 1)
		return;
	free(sound->frames);
	free(sound);
}

static bool fits(int rate, int channels)
{
	return rate > 0 && rate <= MAX_RATE && channels >= 1 && channels <= MAX_CHANNELS;
}

static uint64_t cap_frames(int channels)
{
	return CAP_BYTES / (2 * (uint64_t)channels);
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
	bool ok = fits(*rate, *channels);
	uint64_t cap = ok ? cap_frames(*channels) : 0;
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

// the file comes as a descriptor: the type from its first bytes
static AudioFileTypeID type_of(const unsigned char *magic)
{
	if (!memcmp(magic, "RIFF", 4))
		return kAudioFileWAVEType;
	if (!memcmp(magic, "FORM", 4))
		return kAudioFileAIFFType;
	if (!memcmp(magic, "caff", 4))
		return kAudioFileCAFType;
	if (!memcmp(magic, "fLaC", 4))
		return kAudioFileFLACType;
	if (!memcmp(magic + 4, "ftyp", 4))
		return kAudioFileM4AType;
	if (!memcmp(magic, "#!AMR", 5))
		return kAudioFileAMRType;
	if (magic[0] == 0xff && (magic[1] & 0xf6) == 0xf0)
		return kAudioFileAAC_ADTSType;
	if (!memcmp(magic, "ID3", 3) || (magic[0] == 0xff && (magic[1] & 0xe0) == 0xe0))
		return kAudioFileMP3Type;
	return 0;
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
	ok = ok && fits(*rate, *channels);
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
	uint64_t cap = ok ? cap_frames(*channels) : 0;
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

// AudioFormat's order: front left, front right, then the rest, which both sides share (as out.m)
static float *to_stereo(float *pcm, uint64_t count, int channels)
{
	if (channels == 2)
		return pcm;
	float *stereo = malloc((count ? count : 1) * 2 * sizeof(float));
	if (stereo) {
		for (uint64_t i = 0; i < count; i++) {
			const float *in = pcm + i * channels;
			float l = in[0], r = channels > 1 ? in[1] : l;
			if (channels > 2) {
				float rest = 0;
				for (int c = 2; c < channels; c++)
					rest += in[c];
				rest /= channels - 2;
				l = (l + rest) / 2;
				r = (r + rest) / 2;
			}
			stereo[i * 2] = l;
			stereo[i * 2 + 1] = r;
		}
	}
	free(pcm);
	return stereo;
}

static bool decode(struct media_sound *sound)
{
	unsigned char magic[8] = {0};
	ssize_t got = sound->fd < 0 ? -1 : pread(sound->fd, magic, sizeof(magic), 0);
	if (got < 0)
		return false;
	float *pcm;
	uint64_t count;
	int channels, rate;
	bool ok = got >= 4 && !memcmp(magic, "OggS", 4) ? decode_vorbis(sound->fd, &pcm, &count, &channels, &rate)
	                                                 : decode_file(sound->fd, type_of(magic), &pcm, &count, &channels, &rate);
	if (!ok)
		return false;
	sound->frames = to_stereo(pcm, count, channels);
	sound->count = count;
	sound->rate = rate;
	return sound->frames != NULL;
}

struct media_sound *media_sound_load(const char *path, uint64_t token)
{
	struct media_sound *sound = calloc(1, sizeof(*sound));
	if (!sound)
		abort();
	sound->fd = open(path, O_RDONLY | O_CLOEXEC);
	sound->token = token;
	atomic_init(&sound->refs, 2);
	dispatch_async(decode_queue(), ^{
		bool ok = !atomic_load(&sound->unloaded) && decode(sound);
		if (sound->fd >= 0)
			close(sound->fd);
		atl_upcall_media_sound_loaded(sound->token, ok);
		sound_drop(sound);
	});
	return sound;
}

void media_sound_unload(struct media_sound *sound)
{
	atomic_store(&sound->unloaded, true);
	sound_drop(sound);
}

static bool try_take(struct media_voice *voice)
{
	return !atomic_exchange_explicit(&voice->busy, true, memory_order_acquire);
}

static void give(struct media_voice *voice)
{
	atomic_store_explicit(&voice->busy, false, memory_order_release);
}

// the render thread's, under busy: whether it played any frame
static bool mix(struct media_voice *voice, float *left, float *right, AVAudioFrameCount frames)
{
	const struct media_sound *sound = voice->sound;
	if (!sound->count) {
		atomic_store_explicit(&voice->state, ENDED, memory_order_release);
		return false;
	}
	double step = (double)sound->rate / MIX_RATE * atomic_load_explicit(&voice->rate, memory_order_relaxed);
	float gain_left = atomic_load_explicit(&voice->left, memory_order_relaxed);
	float gain_right = atomic_load_explicit(&voice->right, memory_order_relaxed);
	double at = voice->at;
	for (AVAudioFrameCount i = 0; i < frames; i++) {
		if (at >= sound->count) {
			int loops = atomic_load_explicit(&voice->loops, memory_order_relaxed);
			while (loops > 0 && !atomic_compare_exchange_weak_explicit(&voice->loops, &loops, loops - 1, memory_order_relaxed, memory_order_relaxed))
				;
			if (loops == 0) {
				atomic_store_explicit(&voice->state, ENDED, memory_order_release);
				break;
			}
			at = fmod(at - sound->count, sound->count);
		}
		uint64_t index = (uint64_t)at;
		uint64_t next = index + 1 < sound->count ? index + 1 : index;
		float part = (float)(at - index);
		const float *a = sound->frames + index * 2, *b = sound->frames + next * 2;
		left[i] += (a[0] + (b[0] - a[0]) * part) * gain_left;
		if (right)
			right[i] += (a[1] + (b[1] - a[1]) * part) * gain_right;
		at += step;
	}
	voice->at = at;
	return true;
}

// the render thread's
static void render(AVAudioFrameCount frames, AudioBufferList *data, BOOL *silence)
{
	float *left = data->mBuffers[0].mData;
	float *right = data->mNumberBuffers > 1 ? data->mBuffers[1].mData : NULL;
	memset(left, 0, frames * sizeof(float));
	if (right)
		memset(right, 0, frames * sizeof(float));
	bool any = false;
	for (int i = 0; i < MAX_VOICES; i++) {
		struct media_voice *voice = &voices[i];
		if (atomic_load_explicit(&voice->state, memory_order_acquire) != PLAYING || atomic_load_explicit(&voice->paused, memory_order_relaxed)
		    || !try_take(voice))
			continue;
		if (atomic_load_explicit(&voice->state, memory_order_acquire) == PLAYING)
			any |= mix(voice, left, right, frames);
		give(voice);
	}
	*silence = !any;
#ifdef ATL_TEST_HOOKS
	if (any)
		atl_upcall_media_rendered(frames);
#endif
}

void media_ios_attach_voices(AVAudioEngine *engine)
{
	AVAudioFormat *format = [[AVAudioFormat alloc] initStandardFormatWithSampleRate:MIX_RATE channels:2];
	AVAudioSourceNode *node = [[AVAudioSourceNode alloc]
	    initWithFormat:format
	       renderBlock:^OSStatus(BOOL *silence, const AudioTimeStamp *timestamp, AVAudioFrameCount frames, AudioBufferList *data) {
		       render(frames, data, silence);
		       return noErr;
	       }];
	[engine attachNode:node];
	[engine connect:node to:engine.mainMixerNode format:format];
}

bool media_ios_voices_playing(void)
{
	for (int i = 0; i < MAX_VOICES; i++) {
		if (atomic_load(&voices[i].state) == PLAYING && !atomic_load(&voices[i].paused))
			return true;
	}
	return false;
}

struct media_voice *media_voice_play(struct media_sound *sound, float left, float right, int loops, float rate)
{
	media_ios_set_up();
	for (int i = 0; i < MAX_VOICES; i++) {
		struct media_voice *voice = &voices[i];
		int free_state = FREE;
		if (!atomic_compare_exchange_strong(&voice->state, &free_state, CLAIMED))
			continue;
		atomic_fetch_add(&sound->refs, 1);
		voice->sound = sound;
		voice->at = 0;
		atomic_store(&voice->paused, false);
		atomic_store(&voice->left, left);
		atomic_store(&voice->right, right);
		atomic_store(&voice->rate, rate);
		atomic_store(&voice->loops, loops);
		atomic_store_explicit(&voice->state, PLAYING, memory_order_release);
		media_ios_voices_started();
		return voice;
	}
	return NULL;
}

void media_voice_stop(struct media_voice *voice)
{
	while (!try_take(voice))
		sched_yield();
	struct media_sound *sound = voice->sound;
	atomic_store_explicit(&voice->state, FREE, memory_order_release);
	give(voice);
	sound_drop(sound);
}

void media_voice_pause(struct media_voice *voice)
{
	atomic_store(&voice->paused, true);
}

void media_voice_resume(struct media_voice *voice)
{
	atomic_store(&voice->paused, false);
	if (atomic_load(&voice->state) == PLAYING)
		media_ios_voices_started();
}

void media_voice_gain(struct media_voice *voice, float left, float right)
{
	atomic_store(&voice->left, left);
	atomic_store(&voice->right, right);
}

void media_voice_rate(struct media_voice *voice, float rate)
{
	atomic_store(&voice->rate, rate);
}

void media_voice_loops(struct media_voice *voice, int loops)
{
	atomic_store(&voice->loops, loops);
}

bool media_voice_active(struct media_voice *voice)
{
	return atomic_load(&voice->state) == PLAYING;
}
