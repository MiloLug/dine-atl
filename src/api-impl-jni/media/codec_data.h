/* SPDX-License-Identifier: MIT */
#ifndef CODEC_DATA_H
#define CODEC_DATA_H

#include <stddef.h>
#include <stdint.h>

// zeroed: empty; bytes are for free()
struct codec_data {
	uint8_t *bytes;
	size_t size;
};

void codec_data_append(struct codec_data *data, const void *bytes, size_t size);

#endif
