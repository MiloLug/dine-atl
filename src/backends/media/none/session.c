/* SPDX-License-Identifier: MIT */
#include "src/backends/none_log.h"
#include "src/slots/media.h"

void media_session_set(enum media_session_policy policy, bool recording)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "session set");
}

enum media_session_take media_session_try(enum media_session_policy policy, bool recording)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "session try");
	return MEDIA_SESSION_KEPT;
}

// AOSP's default music volume, index 5 of 15 (AudioService's boot defaults)
float media_volume_get(void)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "volume get");
	return 5.0f / 15;
}

void media_volume_set(float level)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "volume set");
}
