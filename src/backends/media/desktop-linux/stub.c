/* SPDX-License-Identifier: MIT */
#include "src/slots/media.h"

void media_session_set(enum media_session_policy policy, bool recording)
{
}

enum media_session_take media_session_try(enum media_session_policy policy, bool recording)
{
	return MEDIA_SESSION_KEPT;
}
