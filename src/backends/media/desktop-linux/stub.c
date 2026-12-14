#include <stddef.h>

#include "src/slots/media.h"

struct media_in *media_in_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	return NULL;
}

int media_in_read(struct media_in *in, void *data, int frames)
{
	return 0;
}

void media_in_wait(struct media_in *in, int max_ms)
{
}

void media_in_start(struct media_in *in)
{
}

void media_in_stop(struct media_in *in)
{
}

void media_in_close(struct media_in *in)
{
}

void media_session_set(enum media_session_policy policy, bool recording)
{
}

enum media_session_take media_session_try(enum media_session_policy policy, bool recording)
{
	return MEDIA_SESSION_KEPT;
}
