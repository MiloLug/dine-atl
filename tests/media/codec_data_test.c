/* SPDX-License-Identifier: MIT */
/* The join of a video's csd-0 and csd-1, each source in a block of its exact size, so that
 * AddressSanitizer sees a read or write past one. */

#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "src/api-impl-jni/media/codec_data.h"

static int failures;

static uint8_t *block(size_t size, int value)
{
	uint8_t *bytes = size ? malloc(size) : NULL;
	if (bytes)
		memset(bytes, value, size);
	return bytes;
}

static void joins(size_t first_size, size_t second_size)
{
	uint8_t *first = block(first_size, 1), *second = block(second_size, 2);
	struct codec_data joined = {0};
	codec_data_append(&joined, first, first_size);
	codec_data_append(&joined, second, second_size);
	bool ok = joined.size == first_size + second_size;
	for (size_t i = 0; ok && i < joined.size; i++)
		ok = joined.bytes[i] == (i < first_size ? 1 : 2);
	if (!ok) {
		failures++;
		fprintf(stderr, "FAIL: %zu and %zu bytes\n", first_size, second_size);
	}
	free(first);
	free(second);
	free(joined.bytes);
}

int main(void)
{
	joins(100, 10);
	joins(10, 100);
	joins(100, 0);
	joins(0, 10);
	joins(0, 0);
	return failures != 0;
}
