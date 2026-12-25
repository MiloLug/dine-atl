/* SPDX-License-Identifier: MIT */
#include "src/backends/none_log.h"
#include "src/slots/media.h"

struct media_extractor *media_extractor_open(const char *path)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "extractor open");
	return NULL;
}

int media_extractor_tracks(struct media_extractor *extractor, const struct media_track_format **formats)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "extractor tracks");
	*formats = NULL;
	return 0;
}

struct media_track *media_track_open(struct media_extractor *extractor, int index)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "track open");
	return NULL;
}

void media_track_seek(struct media_track *track, int64_t time_us, enum media_player_seek_mode mode)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "track seek");
}

enum media_track_result media_track_read(struct media_track *track, struct media_sample *sample)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "track read");
	return MEDIA_TRACK_END;
}

void media_track_close(struct media_track *track)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "track close");
}

void media_extractor_cancel(struct media_extractor *extractor)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "extractor cancel");
}

void media_extractor_close(struct media_extractor *extractor)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "extractor close");
}

struct media_metadata *media_metadata_open(const char *path)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "metadata open");
	return NULL;
}

void media_metadata_close(struct media_metadata *metadata)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "metadata close");
}
