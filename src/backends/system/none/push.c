/* SPDX-License-Identifier: MIT */
#include "src/backends/none_log.h"
#include "src/slots/system.h"

// no distributor: nothing comes back
bool system_push_available(void)
{
	static atomic_bool logged;
	none_log_once(&logged, "system", "push available");
	return false;
}

void system_push_export(const char *pkg)
{
	static atomic_bool logged;
	none_log_once(&logged, "system", "push export");
}

void system_push_register(const char *pkg, const char *token)
{
	static atomic_bool logged;
	none_log_once(&logged, "system", "push register");
}
