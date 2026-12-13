#ifndef SHARED_MEDIA_FOCUS_H
#define SHARED_MEDIA_FOCUS_H

#include <stdbool.h>

/* The host's interruptions on their way to ATLAudioFocus: events wait until a take, each posting a
 * delivery to every joined app's main loop. A began while interrupted and an end while not drop;
 * with no app joined only the change from the state taken last waits. No JNI; any thread. */

// an event's bits: began (else the end), the host lets Dine's sound come back, the gain
// (AudioManager.AUDIOFOCUS_GAIN_*) the host's entry holds
#define MEDIA_FOCUS_HOST_BEGAN 1
#define MEDIA_FOCUS_HOST_RESUME 2
#define MEDIA_FOCUS_HOST_GAIN_SHIFT 4
// AudioManager.AUDIOFOCUS_GAIN_TRANSIENT: an interruption's entry
#define MEDIA_FOCUS_HOST_GAIN 2

struct atl_app;

/* atl_upcall_media_interruption's, with the gain its entry holds (test hooks give others). */
void media_focus_host_event(bool began, bool should_resume, int gain);
void media_focus_join(struct atl_app *app);
/* The events since the last take, in order (free them), and their count in n. */
int *media_focus_take(int *n);
/* app ended: it joins no more and gets no deliveries. */
void media_focus_app_end(struct atl_app *app);

/* The JNI glue's (android_atl_ATLAudioFocus.c), on app's main thread: ATLAudioFocus takes the
 * events. */
void media_focus_deliver(struct atl_app *app);
/* atl_app_end's, on a thread of the VM: media_focus_app_end, then AudioTrack's playing list and
 * ATLAudioFocus's stack drop app. */
void media_java_app_end(struct atl_app *app);

#endif
