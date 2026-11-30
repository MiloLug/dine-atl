#ifndef DEVICE_NONE_H
#define DEVICE_NONE_H

#include <stdatomic.h>

/* Prints "device: none <what>" the first time it is passed logged. */
void device_none_log_once(atomic_bool *logged, const char *what);

#endif
