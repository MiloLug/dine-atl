#include "src/slots/device.h"

#include "none.h"

#define TRANSPORT_WIFI 1 // NetworkCapabilities.TRANSPORT_WIFI
#define NET_ID 100       // AOSP 10 ConnectivityService's MIN_NET_ID, its first network's id

void device_connectivity_get(struct device_network *out)
{
	static atomic_bool logged;
	device_none_log_once(&logged, "connectivity get");
	*out = (struct device_network){
		.connected = true,
		.validated = true,
		.transports = 1u << TRANSPORT_WIFI,
		.id = NET_ID,
	};
}
