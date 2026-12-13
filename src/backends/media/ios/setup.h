#ifndef MEDIA_IOS_SETUP_H
#define MEDIA_IOS_SETUP_H

#include <stdbool.h>

/* Every entry point calls it; the first call makes the session queue and activates the ambient
 * session (an inactive session's outputVolume and IO buffer go stale). */
void media_ios_set_up(void);

/* sound.m's voices: one source node an engine attaches, mixing every playing voice. */
#ifdef __OBJC__
@class AVAudioEngine;
void media_ios_attach_voices(AVAudioEngine *engine);
#endif
bool media_ios_voices_playing(void);
/* out.m's: starts the engine for a voice that plays or resumed; it runs while voices play. */
void media_ios_voices_started(void);

#endif
