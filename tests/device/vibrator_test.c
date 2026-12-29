/* SPDX-License-Identifier: MIT */
/* The vibrator service on a fake device vibrator, as AOSP's VibratorService: one-shots and
 * waveforms timed as VibrateThread plays them, an on longer than the slot takes as pieces, the
 * last vibration winning but for VibratorService.vibrate's two rules, prebaked effects and their
 * fallbacks, cancel by token, app end. Times are checked as lower bounds only. */

#include <pthread.h>
#include <stdarg.h>
#include <stdio.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "src/shared/vibrator_service.h"
#include "src/slots/device.h"
#include "tests/shared/services_over.h"

#define D VIBRATOR_SERVICE_DEFAULT_AMPLITUDE

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static int64_t now_ms(void)
{
	struct timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct {
	char line[32];
	int64_t ms;
} calls[256];
static int n_calls;
static bool amplitude_control = true;
static int on_takes_ms; // as Core Haptics' first on, which starts its engine
static int perform_takes_ms;

static void record(const char *format, ...)
{
	pthread_mutex_lock(&lock);
	if (n_calls < (int)(sizeof(calls) / sizeof(*calls))) {
		va_list args;
		va_start(args, format);
		vsnprintf(calls[n_calls].line, sizeof(calls[n_calls].line), format, args);
		va_end(args);
		calls[n_calls++].ms = now_ms();
	}
	pthread_mutex_unlock(&lock);
}

bool device_vibrator_present(void)
{
	return true;
}

bool device_vibrator_amplitude_control(void)
{
	return amplitude_control;
}

void device_vibrator_on(int ms)
{
	record("on %d", ms);
	usleep(on_takes_ms * 1000);
}

void device_vibrator_off(void)
{
	record("off");
}

void device_vibrator_set_amplitude(int amplitude)
{
	record("amplitude %d", amplitude);
}

int device_vibrator_perform(int effect, int strength)
{
	record("perform %d %d", effect, strength);
	usleep(perform_takes_ms * 1000);
	return effect == DEVICE_EFFECT_TICK ? 30 : -1;
}

static int count(void)
{
	pthread_mutex_lock(&lock);
	int n = n_calls;
	pthread_mutex_unlock(&lock);
	return n;
}

static void reset(void)
{
	pthread_mutex_lock(&lock);
	n_calls = 0;
	pthread_mutex_unlock(&lock);
}

// waits up to 3 s for n calls in all, and 20 ms more for any after them: all of them are want
static void calls_are(int n, const char *want, const char *what)
{
	int64_t until = now_ms() + 3000;
	while (count() < n && now_ms() < until)
		usleep(1000);
	usleep(20 * 1000);
	char got[sizeof(calls) + 256] = "";
	pthread_mutex_lock(&lock);
	for (int i = 0; i < n_calls; i++)
		snprintf(got + strlen(got), sizeof(got) - strlen(got), "%s%s", i ? " " : "", calls[i].line);
	pthread_mutex_unlock(&lock);
	if (strcmp(got, want)) {
		failures++;
		printf("FAIL: %s: got \"%s\", wanted \"%s\"\n", what, got, want);
	}
}

// call i came at least ms after call from
static void after_call(int from, int i, int64_t ms, const char *what)
{
	pthread_mutex_lock(&lock);
	bool ok = i < n_calls && calls[i].ms - calls[from].ms >= ms;
	pthread_mutex_unlock(&lock);
	check(ok, what);
}

static void late(int i, int64_t ms, const char *what)
{
	after_call(0, i, ms, what);
}

static void quiet(int ms, const char *what)
{
	int before = count();
	usleep(ms * 1000);
	check(count() == before, what);
}

static struct vibration one_shot(int64_t *ms, int *amplitude, bool scaled)
{
	return (struct vibration){.timings = ms, .amplitudes = amplitude, .n = 1, .repeat = -1, .one_shot = true,
	                          .scaled = scaled, .default_amplitude = 255};
}

static struct vibration waveform(int64_t *timings, int *amplitudes, int n, int repeat)
{
	return (struct vibration){.timings = timings, .amplitudes = amplitudes, .n = n, .repeat = repeat, .default_amplitude = 255};
}

// effect, then fallback unless -1
static struct vibration effect_of(int effect, int fallback, int strength)
{
	return (struct vibration){.effects = {effect, fallback}, .n_effects = fallback == -1 ? 1 : 2, .strength = strength};
}

static void vibrate(struct atl_app *owner, int64_t token, struct vibration vibration)
{
	vibrator_service_vibrate(owner, token, &vibration);
}

static struct atl_app *app_a = (struct atl_app *)&failures, *app_b = (struct atl_app *)&n_calls,
                      *app_c = (struct atl_app *)&lock;

static void timing(void)
{
	// DEVICE_VIBRATOR_ON_MAX_MS is 1000 here
	vibrate(app_a, 1, one_shot((int64_t[]){1100}, (int[]){D}, false));
	calls_are(6, "off on 1000 amplitude 255 on 100 amplitude 255 off", "a one-shot longer than the slot takes, in pieces");
	late(3, 1000, "the second piece after the first");
	late(5, 1100, "the one-shot's end");
	reset();

	vibrate(app_a, 1, waveform((int64_t[]){0, 30, 30, 30}, (int[]){0, 200, 0, 100}, 4, -1));
	calls_are(6, "off on 30 amplitude 200 on 30 amplitude 100 off", "a waveform's on segments");
	late(3, 60, "the second on after the off segment");
	late(5, 90, "the waveform's end");
	reset();

	vibrate(app_a, 1, waveform((int64_t[]){0, 30, 30}, (int[]){0, 100, 200}, 3, -1));
	calls_are(5, "off on 60 amplitude 100 amplitude 200 off", "two on segments: one on for both, the amplitude changed between");
	late(3, 30, "the second segment's amplitude");
	late(4, 60, "the end");
	reset();

	on_takes_ms = 100;
	vibrate(app_a, 1, one_shot((int64_t[]){50}, (int[]){D}, false));
	calls_are(4, "off on 50 amplitude 255 off", "a one-shot whose on takes long");
	after_call(1, 3, 150, "a one-shot's length counts from its on's return");
	reset();
	vibrate(app_a, 1, waveform((int64_t[]){0, 50}, (int[]){0, 200}, 2, -1));
	calls_are(4, "off on 50 amplitude 200 off", "a waveform whose on takes long");
	after_call(1, 3, 150, "a segment's length counts from its on's return");
	reset();
	vibrate(app_a, 1, one_shot((int64_t[]){1100}, (int[]){D}, false));
	calls_are(6, "off on 1000 amplitude 255 on 100 amplitude 255 off", "pieces whose on takes long");
	after_call(1, 3, 1100, "the next piece counts from the last one's return");
	on_takes_ms = 0;
	reset();

	amplitude_control = false;
	vibrate(app_a, 1, one_shot((int64_t[]){20}, (int[]){100}, false));
	calls_are(3, "off on 20 off", "no amplitude without amplitude control");
	amplitude_control = true;
	reset();

	vibrate(app_a, 1, waveform((int64_t[]){0, 15, 15}, (int[]){0, 255, 0}, 3, 1));
	usleep(100 * 1000);
	vibrator_service_cancel(1);
	int n = count();
	check(n >= 7, "a repeating waveform repeats");
	pthread_mutex_lock(&lock);
	check(n > 0 && !strcmp(calls[n - 1].line, "off"), "a cancel stops it");
	pthread_mutex_unlock(&lock);
	quiet(60, "nothing after the cancel");
	reset();

	// the part it repeats lasts nothing: AOSP's thread spins until a cancel
	vibrate(app_a, 1, waveform((int64_t[]){20, 0}, (int[]){0, 255}, 2, 1));
	vibrate(app_a, 1, one_shot((int64_t[]){20}, (int[]){D}, false));
	quiet(60, "it repeats nothing, and a one-shot waits");
	vibrator_service_cancel(1);
	calls_are(2, "off off", "a cancel stops it");
	reset();
}

static void rules(void)
{
	vibrate(app_a, 1, waveform((int64_t[]){0, 900}, (int[]){0, 255}, 2, -1));
	vibrate(app_b, 2, one_shot((int64_t[]){20}, (int[]){D}, false));
	calls_are(7, "off on 900 amplitude 255 off on 20 amplitude 255 off", "the last vibration wins");
	reset();

	vibrate(app_a, 1, one_shot((int64_t[]){900}, (int[]){100}, false));
	vibrate(app_a, 1, one_shot((int64_t[]){50}, (int[]){100}, false));
	vibrator_service_cancel(1);
	calls_are(4, "off on 900 amplitude 100 off", "a shorter one-shot of the same amplitude waits");
	reset();
	vibrate(app_a, 1, one_shot((int64_t[]){900}, (int[]){100}, false));
	vibrate(app_a, 1, one_shot((int64_t[]){50}, (int[]){120}, false));
	calls_are(7, "off on 900 amplitude 100 off on 50 amplitude 120 off", "a one-shot of another amplitude replaces it");
	reset();
	vibrate(app_a, 1, one_shot((int64_t[]){50}, (int[]){100}, false));
	vibrate(app_a, 1, one_shot((int64_t[]){60}, (int[]){100}, false));
	calls_are(7, "off on 50 amplitude 100 off on 60 amplitude 100 off", "a longer one-shot of the same amplitude replaces it");
	reset();

	vibrate(app_a, 1, one_shot((int64_t[]){900}, (int[]){D}, false));
	vibrate(app_a, 1, one_shot((int64_t[]){50}, (int[]){D}, false));
	vibrator_service_cancel(1);
	calls_are(4, "off on 900 amplitude 255 off", "default amplitudes, unscaled, are the same");
	reset();
	vibrate(app_a, 1, one_shot((int64_t[]){900}, (int[]){D}, true));
	vibrate(app_a, 1, one_shot((int64_t[]){50}, (int[]){D}, true));
	calls_are(7, "off on 900 amplitude 255 off on 50 amplitude 255 off",
	          "a scaled one-shot plays its default resolved, which the next one's default isn't");
	reset();

	vibrate(app_a, 1, waveform((int64_t[]){0, 15, 15}, (int[]){0, 255, 0}, 3, 1));
	vibrate(app_a, 1, one_shot((int64_t[]){20}, (int[]){D}, false));
	vibrate(app_a, 1, effect_of(DEVICE_EFFECT_TICK, -1, DEVICE_EFFECT_STRENGTH_MEDIUM));
	vibrate(app_a, 1, waveform((int64_t[]){0, 50}, (int[]){0, 255}, 2, -1));
	vibrate(app_a, 1, waveform((int64_t[]){0, 20, 20}, (int[]){0, 100, 0}, 3, 1));
	vibrator_service_cancel(1);
	int n = count();
	bool none_else = true, replaced = false;
	pthread_mutex_lock(&lock);
	for (int i = 0; i < n; i++) {
		none_else = none_else && strncmp(calls[i].line, "perform", 7) && strcmp(calls[i].line, "on 50");
		replaced = replaced || !strcmp(calls[i].line, "amplitude 100");
	}
	pthread_mutex_unlock(&lock);
	check(none_else, "while a waveform repeats, what doesn't repeat waits");
	check(replaced, "a repeating waveform replaces a repeating one");
	reset();
}

static void tokens_and_apps(void)
{
	vibrate(app_a, 1, one_shot((int64_t[]){900}, (int[]){D}, false));
	vibrator_service_cancel(2);
	end_app(app_b, vibrator_service_app_end);
	calls_are(3, "off on 900 amplitude 255", "another token's cancel and another app's end leave it");
	vibrator_service_cancel(1);
	calls_are(4, "off on 900 amplitude 255 off", "its token's cancel stops it");
	reset();

	vibrate(app_a, 1, one_shot((int64_t[]){900}, (int[]){D}, false));
	end_app(app_a, vibrator_service_app_end);
	calls_are(4, "off on 900 amplitude 255 off", "its app's end stops it");
	reset();

	vibrate(NULL, 0, one_shot((int64_t[]){900}, (int[]){D}, false));
	end_app(app_a, vibrator_service_app_end);
	vibrator_service_cancel(1);
	calls_are(3, "off on 900 amplitude 255", "no app's end stops the system's, nor another token's cancel");
	vibrator_service_cancel(0);
	reset();

	// a thread of app_a that its end didn't stop yet
	vibrate(app_a, 1, waveform((int64_t[]){0, 20, 20}, (int[]){0, 255, 0}, 3, 1));
	vibrate(app_a, 1, one_shot((int64_t[]){900}, (int[]){D}, false));
	vibrate(app_a, 1, effect_of(DEVICE_EFFECT_TICK, -1, DEVICE_EFFECT_STRENGTH_MEDIUM));
	quiet(100, "an ended app vibrates no more");
	vibrate(app_c, 3, one_shot((int64_t[]){900}, (int[]){D}, false));
	vibrate(app_a, 1, one_shot((int64_t[]){1100}, (int[]){D}, false));
	calls_are(3, "off on 900 amplitude 255", "and leaves the others' as they are");
	vibrator_service_cancel(3);
	reset();
}

static void prebaked(void)
{
	vibrate(app_a, 1, effect_of(DEVICE_EFFECT_TICK, -1, DEVICE_EFFECT_STRENGTH_MEDIUM));
	calls_are(3, "off perform 2 1 off", "a prebaked effect the device has, ended after its length");
	late(2, 30, "the effect's length");
	reset();

	perform_takes_ms = 100;
	vibrate(app_a, 1, effect_of(DEVICE_EFFECT_TICK, -1, DEVICE_EFFECT_STRENGTH_MEDIUM));
	calls_are(3, "off perform 2 1 off", "an effect whose perform takes long");
	after_call(1, 2, 130, "an effect's length counts from its perform's return");
	perform_takes_ms = 0;
	reset();

	vibrate(app_a, 1, effect_of(DEVICE_EFFECT_TEXTURE_TICK, DEVICE_EFFECT_TICK, DEVICE_EFFECT_STRENGTH_STRONG));
	calls_are(4, "off perform 21 2 perform 2 2 off", "a prebaked fallback effect");
	reset();

	struct vibration click = waveform((int64_t[]){0, 20}, (int[]){0, D}, 2, -1);
	click.effects[0] = DEVICE_EFFECT_CLICK;
	click.n_effects = 1;
	click.strength = DEVICE_EFFECT_STRENGTH_MEDIUM;
	vibrate(app_a, 1, click);
	calls_are(5, "off perform 0 1 on 20 amplitude 255 off", "an effect the device hasn't: its fallback timings");
	reset();

	vibrate(app_a, 1, effect_of(DEVICE_EFFECT_CLICK, -1, DEVICE_EFFECT_STRENGTH_MEDIUM));
	quiet(30, "no fallback: nothing after the effect");
	vibrator_service_cancel(1);
	calls_are(3, "off perform 0 1 off", "it still is what plays, which a cancel stops");
	reset();
}

int main(void)
{
	alarm(30);
	timing();
	rules();
	prebaked();
	tokens_and_apps(); // last: app_a and app_b end
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}
