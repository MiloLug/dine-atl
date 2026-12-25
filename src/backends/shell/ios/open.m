/* SPDX-License-Identifier: MIT */
#import <UIKit/UIKit.h>
#import <UniformTypeIdentifiers/UniformTypeIdentifiers.h>

#include <strings.h>

#include "src/shared/upcall.h"
#include "src/slots/shell.h"
#include "src/slots/ui.h"

#include "presenter.h"

// the schemes iOS's own apps open, per Apple's URL Scheme Reference; canOpenURL would need
// LSApplicationQueriesSchemes in Info.plist
static const char *const SCHEMES[] = {"http", "https", "mailto", "tel", "facetime", "facetime-audio", "sms"};

@interface ATLOpenIn : NSObject <UIDocumentInteractionControllerDelegate>
@end

// UIKit's thread only. UIDocumentInteractionController is held by nobody while its menu shows.
static NSMutableSet<UIDocumentInteractionController *> *shown;
static ATLOpenIn *delegate; // the controllers' delegate is weak

@implementation ATLOpenIn
- (void)documentInteractionControllerDidDismissOpenInMenu:(UIDocumentInteractionController *)controller
{
	[shown removeObject:controller];
}
@end

bool shell_opens_scheme(const char *scheme)
{
	for (size_t i = 0; i < sizeof(SCHEMES) / sizeof(*SCHEMES); i++) {
		if (!strcasecmp(scheme, SCHEMES[i]))
			return true;
	}
	return false;
}

void shell_open_uri(struct atl_app *app, const char *uri)
{
	@autoreleasepool {
		NSURL *url = [NSURL URLWithString:@(uri)];
		if (!url) {
			NSLog(@"shell: no URL in %s", uri);
			return;
		}
		dispatch_async(dispatch_get_main_queue(), ^{
			[UIApplication.sharedApplication openURL:url options:@{} completionHandler:^(BOOL success) {
				if (!success)
					NSLog(@"shell: iOS opened nothing for %@", url);
			}];
		});
	}
}

bool shell_opens_files(void)
{
	return true;
}

void shell_open_file(struct atl_app *app, const char *path, const char *mime)
{
	@autoreleasepool {
		UIView *surface = (__bridge UIView *)ui_window_host_view(atl_app_window(app));
		NSURL *url = [NSURL fileURLWithPath:@(path)];
		NSString *type = mime ? [UTType typeWithMIMEType:@(mime)].identifier : nil;
		dispatch_async(dispatch_get_main_queue(), ^{
			UIViewController *over = shell_presenter(surface);
			if (!over) {
				NSLog(@"shell: %@ not offered: the app has no window", url.path);
				return;
			}
			if (!shown) {
				shown = [NSMutableSet set];
				delegate = [ATLOpenIn new];
			}
			UIDocumentInteractionController *controller = [UIDocumentInteractionController interactionControllerWithURL:url];
			if (type)
				controller.UTI = type;
			controller.delegate = delegate;
			if ([controller presentOpenInMenuFromRect:over.view.bounds inView:over.view animated:YES])
				[shown addObject:controller];
			else
				NSLog(@"shell: no app opens %@", url.path);
		});
	}
}
