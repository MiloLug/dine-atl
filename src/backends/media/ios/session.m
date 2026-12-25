/* SPDX-License-Identifier: MIT */
#import <AVFAudio/AVFAudio.h>
#import <UIKit/UIKit.h>

#include "src/backends/media/ios/setup.h"
#include "src/shared/upcall.h"
#include "src/slots/media.h"

// on the session queue, as the rest
static enum media_session_policy policy = MEDIA_SESSION_MIX;
static bool recording;
static bool interrupted;
// after an end without should_resume under TAKE or DUCK: ATLAudioFocus's MIX comes next, and the
// held category mustn't activate before it
static bool awaiting_mix;
static bool away; // Dine is in the background

// how much Dine's sound stops the other apps': less of it lets them back only at a deactivation
static int strength(enum media_session_policy of)
{
	return of == MEDIA_SESSION_TAKE ? 2 : of == MEDIA_SESSION_DUCK ? 1 : 0;
}

static BOOL activate_as(enum media_session_policy of, bool with_recording, NSError **error)
{
	AVAudioSession *session = AVAudioSession.sharedInstance;
	AVAudioSessionCategory category;
	AVAudioSessionCategoryOptions options = of == MEDIA_SESSION_DUCK ? AVAudioSessionCategoryOptionDuckOthers : 0;
	if (with_recording) {
		category = AVAudioSessionCategoryPlayAndRecord;
		options |= AVAudioSessionCategoryOptionDefaultToSpeaker | AVAudioSessionCategoryOptionAllowBluetoothA2DP;
		if (of == MEDIA_SESSION_MIX)
			options |= AVAudioSessionCategoryOptionMixWithOthers;
	} else {
		// the default category, solo ambient, would stop the other apps' sound
		category = of == MEDIA_SESSION_MIX ? AVAudioSessionCategoryAmbient : AVAudioSessionCategoryPlayback;
	}
	if ((![session.category isEqualToString:category] || session.categoryOptions != options)
	    && ![session setCategory:category withOptions:options error:error])
		return NO;
	return [session setActive:YES error:error];
}

void media_ios_activate(void)
{
	NSError *error;
	if (!activate_as(policy, recording, &error))
		NSLog(@"media: ios session didn't activate: %@", error);
}

// AVAudioSessionErrorCode's are four characters: '!int' cannotInterruptOthers, '!pri' insufficientPriority
static void refused(const char *whose, NSError *error)
{
	char four[5] = {0};
	for (int i = 0; i < 4; i++) {
		char c = (char)((uint32_t)error.code >> (24 - 8 * i));
		four[i] = c >= ' ' && c <= '~' ? c : '?';
	}
	NSLog(@"media: ios session %s activation refused, code %ld '%s': %@", whose, (long)error.code, four, error.localizedDescription);
}

// on the session queue
static void apply(enum media_session_policy to, bool to_recording)
{
	if (to == policy && to_recording == recording) {
		if (awaiting_mix && !interrupted) {
			awaiting_mix = false;
			if (!away)
				media_ios_reactivate();
		}
		return;
	}
	bool leaving = strength(to) < strength(policy);
	policy = to;
	recording = to_recording;
	NSLog(@"media: ios session policy %d recording %d interrupted %d", policy, recording, interrupted);
	awaiting_mix = false;
	if (interrupted || away)
		return; // the end or Dine's return activates it
	// the category changes on an inactive session: a stronger one stops the others' sound at its
	// activation, a weaker one lets them know at the deactivation
	media_ios_engine_stop();
	NSError *error;
	if (![AVAudioSession.sharedInstance setActive:NO
	                                  withOptions:leaving ? AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation : 0
	                                        error:&error])
		NSLog(@"media: ios session didn't deactivate: %@", error);
	media_ios_reactivate();
}

void media_session_set(enum media_session_policy to, bool to_recording)
{
	media_ios_set_up();
	@autoreleasepool {
		dispatch_async(media_ios_queue(), ^{
			apply(to, to_recording);
		});
	}
}

bool media_ios_engine_held(void)
{
	return interrupted || awaiting_mix || away;
}

// on the session queue
static void began(void)
{
	if (interrupted)
		return;
	interrupted = true;
	media_ios_speech_hold();
	media_ios_players_hold();
	atl_upcall_media_interruption(true, false);
}

// on the session queue: without should_resume ATLAudioFocus drops every holder and gives MIX,
// whose flip activates; the held category first would stop the others' sound again
static void ended(bool should_resume)
{
	if (!interrupted)
		return;
	interrupted = false;
	awaiting_mix = !should_resume && policy != MEDIA_SESSION_MIX;
	if (!awaiting_mix && !away)
		media_ios_reactivate();
	atl_upcall_media_interruption(false, should_resume);
}

enum media_session_take media_session_try(enum media_session_policy to, bool to_recording)
{
	media_ios_set_up();
	__block enum media_session_take took = MEDIA_SESSION_NONE;
	@autoreleasepool {
		dispatch_queue_t queue = media_ios_queue();
		dispatch_sync(queue, ^{
			if (!interrupted)
				return;
			if (away) {
				took = MEDIA_SESSION_KEPT;
				return;
			}
			NSError *error;
			if (!activate_as(to, to_recording, &error)) {
				refused("a focus request's", error);
				took = MEDIA_SESSION_KEPT;
				return;
			}
			NSLog(@"media: ios session interruption ended by a focus request's activation, policy %d", to);
			policy = to;
			recording = to_recording;
			interrupted = false;
			awaiting_mix = false;
			atl_upcall_media_interruption(false, false);
			took = MEDIA_SESSION_TAKEN;
			// the requester waits for the activation only; a new interruption may come first
			dispatch_async(queue, ^{
				if (!interrupted && !away)
					media_ios_reactivate();
			});
		});
	}
	return took;
}

// on UIKit's thread. A session still active when iOS suspends Dine comes back by itself before Dine
// runs, and stops the sound another app started meanwhile
static void leave(void)
{
	UIApplication *app = UIApplication.sharedApplication;
	__block UIBackgroundTaskIdentifier task = [app beginBackgroundTaskWithExpirationHandler:^{
		[app endBackgroundTask:task];
		task = UIBackgroundTaskInvalid;
	}];
	dispatch_async(media_ios_queue(), ^{
		away = true;
		media_ios_engine_stop();
		NSError *error;
		// an interrupted one is left as it is: iOS recommends its resumption
		if (!interrupted && ![AVAudioSession.sharedInstance setActive:NO error:&error])
			NSLog(@"media: ios session didn't deactivate in the background: %@", error);
		dispatch_async(dispatch_get_main_queue(), ^{
			[app endBackgroundTask:task];
			task = UIBackgroundTaskInvalid;
		});
	});
}

void media_ios_observe_session(void)
{
	NSNotificationCenter *center = NSNotificationCenter.defaultCenter;
	dispatch_queue_t queue = media_ios_queue();
	if (@available(iOS 27.0, *)) {
		[center addObserverForName:AVAudioSessionDidBecomeInactiveNotification object:nil queue:nil usingBlock:^(NSNotification *note) {
			AVAudioSessionDeactivationContext *context = note.userInfo[AVAudioSessionDeactivationContextKey];
			NSLog(@"media: ios session inactive, source %ld, interruption reason %ld", (long)context.source,
			      context.interruptionContext ? (long)context.interruptionContext.reason : -1L);
			// Dine's own deactivation posts it too
			if (context.source == AVAudioSessionDeactivationSourceSystem && context.interruptionContext)
				dispatch_async(queue, ^{
					began();
				});
		}];
		[center addObserverForName:AVAudioSessionResumptionRecommendationNotification object:nil queue:nil usingBlock:^(NSNotification *note) {
			AVAudioSessionResumptionContext *context = note.userInfo[AVAudioSessionResumptionContextKey];
			bool resume = context.recommendation == AVAudioSessionResumptionRecommendationShouldResume;
			NSLog(@"media: ios session resumption, should resume %d", resume);
			dispatch_async(queue, ^{
				ended(resume);
			});
		}];
	} else {
		[center addObserverForName:AVAudioSessionInterruptionNotification object:nil queue:nil usingBlock:^(NSNotification *note) {
			bool is_began = [note.userInfo[AVAudioSessionInterruptionTypeKey] unsignedIntegerValue] == AVAudioSessionInterruptionTypeBegan;
			bool resume = [note.userInfo[AVAudioSessionInterruptionOptionKey] unsignedIntegerValue] & AVAudioSessionInterruptionOptionShouldResume;
			NSLog(@"media: ios session interruption %s, should resume %d", is_began ? "began" : "ended", resume);
			dispatch_async(queue, ^{
				if (is_began)
					began();
				else
					ended(resume);
			});
		}];
	}
	[center addObserverForName:UIApplicationDidEnterBackgroundNotification object:nil queue:nil usingBlock:^(NSNotification *note) {
		leave();
	}];
	// the first sound may come in the background
	dispatch_async(dispatch_get_main_queue(), ^{
		if (UIApplication.sharedApplication.applicationState == UIApplicationStateBackground)
			leave();
	});
	// iOS doesn't end every interruption it begins: back in front, Dine activates and sees. Another
	// app that took over while Dine was suspended interrupted nothing: the loss is found here
	[center addObserverForName:UIApplicationDidBecomeActiveNotification object:nil queue:nil usingBlock:^(NSNotification *note) {
		dispatch_async(queue, ^{
			bool returned = away;
			away = false;
			if (!interrupted) {
				if (!returned || awaiting_mix)
					return;
				bool taken = AVAudioSession.sharedInstance.secondaryAudioShouldBeSilencedHint;
				NSLog(@"media: ios session back in front, policy %d, another app plays %d", policy, taken);
				if (policy != MEDIA_SESSION_TAKE || !taken) {
					media_ios_reactivate();
					return;
				}
				// the host has no end to send for it
				began();
				ended(false);
				return;
			}
			NSError *error;
			if (!activate_as(MEDIA_SESSION_MIX, recording, &error)) {
				refused("Dine in front, the mixing", error);
				return;
			}
			NSLog(@"media: ios session interruption ended by a mixing activation, Dine in front");
			ended(false);
		});
	}];
}
