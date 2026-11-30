#include "src/slots/device.h"

#include "none.h"

bool device_vibrator_present(void)
{
	static atomic_bool logged;
	device_none_log_once(&logged, "vibrator present");
	return false;
}

bool device_vibrator_amplitude_control(void)
{
	static atomic_bool logged;
	device_none_log_once(&logged, "vibrator amplitude_control");
	return false;
}

void device_vibrator_on(int ms)
{
	static atomic_bool logged;
	device_none_log_once(&logged, "vibrator on");
}

void device_vibrator_off(void)
{
	static atomic_bool logged;
	device_none_log_once(&logged, "vibrator off");
}

void device_vibrator_set_amplitude(int amplitude)
{
	static atomic_bool logged;
	device_none_log_once(&logged, "vibrator set_amplitude");
}

int device_vibrator_perform(int effect, int strength)
{
	static atomic_bool logged;
	device_none_log_once(&logged, "vibrator perform");
	return -1;
}
