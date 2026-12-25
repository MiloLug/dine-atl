/* SPDX-License-Identifier: MIT */
#include <stdatomic.h>
#include <stdio.h>

#include "src/slots/system.h"

// iOS has no API for an app to set the wallpaper
bool system_wallpaper_allowed(void)
{
	return false;
}

void system_wallpaper_set_png(const void *png, size_t len)
{
	static atomic_bool logged;
	if (!atomic_exchange(&logged, true)) {
		printf("system: ios wallpaper set: iOS lets no app set the wallpaper\n");
		fflush(stdout);
	}
}
