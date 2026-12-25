/* SPDX-License-Identifier: MIT */
/* desktop-linux's access: location and the microphone as the environment says, each by its own
 * variable; motion granted; a request's one upcall, of its kind. */

#include <stdio.h>
#include <stdlib.h>

#include "src/shared/upcall.h"
#include "src/slots/device.h"

static int failures;
static int upcalls[DEVICE_ACCESS_KINDS];

static void check(bool ok, const char *what)
{
	printf("%s: %s\n", ok ? "ok" : "FAIL", what);
	if (!ok)
		failures++;
}

void atl_upcall_device_access_changed(int kind)
{
	upcalls[kind]++;
}

int main(void)
{
	unsetenv("ATL_UGLY_ENABLE_LOCATION");
	unsetenv("ATL_UGLY_ENABLE_MICROPHONE");
	check(device_access_get(DEVICE_ACCESS_LOCATION) == DEVICE_ACCESS_DENIED
	          && device_access_get(DEVICE_ACCESS_MICROPHONE) == DEVICE_ACCESS_DENIED
	          && device_access_get(DEVICE_ACCESS_MOTION) == DEVICE_ACCESS_GRANTED,
	      "unset: location and the microphone denied, motion granted");
	setenv("ATL_UGLY_ENABLE_MICROPHONE", "1", 1);
	check(device_access_get(DEVICE_ACCESS_MICROPHONE) == DEVICE_ACCESS_GRANTED && device_access_get(DEVICE_ACCESS_LOCATION) == DEVICE_ACCESS_DENIED,
	      "ATL_UGLY_ENABLE_MICROPHONE grants the microphone only");
	unsetenv("ATL_UGLY_ENABLE_MICROPHONE");
	setenv("ATL_UGLY_ENABLE_LOCATION", "1", 1);
	check(device_access_get(DEVICE_ACCESS_LOCATION) == DEVICE_ACCESS_GRANTED && device_access_get(DEVICE_ACCESS_MICROPHONE) == DEVICE_ACCESS_DENIED,
	      "ATL_UGLY_ENABLE_LOCATION grants location only");
	device_access_request(DEVICE_ACCESS_MICROPHONE);
	check(upcalls[DEVICE_ACCESS_MICROPHONE] == 1 && upcalls[DEVICE_ACCESS_LOCATION] == 0, "a request's one upcall, of its kind");
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
