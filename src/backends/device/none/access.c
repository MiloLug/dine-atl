/* SPDX-License-Identifier: MIT */
#include "src/shared/upcall.h"
#include "src/slots/device.h"

#include "src/backends/none_log.h"

// no host gate: Android grants these permissions whether or not the hardware exists
enum device_access device_access_get(enum device_access_kind kind)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "access get");
	return DEVICE_ACCESS_GRANTED;
}

void device_access_request(enum device_access_kind kind)
{
	static atomic_bool logged;
	none_log_once(&logged, "device", "access request");
	atl_upcall_device_access_changed(kind);
}
