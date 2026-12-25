/* SPDX-License-Identifier: MIT */
#import <UIKit/UIKit.h>

#include "src/shared/upcall.h"
#include "src/slots/system.h"

/* UIPasteboard.generalPasteboard, on the calling thread: a read of another app's copy shows iOS's
 * paste prompt and waits for the person's answer while UIKit's thread runs. */

static NSString *const TEXT = @"public.utf8-plain-text";
static NSString *const HTML = @"public.html";
static NSString *const URL_TYPE = @"public.url";
// the first item's types read as its text, in order; kinds checks the same ones
static NSString *const TEXT_TYPES[] = {@"public.utf8-plain-text", @"public.plain-text", @"public.text", @"public.utf16-plain-text"};

static dispatch_once_t once;

static void watch(void *context)
{
	NSNotificationCenter *center = NSNotificationCenter.defaultCenter;
	void (^changed)(NSNotification *) = ^(NSNotification *note) {
		atl_upcall_clipboard_changed();
	};
	// posted inside every write of this process, a text field's Copy included, on the writer's thread
	[center addObserverForName:UIPasteboardChangedNotification object:nil queue:nil usingBlock:changed];
	// other apps' copies post nothing: shared code compares the count when Dine comes back
	[center addObserverForName:UIApplicationDidBecomeActiveNotification object:nil queue:nil usingBlock:changed];
	[center addObserverForName:UISceneDidActivateNotification object:nil queue:nil usingBlock:changed];
}

static UIPasteboard *pasteboard(void)
{
	dispatch_once_f(&once, NULL, watch);
	return UIPasteboard.generalPasteboard;
}

uint64_t system_clipboard_count(void)
{
	@autoreleasepool {
		return (uint64_t)pasteboard().changeCount;
	}
}

void system_clipboard_kinds(bool *text, bool *html, bool *uri)
{
	@autoreleasepool {
		NSArray<NSString *> *types = pasteboard().pasteboardTypes;
		*text = false;
		for (size_t i = 0; i < sizeof(TEXT_TYPES) / sizeof(*TEXT_TYPES); i++)
			*text = *text || [types containsObject:TEXT_TYPES[i]];
		*html = [types containsObject:HTML];
		*uri = [types containsObject:URL_TYPE];
	}
}

static char *utf8_of(id value, NSStringEncoding data_encoding)
{
	NSString *string = nil;
	if ([value isKindOfClass:NSString.class])
		string = value;
	else if ([value isKindOfClass:NSURL.class])
		string = ((NSURL *)value).absoluteString;
	else if ([value isKindOfClass:NSData.class])
		string = [[NSString alloc] initWithData:value encoding:data_encoding];
	const char *utf8 = string.UTF8String; // NULL for a string it can't convert
	return utf8 ? strdup(utf8) : NULL;
}

bool system_clipboard_read(struct system_clip *out)
{
	@autoreleasepool {
		// one access: each read of another app's copy may prompt
		NSDictionary<NSString *, id> *item = pasteboard().items.firstObject;
		char *text = NULL;
		for (size_t i = 0; !text && i < sizeof(TEXT_TYPES) / sizeof(*TEXT_TYPES); i++)
			text = utf8_of(item[TEXT_TYPES[i]], [TEXT_TYPES[i] isEqualToString:@"public.utf16-plain-text"] ? NSUTF16StringEncoding
			                                                                                                  : NSUTF8StringEncoding);
		*out = (struct system_clip){text, utf8_of(item[HTML], NSUTF8StringEncoding), utf8_of(item[URL_TYPE], NSUTF8StringEncoding)};
		return out->text || out->html || out->uri;
	}
}

static NSString *string_of(const char *utf8)
{
	return utf8 ? [NSString stringWithUTF8String:utf8] : nil;
}

uint64_t system_clipboard_write(const struct system_clip *clip)
{
	@autoreleasepool {
		NSMutableDictionary<NSString *, id> *item = [NSMutableDictionary dictionary];
		item[TEXT] = string_of(clip->text);
		item[HTML] = string_of(clip->html);
		NSString *uri = string_of(clip->uri);
		item[URL_TYPE] = uri ? [NSURL URLWithString:uri] : nil;
		UIPasteboard *board = pasteboard();
		board.items = item.count ? @[item] : @[];
		// read on the writing thread right after: the notification above already came with this count
		return (uint64_t)board.changeCount;
	}
}
