#include <stdbool.h>
#include <stdio.h>

#include "none.h"

void device_none_log_once(atomic_bool *logged, const char *what)
{
	if (atomic_exchange(logged, true))
		return;
	printf("device: none %s\n", what);
	fflush(stdout); // in order with Log's lines, which liblog writes to stderr unbuffered
}
