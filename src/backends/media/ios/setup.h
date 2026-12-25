/* SPDX-License-Identifier: MIT */
#ifndef MEDIA_IOS_SETUP_H
#define MEDIA_IOS_SETUP_H

#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <sys/types.h>

/* Every entry point calls it; the first call makes the session queue and activates the session
 * (an inactive session's outputVolume and IO buffer go stale). */
void media_ios_set_up(void);

/* sound.m's voices: one source node an engine attaches, mixing every playing voice. */
#ifdef __OBJC__
@class AVAudioEngine;
void media_ios_attach_voices(AVAudioEngine *engine);
/* out.m's: the session queue, where the engine and the session change. */
dispatch_queue_t media_ios_queue(void);
#endif
/* out.m's: starts the engine for a voice that plays or resumed; it runs while voices play. */
void media_ios_voices_started(void);
/* out.m's, the render threads': a node's pass ramps to silence while the engine is about to stop and
 * back up once it runs again; gain is the node's own, 1 at first. */
void media_ios_fade(float *gain, float *left, float *right, unsigned frames, int rate);
/* out.m's, on the session queue: the engines, speech and the players stop, streams go on the clock; the session
 * activates again, the engines start for what plays and what captures, speech and the players go on. */
void media_ios_engine_stop(void);
void media_ios_reactivate(void);
/* in.m's, on the session queue: the capture engine stops; it starts again for the capturing
 * streams once the session records. */
void media_ios_capture_stop(void);
void media_ios_capture_restart(void);
/* speech.m's, on the session queue: what is said is cut off for an interruption or a change of the
 * session; it is said again from its start once the session is active. */
void media_ios_speech_hold(void);
void media_ios_speech_resume(void);
/* player.m's, on the session queue: every player that plays keeps its place, also through one its app
 * starts meanwhile; it plays on unless media_ios_engine_held. */
void media_ios_players_hold(void);
void media_ios_players_resume(void);
/* sound.m's: the AudioFileTypeID that a file's first bytes tell, 0: none known; start, unless NULL: where
 * they are, behind the ID3 tags that MP3, AAC and FLAC files may begin with. */
uint32_t media_ios_file_type(int fd, off_t *start);
#ifdef __OBJC__
/* sound.m's: the same as AVURLAssetOverrideMIMETypeKey wants it, nil: none known. */
@class NSString;
NSString *media_ios_mime(uint32_t type);
/* extractor.m's: the file it reads, until its close. */
@class AVURLAsset;
struct media_extractor;
AVURLAsset *media_ios_asset(const struct media_extractor *extractor);
#endif
/* codec.m's: puts a layout's channel descriptions into AudioFormat's order. */
struct AudioChannelLayout;
void media_ios_order_channels(struct AudioChannelLayout *layout);
/* vorbis.c's: a player of an Ogg Vorbis file, which AVPlayer can't play. The calls mean what the slot's
 * media_player_* do and upcall as they do; held: it keeps its place, whatever its app starts. The open
 * takes file over. */
struct media_ios_vorbis;
struct media_ios_vorbis *media_ios_vorbis_open(uint64_t token, FILE *file, bool held);
void media_ios_vorbis_start(struct media_ios_vorbis *vorbis);
void media_ios_vorbis_pause(struct media_ios_vorbis *vorbis);
void media_ios_vorbis_hold(struct media_ios_vorbis *vorbis, bool held);
void media_ios_vorbis_seek(struct media_ios_vorbis *vorbis, int ms);
void media_ios_vorbis_loop(struct media_ios_vorbis *vorbis, bool loop);
void media_ios_vorbis_gain(struct media_ios_vorbis *vorbis, float left, float right);
int media_ios_vorbis_position(struct media_ios_vorbis *vorbis);
void media_ios_vorbis_close(struct media_ios_vorbis *vorbis);
/* session.m's, on the session queue: the category of the policy a set or a try gave, then the
 * activation. */
void media_ios_activate(void);
/* session.m's: the host's interruptions reach atl_upcall_media_interruption. */
void media_ios_observe_session(void);
/* session.m's, on the session queue: the engine waits, through an interruption, after an end
 * without should_resume until the next set or try, and while Dine is in the background. */
bool media_ios_engine_held(void);

#endif
