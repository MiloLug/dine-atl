/* SPDX-License-Identifier: MIT */
#import <AVFAudio/AVFAudio.h>

#include "src/backends/media/ios/setup.h"
#include "src/shared/upcall.h"
#include "src/slots/media.h"

/* One synthesizer for the VM, which plays in Dine's session: the apps' utterances take turns. All
 * of it runs on the session queue; the delegate's calls hop there. */

@interface DineSpeech : NSObject {
      @public
	void *owner;
	uint64_t utterance;
	bool started; // told, also over a hold
	NSString *text, *voice;
	float rate, pitch, volume;
}
@end

@implementation DineSpeech
@end

@interface DineSynthesizerDelegate : NSObject <AVSpeechSynthesizerDelegate>
@end

static AVSpeechSynthesizer *synthesizer;
static DineSynthesizerDelegate *delegate;
static NSMutableArray<DineSpeech *> *turns; // those with something to say, the first one's said
static AVSpeechUtterance *spoken;           // what the synthesizer has; nil through a hold

static void next_turn(void)
{
	if (spoken || !turns.count || media_ios_engine_held())
		return;
	if (!synthesizer) {
		synthesizer = [AVSpeechSynthesizer new];
		delegate = [DineSynthesizerDelegate new];
		synthesizer.delegate = delegate;
	}
	DineSpeech *speech = turns[0];
	spoken = [AVSpeechUtterance speechUtteranceWithString:speech->text];
	spoken.voice = [AVSpeechSynthesisVoice voiceWithIdentifier:speech->voice];
	spoken.rate = speech->rate;
	spoken.pitchMultiplier = speech->pitch;
	spoken.volume = speech->volume;
	media_ios_activate();
	[synthesizer speakUtterance:spoken];
}

// ends the turn of what the synthesizer said
static void turn_ended(AVSpeechUtterance *utterance, enum media_speech_event event)
{
	if (utterance != spoken)
		return;
	DineSpeech *speech = turns[0];
	spoken = nil;
	[turns removeObjectAtIndex:0];
	next_turn();
	atl_upcall_media_speech(speech->owner, speech->utterance, event);
}

@implementation DineSynthesizerDelegate

- (void)speechSynthesizer:(AVSpeechSynthesizer *)from didStartSpeechUtterance:(AVSpeechUtterance *)utterance
{
	dispatch_async(media_ios_queue(), ^{
		if (utterance != spoken)
			return;
		DineSpeech *speech = turns[0];
		if (speech->started)
			return;
		speech->started = true;
		atl_upcall_media_speech(speech->owner, speech->utterance, MEDIA_SPEECH_STARTED);
	});
}

- (void)speechSynthesizer:(AVSpeechSynthesizer *)from didFinishSpeechUtterance:(AVSpeechUtterance *)utterance
{
	dispatch_async(media_ios_queue(), ^{
		turn_ended(utterance, MEDIA_SPEECH_DONE);
	});
}

// the system's own cut: ours forget the utterance first
- (void)speechSynthesizer:(AVSpeechSynthesizer *)from didCancelSpeechUtterance:(AVSpeechUtterance *)utterance
{
	dispatch_async(media_ios_queue(), ^{
		turn_ended(utterance, MEDIA_SPEECH_FAILED);
	});
}

@end

static void cut(void)
{
	if (!spoken)
		return;
	spoken = nil;
	[synthesizer stopSpeakingAtBoundary:AVSpeechBoundaryImmediate];
}

void media_ios_speech_hold(void)
{
	cut();
}

void media_ios_speech_resume(void)
{
	next_turn();
}

struct media_speech *media_speech_open(void *owner, struct media_speech_voice **voices, int *n_voices)
{
	@autoreleasepool {
		NSArray<AVSpeechSynthesisVoice *> *all = AVSpeechSynthesisVoice.speechVoices;
		if (!all.count) {
			NSLog(@"media: ios has no speech voice");
			return NULL;
		}
		struct media_speech_voice *list = calloc(all.count, sizeof(*list));
		if (!list)
			abort();
		NSMutableDictionary<NSString *, NSString *> *preferred = [NSMutableDictionary new];
		for (NSUInteger i = 0; i < all.count; i++) {
			AVSpeechSynthesisVoice *voice = all[i];
			NSString *language = voice.language;
			if (!preferred[language])
				preferred[language] = [AVSpeechSynthesisVoice voiceWithLanguage:language].identifier ?: @"";
			list[i].id = strdup(voice.identifier.UTF8String);
			list[i].language = strdup(language.UTF8String);
			if (!list[i].id || !list[i].language)
				abort();
			// Voice.QUALITY_NORMAL, _HIGH, _VERY_HIGH
			list[i].quality = voice.quality == AVSpeechSynthesisVoiceQualityPremium ? 500 : voice.quality == AVSpeechSynthesisVoiceQualityEnhanced ? 400 : 300;
			list[i].preferred = [preferred[language] isEqualToString:voice.identifier];
		}
		*voices = list;
		*n_voices = (int)all.count;
		DineSpeech *speech = [DineSpeech new];
		speech->owner = owner;
		return (__bridge_retained void *)speech;
	}
}

bool media_speech_say(struct media_speech *to, uint64_t utterance, const char *text, const struct media_speech_params *params)
{
	media_ios_set_up();
	@autoreleasepool {
		DineSpeech *speech = (__bridge DineSpeech *)(void *)to;
		NSString *string = [NSString stringWithUTF8String:text];
		if (!string)
			return false;
		NSString *voice = [NSString stringWithUTF8String:params->voice];
		// AVSpeechUtterance's rate is no multiple: 0.5 is normal, 1 the fastest, about four times it
		float rate = params->rate / 100.0f;
		rate = rate <= 1 ? 0.5f * rate : fminf(1, 0.5f + (rate - 1) / 6);
		float pitch = fmaxf(0.5f, fminf(2, params->pitch / 100.0f));
		float volume = params->volume;
		dispatch_async(media_ios_queue(), ^{
			speech->utterance = utterance;
			speech->started = false;
			speech->text = string;
			speech->voice = voice;
			speech->rate = rate;
			speech->pitch = pitch;
			speech->volume = volume;
			if (!turns)
				turns = [NSMutableArray new];
			[turns addObject:speech];
			next_turn();
		});
	}
	return true;
}

static void stop(DineSpeech *speech)
{
	if (!turns.count)
		return;
	if (turns[0] == speech)
		cut();
	[turns removeObjectIdenticalTo:speech];
	next_turn();
}

void media_speech_stop(struct media_speech *from)
{
	media_ios_set_up();
	@autoreleasepool {
		DineSpeech *speech = (__bridge DineSpeech *)(void *)from;
		dispatch_async(media_ios_queue(), ^{
			stop(speech);
		});
	}
}

bool media_speech_alive(struct media_speech *speech)
{
	return true;
}

void media_speech_close(struct media_speech *from)
{
	media_ios_set_up();
	@autoreleasepool {
		DineSpeech *speech = (__bridge_transfer DineSpeech *)(void *)from;
		dispatch_sync(media_ios_queue(), ^{
			stop(speech);
		});
	}
}
