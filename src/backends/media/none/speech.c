/* SPDX-License-Identifier: MIT */
#include <stddef.h>

#include "src/backends/none_log.h"
#include "src/slots/media.h"

struct media_speech *media_speech_open(void *owner, struct media_speech_voice **voices, int *n_voices)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "speech open");
	return NULL;
}

bool media_speech_say(struct media_speech *speech, uint64_t utterance, const char *text, const struct media_speech_params *params)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "speech say");
	return false;
}

void media_speech_stop(struct media_speech *speech)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "speech stop");
}

bool media_speech_alive(struct media_speech *speech)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "speech alive");
	return false;
}

void media_speech_close(struct media_speech *speech)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "speech close");
}
