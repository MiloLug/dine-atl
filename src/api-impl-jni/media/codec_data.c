/* SPDX-License-Identifier: MIT */
#include <stdlib.h>
#include <string.h>

#include "codec_data.h"

void codec_data_append(struct codec_data *data, const void *bytes, size_t size)
{
	if (!size)
		return;
	data->bytes = realloc(data->bytes, data->size + size);
	memcpy(data->bytes + data->size, bytes, size);
	data->size += size;
}
