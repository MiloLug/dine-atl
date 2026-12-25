/* SPDX-License-Identifier: MIT */
#include <stdlib.h>

#include "src/backends/none_log.h"
#include "src/shared/upcall.h"
#include "src/slots/media.h"

// sounds load without decoding; each voice has ended when play returns it

struct media_sound {
	char unused;
};

struct media_voice {
	char unused;
};

struct media_sound *media_sound_load(const char *path, uint64_t token)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "sound load");
	struct media_sound *sound = malloc(sizeof(*sound));
	if (!sound)
		abort();
	atl_upcall_media_sound_loaded(token, true);
	return sound;
}

void media_sound_unload(struct media_sound *sound)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "sound unload");
	free(sound);
}

struct media_voice *media_voice_play(struct media_sound *sound, float left, float right, int loops, float rate)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "voice play");
	struct media_voice *voice = malloc(sizeof(*voice));
	if (!voice)
		abort();
	return voice;
}

void media_voice_stop(struct media_voice *voice)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "voice stop");
	free(voice);
}

void media_voice_pause(struct media_voice *voice)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "voice pause");
}

void media_voice_resume(struct media_voice *voice)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "voice resume");
}

void media_voice_gain(struct media_voice *voice, float left, float right)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "voice gain");
}

void media_voice_rate(struct media_voice *voice, float rate)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "voice rate");
}

void media_voice_loops(struct media_voice *voice, int loops)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "voice loops");
}

bool media_voice_active(struct media_voice *voice)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "voice active");
	return false;
}
