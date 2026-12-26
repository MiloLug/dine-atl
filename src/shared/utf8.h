/* SPDX-License-Identifier: MIT */
#ifndef SHARED_UTF8_H
#define SHARED_UTF8_H

#include <stdint.h>

#define UTF8_REPLACEMENT 0xFFFD
#define UTF8_MAX_BYTES   4

/* The code point at *in, which moves past it. A malformed sequence is one U+FFFD up to the first byte
 * that can't belong to it, so the terminator is never passed. */
uint32_t utf8_next(const unsigned char **in);
/* Writes c, up to UTF8_MAX_BYTES bytes without a terminator; the end of what it wrote. */
char *utf8_put(char *out, uint32_t c);

#endif
