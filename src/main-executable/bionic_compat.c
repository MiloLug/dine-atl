/* SPDX-License-Identifier: MIT */
#include <link.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>

#if defined(__arm__) || defined(__aarch64__)
/* bionic's fixed thread slots 2 to 7, which apps' native code reads right after the thread pointer.
 * The host's C library puts the executable's thread-local data there, so this has to stay its only
 * thread-local variable. Initialized: zeroed ones come later in the block. Each thread starts with
 * this stack guard, which must not change under a running function. */
enum {
	FIRST_SLOT = 2, // the two before it are the host's own
	SLOT_STACK_GUARD = 5,
	LAST_SLOT = 7,
};

__attribute__((used)) static _Thread_local uintptr_t bionic_slots[LAST_SLOT - FIRST_SLOT + 1] = {
	[SLOT_STACK_GUARD - FIRST_SLOT] = (uintptr_t)0x5bd1e995a7c40f00,
};
_Static_assert(_Alignof(bionic_slots) <= FIRST_SLOT * sizeof(uintptr_t), "no gap after the host's slots");
#endif

extern struct r_debug *_r_debug_ptr; // the shim linker's

void init__r_debug(void);

// the host's linker leaves the record's address in the executable's own dynamic section
void init__r_debug(void)
{
	for (const ElfW(Dyn) *entry = _DYNAMIC; entry->d_tag != DT_NULL; entry++) {
		if (entry->d_tag == DT_DEBUG)
			_r_debug_ptr = (struct r_debug *)entry->d_un.d_ptr;
	}
	if (!_r_debug_ptr) {
		fprintf(stderr, "error: this process has no debugger record (DT_DEBUG)\n");
		exit(1);
	}
}
