/* SPDX-License-Identifier: MIT */
#ifndef SHARED_SPEECH_SERVICE_H
#define SHARED_SPEECH_SERVICE_H

#include <stdbool.h>
#include <stdint.h>

#include "src/slots/media.h"

/* Speech for android.speech.tts.TextToSpeech: each app has one queue, its clients' utterances in the
 * order they came, one worker thread and one speech of the media slot. A client is one
 * TextToSpeech. The worker makes every slot call, as one may block; the calls here never wait for
 * it, but for the app's end. The speech is open while the app has a client.
 *
 * Lock order: a speech_app's lock, then the loop's. No slot call is made under it. */

struct atl_app;
struct speech_client;

/* TextToSpeech.QUEUE_*: FLUSH drops the client's own utterances first, DESTROY the app's; any other value adds. */
enum speech_queue_mode {
	SPEECH_QUEUE_FLUSH = 0,
	SPEECH_QUEUE_ADD = 1,
	SPEECH_QUEUE_DESTROY = 2,
};

/* TextToSpeech.hostEvent's */
enum speech_event {
	SPEECH_STARTED = 0,
	SPEECH_DONE = 1,
	SPEECH_STOPPED = 2, // arg: whether it had started
	SPEECH_FAILED = 3,  // arg: a TextToSpeech.ERROR_*
};
#define SPEECH_ERROR_SYNTHESIS -3
#define SPEECH_ERROR_SERVICE   -4

/* A client whose events go to object, which the service owns from now on and gives back through
 * speech_object_free. NULL when the app ended; object stays the caller's then. */
struct speech_client *speech_service_open(struct atl_app *app, void *object);
/* TextToSpeech.shutdown: drops the client's utterances; it gets no more events. Frees it. */
void speech_service_close(struct speech_client *client);
/* Queues text, valid UTF-8, or duration_ms of silence. id NULL: its events aren't told. False: the app ended. */
bool speech_service_speak(struct speech_client *client, const char *text, enum speech_queue_mode mode, const char *id,
                          const struct media_speech_params *params);
bool speech_service_silence(struct speech_client *client, int64_t duration_ms, enum speech_queue_mode mode, const char *id);
bool speech_service_stop(struct speech_client *client);
/* Whether the app has something said or queued. */
bool speech_service_speaking(struct speech_client *client);
/* The voices of the last open, a copy speech_service_free_voices frees. */
int speech_service_voices(struct speech_client *client, struct media_speech_voice **voices);
void speech_service_free_voices(struct media_speech_voice *voices, int n);
/* The app's clients close, as by speech_service_close, but stay valid; its speech closes. On a
 * thread of the VM. Waits up to SPEECH_END_MS for the close; a host that doesn't answer keeps it later. */
#define SPEECH_END_MS 500
void speech_service_app_end(struct atl_app *app);

/* Given by app.c: where the service keeps the app's part. */
struct speech_app;
struct speech_app **atl_app_speech(struct atl_app *app);

/* Given by TextToSpeech's natives. free runs on the thread that closes or ends, dup under the
 * service's lock on the app's main thread; the others there, without it, and take the dup's object. */
void speech_object_free(void *object);
void *speech_object_dup(void *object);
void speech_object_init(void *object, bool ok);
void speech_object_event(void *object, enum speech_event event, const char *id, int arg);

#endif
