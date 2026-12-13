#include <stdlib.h>

#include "src/shared/upcall.h"
#include "src/slots/media.h"

struct media_sound {
	char unused;
};

struct media_voice {
	char unused;
};

struct media_in *media_in_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	return NULL;
}

int media_in_read(struct media_in *in, void *data, int frames)
{
	return 0;
}

void media_in_wait(struct media_in *in, int max_ms)
{
}

void media_in_start(struct media_in *in)
{
}

void media_in_stop(struct media_in *in)
{
}

void media_in_close(struct media_in *in)
{
}

struct media_sound *media_sound_load(const char *path, uint64_t token)
{
	struct media_sound *sound = malloc(sizeof(*sound));
	if (!sound)
		abort();
	atl_upcall_media_sound_loaded(token, true);
	return sound;
}

void media_sound_unload(struct media_sound *sound)
{
	free(sound);
}

struct media_voice *media_voice_play(struct media_sound *sound, float left, float right, int loops, float rate)
{
	struct media_voice *voice = malloc(sizeof(*voice));
	if (!voice)
		abort();
	return voice;
}

void media_voice_stop(struct media_voice *voice)
{
	free(voice);
}

void media_voice_pause(struct media_voice *voice)
{
}

void media_voice_resume(struct media_voice *voice)
{
}

void media_voice_gain(struct media_voice *voice, float left, float right)
{
}

void media_voice_rate(struct media_voice *voice, float rate)
{
}

void media_voice_loops(struct media_voice *voice, int loops)
{
}

bool media_voice_active(struct media_voice *voice)
{
	return false;
}

void media_session_set(enum media_session_policy policy, bool recording)
{
}
