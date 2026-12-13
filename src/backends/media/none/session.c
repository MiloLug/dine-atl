#include "src/backends/none_log.h"
#include "src/slots/media.h"

void media_session_set(enum media_session_policy policy, bool recording)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "session set");
}

// AOSP 10's default music volume, index 5 of 15 (AudioService's boot defaults)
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
