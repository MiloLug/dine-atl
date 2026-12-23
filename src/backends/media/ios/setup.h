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
/* out.m's: starts the engine for a voice that plays or resumed; it runs while voices play. */
void media_ios_voices_started(void);
/* out.m's, the render threads': a node's pass ramps to silence while the engine is about to stop and
 * back up once it runs again; gain is the node's own, 1 at first. */
void media_ios_fade(float *gain, float *left, float *right, unsigned frames, int rate);
/* out.m's, on the session queue: the engines and speech stop, streams go on the clock; the session activates
 * again, the engines start for what plays and what captures, speech goes on. */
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
/* session.m's, on the session queue: the category of the policy a set or a try gave, then the
 * activation. */
void media_ios_activate(void);
/* session.m's: the host's interruptions reach atl_upcall_media_interruption. */
void media_ios_observe_session(void);
/* session.m's, on the session queue: the engine waits, through an interruption, after an end
 * without should_resume until the next set or try, and while Dine is in the background. */
bool media_ios_engine_held(void);

#endif
