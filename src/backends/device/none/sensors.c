/* SPDX-License-Identifier: MIT */
#include <stddef.h>

#include "src/slots/device.h"

#include "src/backends/none_log.h"

int device_sensors_list(const struct device_sensor **sensors)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "sensors list");
	*sensors = NULL;
	return 0;
}

void device_sensors_start(int index, int period_us)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "sensors start");
}

void device_sensors_stop(int index)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "sensors stop");
}
