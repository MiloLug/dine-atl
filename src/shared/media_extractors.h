/* SPDX-License-Identifier: MIT */
#ifndef SHARED_MEDIA_EXTRACTORS_H
#define SHARED_MEDIA_EXTRACTORS_H

struct atl_app;

/* atl_app_end's: closes the files app's MediaExtractors hold; after media_service_app_end. */
void media_extractors_app_end(struct atl_app *app);

#endif
