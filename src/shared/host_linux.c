/* SPDX-License-Identifier: MIT */
#include <inttypes.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>
#include <unistd.h>

#include "host_linux.h"

#define MAIN_STACK_SIZE (8 * 1024 * 1024)

void init__r_debug(void); // src/main-executable/bionic_compat.c

// the end of the main thread's stack; 0: unknown
static uintptr_t stack_top(void)
{
	FILE *maps = fopen("/proc/self/maps", "re");
	if (!maps)
		return 0;
	char line[512];
	uintptr_t top = 0;
	while (!top && fgets(line, sizeof(line), maps)) {
		uintptr_t start, end;
		if (strstr(line, "[stack]") && sscanf(line, "%" SCNxPTR "-%" SCNxPTR, &start, &end) == 2)
			top = end;
	}
	fclose(maps);
	return top;
}

/* The kernel grows the stack down to a touched address below it. The stack pointer goes there first:
 * some kernels and valgrind refuse an access far below it. */
static void __attribute__((noinline)) touch_down_to(uintptr_t lowest)
{
	uintptr_t here = (uintptr_t)__builtin_frame_address(0);
	if (here <= lowest)
		return;
	volatile char *room = __builtin_alloca(here - lowest);
	room[0] = 0;
}

/* glibc reports the main thread's stack by the soft limit, musl by the part that is mapped: both are
 * set to Android's size. */
static void set_up_main_stack(void)
{
	struct rlimit limit;
	if (getrlimit(RLIMIT_STACK, &limit))
		return;
	limit.rlim_cur = MAIN_STACK_SIZE;
	if (limit.rlim_max != RLIM_INFINITY && limit.rlim_max < MAIN_STACK_SIZE)
		limit.rlim_cur = limit.rlim_max;
	if (setrlimit(RLIMIT_STACK, &limit)) {
		perror("warning: can't set the main thread's stack size");
		return;
	}
	uintptr_t top = stack_top();
	if (top)
		touch_down_to(top - limit.rlim_cur + 2 * sysconf(_SC_PAGESIZE));
}

void atl_linux_host_init(void)
{
	set_up_main_stack();
	init__r_debug();
	setenv("LC_ALL", "C.UTF-8", 1);
}
