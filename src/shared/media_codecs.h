/* SPDX-License-Identifier: MIT */
#ifndef SHARED_MEDIA_CODECS_H
#define SHARED_MEDIA_CODECS_H

struct atl_app;

/* atl_app_end's: closes the decoders app's ATLMediaCodecs hold; after media_service_app_end. */
void media_codecs_app_end(struct atl_app *app);

#endif
