/* SPDX-License-Identifier: MIT */
#include "utf8.h"

char *utf8_put(char *out, uint32_t c)
{
	if (c < 0x80) {
		*out++ = c;
	} else if (c < 0x800) {
		*out++ = 0xC0 | c >> 6;
		*out++ = 0x80 | (c & 0x3F);
	} else if (c < 0x10000) {
		*out++ = 0xE0 | c >> 12;
		*out++ = 0x80 | (c >> 6 & 0x3F);
		*out++ = 0x80 | (c & 0x3F);
	} else {
		*out++ = 0xF0 | c >> 18;
		*out++ = 0x80 | (c >> 12 & 0x3F);
		*out++ = 0x80 | (c >> 6 & 0x3F);
		*out++ = 0x80 | (c & 0x3F);
	}
	return out;
}

uint32_t utf8_next(const unsigned char **in)
{
	unsigned char lead = *(*in)++;
	if (lead < 0x80)
		return lead;
	// the second byte's range leaves out overlong forms, surrogates and what is above U+10FFFF
	unsigned char low = 0x80, high = 0xBF;
	int more;
	uint32_t c;
	if (lead >= 0xC2 && lead <= 0xDF) {
		more = 1;
		c = lead & 0x1F;
	} else if (lead >= 0xE0 && lead <= 0xEF) {
		more = 2;
		c = lead & 0x0F;
		if (lead == 0xE0)
			low = 0xA0;
		else if (lead == 0xED)
			high = 0x9F;
	} else if (lead >= 0xF0 && lead <= 0xF4) {
		more = 3;
		c = lead & 0x07;
		if (lead == 0xF0)
			low = 0x90;
		else if (lead == 0xF4)
			high = 0x8F;
	} else {
		return UTF8_REPLACEMENT;
	}
	for (; more; more--) {
		if (**in < low || **in > high)
			return UTF8_REPLACEMENT;
		c = c << 6 | (*(*in)++ & 0x3F);
		low = 0x80;
		high = 0xBF;
	}
	return c;
}
