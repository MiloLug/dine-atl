#include <stddef.h>

#include "src/slots/device.h"

int device_sensors_list(const struct device_sensor **sensors)
{
	*sensors = NULL;
	return 0;
}

void device_sensors_start(int index, int period_us) {}

void device_sensors_stop(int index) {}
