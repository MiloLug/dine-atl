/* SPDX-License-Identifier: MIT */
#include "src/slots/device.h"

#include "src/backends/none_log.h"

bool device_vibrator_present(void)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "vibrator present");
	return false;
}

bool device_vibrator_amplitude_control(void)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "vibrator amplitude_control");
	return false;
}

void device_vibrator_on(int ms)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "vibrator on");
}

void device_vibrator_off(void)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "vibrator off");
}

void device_vibrator_set_amplitude(int amplitude)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "vibrator set_amplitude");
}

int device_vibrator_perform(int effect, int strength)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "vibrator perform");
	return -1;
}
