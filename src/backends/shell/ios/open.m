#import <UIKit/UIKit.h>
#import <UniformTypeIdentifiers/UniformTypeIdentifiers.h>

#include <strings.h>

#include "src/shared/upcall.h"
#include "src/slots/shell.h"
#include "src/slots/ui.h"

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

/* The controller to present over for the app's surface, on UIKit's thread: its container's, or what
 * that one presents on top; nil while the surface is in no window (the app isn't in front). */
static UIViewController *presenter(UIView *surface)
{
	if (!surface.window)
		return nil;
	UIResponder *responder = surface;
	while (responder && ![responder isKindOfClass:UIViewController.class])
		responder = responder.nextResponder;
	UIViewController *top = (UIViewController *)responder;
	while (top.presentedViewController && !top.presentedViewController.isBeingDismissed)
		top = top.presentedViewController;
	return top;
}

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
			UIViewController *over = presenter(surface);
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
