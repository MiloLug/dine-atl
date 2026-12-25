/* SPDX-License-Identifier: MIT */
#include <stdbool.h>
#include <stdio.h>

#include "none_log.h"

void none_log_once(atomic_bool *logged, const char *slot, const char *what)
{
	if (atomic_exchange(logged, true))
		return;
	printf("%s: none %s\n", slot, what);
	fflush(stdout); // in order with Log's lines, which liblog writes to stderr unbuffered
}
