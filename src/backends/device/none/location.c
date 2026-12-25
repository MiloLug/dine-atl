/* SPDX-License-Identifier: MIT */
#include <stddef.h>

#include "src/slots/device.h"

#include "src/backends/none_log.h"

int device_location_providers(const struct device_location_provider **providers)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "location providers");
	*providers = NULL;
	return 0;
}

// Android's default with no location hardware: the switch on, no provider but passive
bool device_location_enabled(void)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "location enabled");
	return true;
}

void device_location_start(int index, int64_t interval_ms)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "location start");
}

void device_location_stop(int index)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "location stop");
}

bool device_location_last(int index, struct device_location_fix *out)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "location last");
	return false;
}
