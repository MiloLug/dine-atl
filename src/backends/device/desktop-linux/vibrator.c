#include "src/slots/device.h"

bool device_vibrator_present(void)
{
	return false;
}

bool device_vibrator_amplitude_control(void)
{
	return false;
}

void device_vibrator_on(int ms) {}

void device_vibrator_off(void) {}

void device_vibrator_set_amplitude(int amplitude) {}

int device_vibrator_perform(int effect, int strength)
{
	return -1;
}
