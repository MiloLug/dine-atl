/* SPDX-License-Identifier: MIT */
#import <CoreHaptics/CoreHaptics.h>
#import <UIKit/UIKit.h>
#include <pthread.h>
#include <stdatomic.h>

#include "src/slots/device.h"

// UIKit's feedback has no length: how long the service waits before it counts the effect done
#define EFFECT_MS 30

static dispatch_once_t once;
static bool supported;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static CHHapticEngine *engine;              // under lock
static bool running;                        // under lock
static atomic_bool stopped;                 // the engine stopped on its own (background, an interruption)
static id<CHHapticPatternPlayer> player;    // under lock; the on that plays
static float intensity = 1;                 // under lock; the last amplitude, 0 to 1

static void find(void *context)
{
	supported = CHHapticEngine.capabilitiesForHardware.supportsHaptics;
}

static bool present(void)
{
	dispatch_once_f(&once, NULL, find);
	return supported;
}

// under lock: a stopped engine's player plays no more
static void take_stop(void)
{
	if (atomic_exchange(&stopped, false)) {
		running = false;
		player = nil;
	}
}

// under lock
static bool engine_running(void)
{
	if (!engine) {
		NSError *error;
		engine = [[CHHapticEngine alloc] initAndReturnError:&error];
		if (!engine) {
			NSLog(@"device: no haptic engine: %@", error);
			return false;
		}
		engine.playsHapticsOnly = YES;
		engine.autoShutdownEnabled = YES; // else the haptic server keeps running while nothing plays
		// the handlers take no lock: whether the engine calls them while a call of ours waits isn't said
		engine.stoppedHandler = ^(CHHapticEngineStoppedReason reason) {
			atomic_store(&stopped, true);
		};
		engine.resetHandler = ^{
			atomic_store(&stopped, true);
		};
	}
	take_stop();
	if (!running) {
		NSError *error;
		running = [engine startAndReturnError:&error];
		if (!running)
			NSLog(@"device: haptic engine didn't start: %@", error);
	}
	return running;
}

// under lock
static void send_intensity(void)
{
	CHHapticDynamicParameter *control =
	    [[CHHapticDynamicParameter alloc] initWithParameterID:CHHapticDynamicParameterIDHapticIntensityControl
	                                                    value:intensity
	                                             relativeTime:0];
	[player sendParameters:@[control] atTime:CHHapticTimeImmediate error:nil];
}

bool device_vibrator_present(void)
{
	@autoreleasepool {
		return present();
	}
}

bool device_vibrator_amplitude_control(void)
{
	@autoreleasepool {
		return present();
	}
}

void device_vibrator_on(int ms)
{
	@autoreleasepool {
		if (!present())
			return;
		pthread_mutex_lock(&lock);
		if (engine_running()) {
			[player stopAtTime:CHHapticTimeImmediate error:nil];
			CHHapticEvent *event = [[CHHapticEvent alloc] initWithEventType:CHHapticEventTypeHapticContinuous
			                                                     parameters:@[]
			                                                   relativeTime:0
			                                                       duration:ms / 1000.0];
			NSError *error;
			CHHapticPattern *pattern = [[CHHapticPattern alloc] initWithEvents:@[event] parameters:@[] error:&error];
			player = pattern ? [engine createPlayerWithPattern:pattern error:&error] : nil;
			if (player) {
				send_intensity();
				if (![player startAtTime:CHHapticTimeImmediate error:&error])
					player = nil;
			}
			if (!player)
				NSLog(@"device: vibration didn't play: %@", error);
		}
		pthread_mutex_unlock(&lock);
	}
}

void device_vibrator_off(void)
{
	@autoreleasepool {
		pthread_mutex_lock(&lock);
		take_stop();
		[player stopAtTime:CHHapticTimeImmediate error:nil];
		player = nil;
		pthread_mutex_unlock(&lock);
	}
}

void device_vibrator_set_amplitude(int amplitude)
{
	@autoreleasepool {
		pthread_mutex_lock(&lock);
		intensity = amplitude / 255.0f;
		take_stop();
		if (player)
			send_intensity();
		pthread_mutex_unlock(&lock);
	}
}

int device_vibrator_perform(int effect, int strength)
{
	@autoreleasepool {
		if (!present())
			return -1;
		UIImpactFeedbackStyle style = UIImpactFeedbackStyleHeavy;
		if (strength == DEVICE_EFFECT_STRENGTH_LIGHT)
			style = UIImpactFeedbackStyleLight;
		else if (strength == DEVICE_EFFECT_STRENGTH_MEDIUM)
			style = UIImpactFeedbackStyleMedium;
		// UIKit's thread runs the feedback: never wait for it, as it never waits for an Android one
		switch (effect) {
			case DEVICE_EFFECT_CLICK:
			case DEVICE_EFFECT_HEAVY_CLICK:
			case DEVICE_EFFECT_THUD:
			case DEVICE_EFFECT_POP:
				if (effect == DEVICE_EFFECT_HEAVY_CLICK && style != UIImpactFeedbackStyleHeavy)
					style++;
				dispatch_async(dispatch_get_main_queue(), ^{
					// +feedbackGeneratorWithStyle:forView: is iOS 17.5, and Dine runs on 17.4
					[[[UIImpactFeedbackGenerator alloc] initWithStyle:style] impactOccurred];
				});
				return EFFECT_MS;
			case DEVICE_EFFECT_TICK:
			case DEVICE_EFFECT_TEXTURE_TICK:
				dispatch_async(dispatch_get_main_queue(), ^{
					[[[UISelectionFeedbackGenerator alloc] init] selectionChanged];
				});
				return EFFECT_MS;
			case DEVICE_EFFECT_DOUBLE_CLICK:
				dispatch_async(dispatch_get_main_queue(), ^{
					[[[UINotificationFeedbackGenerator alloc] init] notificationOccurred:UINotificationFeedbackTypeSuccess];
				});
				return EFFECT_MS;
			default:
				return -1;
		}
	}
}
