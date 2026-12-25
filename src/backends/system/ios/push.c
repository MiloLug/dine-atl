/* SPDX-License-Identifier: MIT */
#include <stdatomic.h>
#include <stdio.h>

#include "src/slots/system.h"

// iOS has no UnifiedPush distributor, and APNs needs a paid developer account
static void log_once(void)
{
	static atomic_bool logged;
	if (!atomic_exchange(&logged, true)) {
		printf("system: ios push: no distributor\n");
		fflush(stdout);
	}
}

bool system_push_available(void)
{
	log_once();
	return false;
}

void system_push_export(const char *pkg)
{
	log_once();
}

void system_push_register(const char *pkg, const char *token)
{
	log_once();
}
