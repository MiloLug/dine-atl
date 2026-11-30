#include "src/slots/device.h"

#include "none.h"

void device_connectivity_get(struct device_network *out)
{
	static atomic_bool logged;
	device_none_log_once(&logged, "connectivity get");
	*out = (struct device_network){
		.connected = true,
		.validated = true,
		.transports = 1u << DEVICE_TRANSPORT_WIFI,
		.id = DEVICE_FIRST_NETWORK_ID,
	};
}
