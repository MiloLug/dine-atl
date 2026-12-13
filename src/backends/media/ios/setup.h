#ifndef MEDIA_IOS_SETUP_H
#define MEDIA_IOS_SETUP_H

#include <stdbool.h>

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
bool media_ios_voices_playing(void);
/* out.m's: starts the engine for a voice that plays or resumed; it runs while voices play. */
void media_ios_voices_started(void);
/* out.m's, on the session queue: the engine stops, streams go on the clock; the session activates
 * again, the engine starts for what plays. */
void media_ios_engine_stop(void);
void media_ios_reactivate(void);
/* session.m's, on the session queue: the category of the policy media_session_set gave, then the
 * activation. */
void media_ios_activate(void);
/* session.m's: the host's interruptions reach atl_upcall_media_interruption. */
void media_ios_observe_session(void);
/* session.m's, on the session queue: the engine waits, through an interruption and after an end
 * without should_resume until the next media_session_set. */
bool media_ios_engine_held(void);

#endif
