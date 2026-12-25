/* SPDX-License-Identifier: MIT */
#ifndef ASSET_INPUT_STREAM_H
#define ASSET_INPUT_STREAM_H

#include <gio/gio.h>

struct Asset;

/* Never NULL. The stream owns the asset from here on and deletes it when it is closed or freed; the
 * caller may still ask for its length before it hands the stream on. */
GInputStream *asset_input_stream_new(struct Asset *asset);

#endif
