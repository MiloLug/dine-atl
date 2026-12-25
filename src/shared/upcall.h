/* SPDX-License-Identifier: MIT */
#ifndef SHARED_UPCALL_H
#define SHARED_UPCALL_H

/* What backends call in shared code: upcalls into Java and app state. Backends see no JNI. */

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

struct atl_app;
struct atl_ref;
struct loop_main;
struct ui_window;
struct ui_display;
struct gfx_canvas;
struct device_location_fix;

/* Another weak reference to the same object; atl_ref_free drops one. */
struct atl_ref *atl_ref_dup(struct atl_ref *ref);
void atl_ref_free(struct atl_ref *ref);

/* A window's size and density, as a host asks for it. */
struct atl_window_config {
	int width, height; // px
	int density_dpi;
	int night; // Configuration.UI_MODE_NIGHT_* value, or UI_DISPLAY_UNKNOWN
};
/* The screen the host gave the VM; an app's window has its own size (atl_app_window_size). */
const struct atl_window_config *atl_screen_get(void);
/* The app's window size in px, as last dispatched to the app (insets.c); any thread. One window per
 * app until a window per task (:=multi-app::MA6=:). */
void atl_app_window_size(struct atl_app *app, int *width, int *height);

void atl_upcall_looper_loop(void);
#ifdef ATL_TEST_HOOKS
/* On an app's main thread: the message its Java queue would run next is due. Read without the
 * queue's lock: other threads may add to it meanwhile. */
bool atl_upcall_looper_message_due(void);
/* The same, or a due message that a sync barrier holds back. */
bool atl_upcall_looper_message_waits(void);
#endif
/* Applies the known fields to Context.sys_config and each loaded app's configuration; gtk's
 * portal sends night per app (atl_nav_set_night). */
void atl_upcall_display_changed(const struct ui_display *display);

/* View.measure; an exception is printed and cleared. */
void atl_upcall_view_measure(struct atl_ref *view, int width_spec, int height_spec);
int atl_upcall_view_get_measured(struct atl_ref *view, bool vertical);
int atl_upcall_view_get_suggested_min(struct atl_ref *view, bool vertical);
/* The specs of the view's last measure. */
void atl_upcall_view_get_old_specs(struct atl_ref *view, int *width_spec, int *height_spec);
/* View.layoutInternal: the view's own onLayout at width x height, which lays out its children. */
void atl_upcall_view_layout(struct atl_ref *view, int width, int height);
/* View.atlDraw: the view's draw() into canvas, which only that call uses; an exception is printed
 * and cleared. */
void atl_upcall_view_draw(struct atl_ref *view, struct gfx_canvas *canvas);
/* View.computeScroll; an exception ends the app. */
void atl_upcall_view_compute_scroll(struct atl_ref *view);
/* The app ended: its window closed or its instrumentation finished. On a thread of the VM. */
void atl_app_end(struct atl_app *app);
/* The app's main loop, NULL before its start. Any thread. */
struct loop_main *atl_app_loop(struct atl_app *app);
/* The ui backend's state for the app, NULL until the backend sets it. */
void *atl_app_ui(struct atl_app *app);
void atl_app_set_ui(struct atl_app *app, void *ui);
/* The window of the app the calling thread belongs to, NULL on a thread of no app: for the views an
 * app makes. */
struct ui_window *atl_thread_app_window(void);
struct ui_window *atl_app_window(struct atl_app *app);
/* The app's window got its first layout: the activities regain focus. */
void atl_upcall_window_ready(struct atl_app *app);
/* A dialog's button (DialogInterface.BUTTON_*), item index or UI_DIALOG_CANCEL. Returns whether the
 * dialog is still drawn afterwards; false after an exception, which is printed and cleared. */
bool atl_upcall_dialog_result(struct atl_ref *dialog, int which);
/* The toolkit's own activation of a control (iOS accessibility): View.performClick, as AOSP's
 * ACTION_CLICK, only for a clickable view. */
void atl_upcall_click(struct atl_ref *view);
/* ViewTreeObserver.dispatchOnGlobalLayout and dispatchOnPreDraw (ui_window_observe); the latter
 * returns whether a listener cancelled the frame. */
void atl_upcall_global_layout(struct atl_ref *observer);
bool atl_upcall_pre_draw(struct atl_ref *observer);
/* Asks the app's Choreographer for its next frame, on the app's main thread: ui_window_frame(window)
 * then runs there. Only an app's own window asks (views bind to atl_thread_app_window(); a dialog's
 * window, ui_dialog_free's, never traverses) and it lives as long as the app, so the pointer stays
 * valid until the frame comes. */
void atl_upcall_frame_request(struct ui_window *window);

/* The device slot's (src/slots/device.h). Any thread; shared code copies what it keeps. */
/* A sensor's event: its index in device_sensors_list, the time on atl_elapsed_ns's clock, its
 * SensorManager.SENSOR_STATUS_* accuracy, the values in Android's units and axes. */
void atl_upcall_sensor_event(int index, int64_t timestamp_ns, int accuracy, const float *values, int n);
/* The default network changed: shared code reads device_connectivity_get again. */
void atl_upcall_network_changed(void);
/* A device_access_request of kind (a device_access_kind) ended: shared code reads
 * device_access_get again. */
void atl_upcall_device_access_changed(int kind);
/* A fix of the provider at index in device_location_providers. */
void atl_upcall_location_fix(int index, const struct device_location_fix *fix);
/* The host's location switch or Dine's location access changed: shared code reads
 * device_location_enabled and device_access_get again. */
void atl_upcall_location_changed(void);
/* The time on SystemClock.elapsedRealtimeNanos's clock. */
int64_t atl_elapsed_ns(void);

/* The system slot's (src/slots/system.h). Any thread. */
/* The host clipboard changed: shared code reads system_clipboard_count again. */
void atl_upcall_clipboard_changed(void);
/* The distributor gave pkg's registration token an endpoint, or brought it a message; the
 * arguments are valid for the call. The app that exported pkg gets it on its main thread. */
void atl_upcall_push_endpoint(const char *pkg, const char *token, const char *endpoint);
void atl_upcall_push_message(const char *pkg, const char *token, const void *message, size_t len);

/* The media slot's (src/slots/media.h). Any thread. */
/* media_sound_load's decode for token ended: ok, or the file didn't decode. */
void atl_upcall_media_sound_loaded(uint64_t token, bool ok);
/* The host interrupted Dine's sound (began), or the interruption ended; should_resume: the host
 * lets Dine's sound come back. */
void atl_upcall_media_interruption(bool began, bool should_resume);
/* What became of an utterance of media_speech_say, on the speech media_speech_open got owner for:
 * STARTED at most once, then DONE or FAILED once. Every backend calls it with no lock of its own held. */
enum media_speech_event {
	MEDIA_SPEECH_STARTED,
	MEDIA_SPEECH_DONE,
	MEDIA_SPEECH_FAILED,
};
void atl_upcall_media_speech(void *owner, uint64_t utterance, enum media_speech_event event);
/* What became of the player opened with token. Every backend may call it with its own locks held:
 * it only records the event. */
enum media_player_event {
	// a: the duration in ms, -1 when it has none (a live stream: no seek then); b: 1 when the source plays
	// at speed 1 only, which a speed set before then falls back to
	MEDIA_PLAYER_PREPARED,
	MEDIA_PLAYER_SEEKED,    // media_player_seek's
	MEDIA_PLAYER_COMPLETED, // it played its end and holds there
	MEDIA_PLAYER_BUFFERED,  // a: the percent of the source at hand
	MEDIA_PLAYER_ERROR,     // a, b: enum media_player_error values; it plays no more, no event follows
};
void atl_upcall_media_player(uint64_t token, enum media_player_event event, int a, int b);
#ifdef ATL_TEST_HOOKS
/* Frames an output device's render pass took from the streams, apart from frames a clock credits.
 * One atomic add: render threads call it. */
void atl_upcall_media_rendered(uint64_t frames);
#endif

/* The shell slot's (src/slots/shell.h). Any thread. */
struct shell_picked {
	const char *path;
	uint64_t token; // for shell_release; 0: nothing to give back
};
/* shell_pick's answer for request: the n files picked (valid for the call), none when cancelled.
 * Shared code releases every token, also of an answer nobody waits for any more. */
void atl_upcall_shell_picked(uint64_t request, const struct shell_picked *files, int n);

#endif
