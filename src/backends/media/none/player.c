/* SPDX-License-Identifier: MIT */
#include <stdlib.h>

#include "src/backends/none_log.h"
#include "src/shared/upcall.h"
#include "src/slots/media.h"

// no source plays: the open's ERROR comes before it returns

struct media_player {
	char unused;
};

struct media_player *media_player_open(uint64_t token, const struct media_player_source *source)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "player open");
	struct media_player *player = malloc(sizeof(*player));
	if (!player)
		abort();
	atl_upcall_media_player(token, MEDIA_PLAYER_ERROR, MEDIA_PLAYER_ERROR_UNKNOWN, MEDIA_PLAYER_ERROR_UNSUPPORTED);
	return player;
}

void media_player_start(struct media_player *player)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "player start");
}

void media_player_pause(struct media_player *player)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "player pause");
}

void media_player_seek(struct media_player *player, int ms, enum media_player_seek_mode mode)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "player seek");
}

void media_player_loop(struct media_player *player, bool loop)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "player loop");
}

void media_player_gain(struct media_player *player, float left, float right)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "player gain");
}

bool media_player_speed(struct media_player *player, float speed)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "player speed");
	return false;
}

int media_player_position(struct media_player *player)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "player position");
	return 0;
}

void media_player_close(struct media_player *player)
{
	static atomic_bool logged;
	none_log_once(&logged, "media", "player close");
	free(player);
}
