/* SPDX-License-Identifier: MIT */
#include <alsa/asoundlib.h>
#include <math.h>
#include <pthread.h>

#include "src/slots/media.h"

#define DEVICE "default"
#define ELEMENT "Master"

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static snd_mixer_t *mixer;
static snd_mixer_elem_t *master;
static bool opened;

// under lock: the device's Master element, opened once and kept: an open costs milliseconds
static snd_mixer_elem_t *open_master(void)
{
	if (opened) {
		if (master)
			snd_mixer_handle_events(mixer);
		return master;
	}
	opened = true;
	if (snd_mixer_open(&mixer, 0) < 0)
		return NULL;
	snd_mixer_selem_id_t *id;
	snd_mixer_selem_id_alloca(&id);
	snd_mixer_selem_id_set_name(id, ELEMENT);
	if (snd_mixer_attach(mixer, DEVICE) >= 0 && snd_mixer_selem_register(mixer, NULL, NULL) >= 0 && snd_mixer_load(mixer) >= 0)
		master = snd_mixer_find_selem(mixer, id);
	if (master && !snd_mixer_selem_has_playback_volume(master))
		master = NULL;
	if (!master) {
		snd_mixer_close(mixer);
		mixer = NULL;
	}
	return master;
}

// a device without a Master plays at full level
float media_volume_get(void)
{
	float level = 1;
	pthread_mutex_lock(&lock);
	snd_mixer_elem_t *elem = open_master();
	if (elem) {
		long min, max, value;
		int on = 1;
		if (snd_mixer_selem_get_playback_volume_range(elem, &min, &max) >= 0 && max > min &&
		    snd_mixer_selem_get_playback_volume(elem, SND_MIXER_SCHN_FRONT_LEFT, &value) >= 0)
			level = (float)(value - min) / (max - min);
		if (snd_mixer_selem_has_playback_switch(elem) &&
		    snd_mixer_selem_get_playback_switch(elem, SND_MIXER_SCHN_FRONT_LEFT, &on) >= 0 && !on)
			level = 0;
	}
	pthread_mutex_unlock(&lock);
	return level;
}

void media_volume_set(float level)
{
	pthread_mutex_lock(&lock);
	snd_mixer_elem_t *elem = open_master();
	if (elem) {
		long min, max;
		if (snd_mixer_selem_get_playback_volume_range(elem, &min, &max) >= 0)
			snd_mixer_selem_set_playback_volume_all(elem, min + lroundf(level * (max - min)));
		// a muted Master reads 0, whatever its level
		if (level > 0 && snd_mixer_selem_has_playback_switch(elem))
			snd_mixer_selem_set_playback_switch_all(elem, 1);
	}
	pthread_mutex_unlock(&lock);
}
