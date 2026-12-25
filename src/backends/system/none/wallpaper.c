/* SPDX-License-Identifier: MIT */
#include "src/backends/none_log.h"
#include "src/slots/system.h"

bool system_wallpaper_allowed(void)
{
	static atomic_bool logged;
	none_log_once(&logged, "system", "wallpaper allowed");
	return false;
}

void system_wallpaper_set_png(const void *png, size_t len)
{
	static atomic_bool logged;
	none_log_once(&logged, "system", "wallpaper set");
}
