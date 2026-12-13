#import <AVFAudio/AVFAudio.h>
#import <UIKit/UIKit.h>

#include "src/backends/media/ios/setup.h"
#include "src/shared/upcall.h"
#include "src/slots/media.h"

// on the session queue, as the rest
static enum media_session_policy policy = MEDIA_SESSION_MIX;
static bool recording;
static bool interrupted;
static unsigned interruptions; // began's count: a front return ends only the one it saw
// after an end without should_resume under TAKE or DUCK: ATLAudioFocus's MIX comes next, and the
// held category mustn't activate before it
static bool awaiting_mix;

// iOS doesn't end every interruption it begins: Dine back in front for this long ends it
#define STALE_NS (1000 * NSEC_PER_MSEC)

// how much Dine's sound stops the other apps': less of it lets them back only at a deactivation
static int strength(enum media_session_policy of)
{
	return of == MEDIA_SESSION_TAKE ? 2 : of == MEDIA_SESSION_DUCK ? 1 : 0;
}

void media_ios_activate(void)
{
	AVAudioSession *session = AVAudioSession.sharedInstance;
	AVAudioSessionCategory category;
	AVAudioSessionCategoryOptions options = policy == MEDIA_SESSION_DUCK ? AVAudioSessionCategoryOptionDuckOthers : 0;
	if (recording) {
		category = AVAudioSessionCategoryPlayAndRecord;
		options |= AVAudioSessionCategoryOptionDefaultToSpeaker | AVAudioSessionCategoryOptionAllowBluetoothA2DP;
		if (policy == MEDIA_SESSION_MIX)
			options |= AVAudioSessionCategoryOptionMixWithOthers;
	} else {
		// the default category, solo ambient, would stop the other apps' sound
		category = policy == MEDIA_SESSION_MIX ? AVAudioSessionCategoryAmbient : AVAudioSessionCategoryPlayback;
	}
	NSError *error;
	if ((![session.category isEqualToString:category] || session.categoryOptions != options)
	    && ![session setCategory:category withOptions:options error:&error])
		NSLog(@"media: ios session category: %@", error);
	if (![session setActive:YES error:&error])
		NSLog(@"media: ios session didn't activate: %@", error);
}

void media_session_set(enum media_session_policy to, bool to_recording)
{
	media_ios_set_up();
	@autoreleasepool {
		dispatch_async(media_ios_queue(), ^{
			if (to == policy && to_recording == recording)
				return;
			bool leaving = strength(to) < strength(policy);
			policy = to;
			recording = to_recording;
			NSLog(@"media: ios session policy %d recording %d interrupted %d", policy, recording, interrupted);
			awaiting_mix = false;
			if (interrupted)
				return; // the end activates it
			// the category changes on an inactive session: a stronger one stops the others' sound at
			// its activation, a weaker one lets them know at the deactivation
			media_ios_engine_stop();
			NSError *error;
			if (![AVAudioSession.sharedInstance setActive:NO
			                                  withOptions:leaving ? AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation : 0
			                                        error:&error])
				NSLog(@"media: ios session didn't deactivate: %@", error);
			media_ios_reactivate();
		});
	}
}

bool media_ios_engine_held(void)
{
	return interrupted || awaiting_mix;
}

// on the session queue
static void began(void)
{
	if (interrupted)
		return;
	interrupted = true;
	interruptions++;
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
	if (!awaiting_mix)
		media_ios_reactivate();
	atl_upcall_media_interruption(false, should_resume);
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
	[center addObserverForName:UIApplicationDidBecomeActiveNotification object:nil queue:nil usingBlock:^(NSNotification *note) {
		dispatch_async(queue, ^{
			if (!interrupted)
				return;
			unsigned seen = interruptions;
			dispatch_after(dispatch_time(DISPATCH_TIME_NOW, STALE_NS), queue, ^{
				if (!interrupted || interruptions != seen)
					return;
				NSLog(@"media: ios session interruption with no end, Dine in front");
				ended(false);
			});
		});
	}];
}
