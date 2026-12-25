/* SPDX-License-Identifier: MIT */
#ifndef SHARED_MEASURE_SPEC_H
#define SHARED_MEASURE_SPEC_H

#include <limits.h>

// View.MeasureSpec as Java's int: the mode in the top two bits, the size in px below
#define MEASURE_SPEC_UNSPECIFIED 0
#define MEASURE_SPEC_EXACTLY     0x40000000
#define MEASURE_SPEC_AT_MOST     INT_MIN
#define MEASURE_SPEC_MASK        (MEASURE_SPEC_AT_MOST | MEASURE_SPEC_EXACTLY)

#endif
