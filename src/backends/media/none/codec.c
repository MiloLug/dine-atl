/* SPDX-License-Identifier: MIT */
#include "src/backends/none_log.h"
#include "src/slots/media.h"

int media_codec_types(const struct media_codec_type **types)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "codec types");
	*types = NULL;
	return 0;
}

struct media_codec *media_codec_open(const char *mime, int rate, int channels, const void *csd, size_t size)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "codec open");
	return NULL;
}

enum media_codec_result media_codec_send(struct media_codec *codec, const void *packet, size_t size, int64_t pts_us)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "codec send");
	return MEDIA_CODEC_FAILED;
}

enum media_codec_result media_codec_receive(struct media_codec *codec, int16_t *pcm, size_t capacity, struct media_codec_frames *frames)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "codec receive");
	return MEDIA_CODEC_FAILED;
}

void media_codec_drain(struct media_codec *codec)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "codec drain");
}

void media_codec_flush(struct media_codec *codec)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "codec flush");
}

void media_codec_close(struct media_codec *codec)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "codec close");
}
