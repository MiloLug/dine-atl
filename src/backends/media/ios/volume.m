/* SPDX-License-Identifier: MIT */
#import <AVFAudio/AVFAudio.h>
#include <stdatomic.h>

#include "src/backends/media/ios/setup.h"
#include "src/slots/media.h"

@interface DineVolumeMirror : NSObject
@end

static dispatch_once_t once;
static _Atomic float level;
static DineVolumeMirror *mirror;

@implementation DineVolumeMirror
- (void)observeValueForKeyPath:(NSString *)keyPath ofObject:(id)object change:(NSDictionary *)change context:(void *)context
{
	atomic_store(&level, [change[NSKeyValueChangeNewKey] floatValue]);
}
@end

static void watch(void *context)
{
	mirror = [DineVolumeMirror new];
	[AVAudioSession.sharedInstance addObserver:mirror
	                                forKeyPath:@"outputVolume"
	                                   options:NSKeyValueObservingOptionInitial | NSKeyValueObservingOptionNew
	                                   context:NULL];
}

float media_volume_get(void)
{
	media_ios_set_up();
	@autoreleasepool {
		dispatch_once_f(&once, NULL, watch);
	}
	return atomic_load(&level);
}

// iOS lets no app set the output volume
void media_volume_set(float to)
{
}
