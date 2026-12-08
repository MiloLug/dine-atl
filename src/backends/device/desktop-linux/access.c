#include <stdlib.h>

#include "src/shared/upcall.h"
#include "src/slots/device.h"

// the desktop asks nobody: the environment is the person's answer for location, motion has no gate
enum device_access device_access_get(enum device_access_kind kind)
{
	if (kind == DEVICE_ACCESS_LOCATION)
		return getenv("ATL_UGLY_ENABLE_LOCATION") ? DEVICE_ACCESS_GRANTED : DEVICE_ACCESS_DENIED;
	return DEVICE_ACCESS_GRANTED;
}

void device_access_request(enum device_access_kind kind)
{
	atl_upcall_device_access_changed(kind);
}
