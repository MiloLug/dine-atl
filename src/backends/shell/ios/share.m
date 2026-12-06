#import <UIKit/UIKit.h>
#import <UniformTypeIdentifiers/UniformTypeIdentifiers.h>

#include <stdio.h>

#include "src/shared/upcall.h"
#include "src/slots/shell.h"
#include "src/slots/ui.h"

#include "presenter.h"

// an item (the text or a file's URL) with the share's subject, which Mail takes for its subject line
@interface ATLShareItem : NSObject <UIActivityItemSource>
@end

@implementation ATLShareItem {
	id item;
	NSString *type, *subject;
}

- (instancetype)initWithItem:(id)shared type:(NSString *)uti subject:(NSString *)line
{
	if ((self = [super init])) {
		item = shared;
		type = uti;
		subject = line;
	}
	return self;
}

- (id)activityViewControllerPlaceholderItem:(UIActivityViewController *)controller
{
	return item;
}

- (id)activityViewController:(UIActivityViewController *)controller itemForActivityType:(UIActivityType)activity
{
	return item;
}

- (NSString *)activityViewController:(UIActivityViewController *)controller subjectForActivityType:(UIActivityType)activity
{
	return subject ?: @"";
}

- (NSString *)activityViewController:(UIActivityViewController *)controller dataTypeIdentifierForActivityType:(UIActivityType)activity
{
	if (type || [item isKindOfClass:NSString.class])
		return type ?: UTTypePlainText.identifier;
	return [UTType typeWithFilenameExtension:((NSURL *)item).pathExtension].identifier;
}
@end

static void log_line(NSString *line)
{
	printf("shell: share %s\n", line.UTF8String);
	fflush(stdout);
}

static NSString *string(const char *utf8)
{
	return utf8 ? [NSString stringWithUTF8String:utf8] : nil;
}

bool shell_shares(void)
{
	return true;
}

void shell_share(struct atl_app *app, const struct shell_share *share)
{
	@autoreleasepool {
		UIView *surface = (__bridge UIView *)ui_window_host_view(atl_app_window(app));
		NSString *subject = string(share->subject), *text = string(share->text);
		NSMutableArray *items = [NSMutableArray array];
		if (text)
			[items addObject:[[ATLShareItem alloc] initWithItem:text type:nil subject:subject]];
		for (int i = 0; i < share->n_files; i++) {
			NSString *path = string(share->files[i].path), *mime = string(share->files[i].mime);
			if (path)
				[items addObject:[[ATLShareItem alloc] initWithItem:[NSURL fileURLWithPath:path]
				                                              type:mime ? [UTType typeWithMIMEType:mime].identifier : nil
				                                           subject:subject]];
		}
		dispatch_async(dispatch_get_main_queue(), ^{
			UIViewController *over = shell_presenter(surface);
			if (!over) {
				log_line(@"not shown: the app has no window");
				return;
			}
			UIActivityViewController *sheet = [[UIActivityViewController alloc] initWithActivityItems:items applicationActivities:nil];
			// Dine has no Info.plist privacy texts: iOS ends an app that saves to Photos without one
			sheet.excludedActivityTypes = @[UIActivityTypeSaveToCameraRoll];
			sheet.completionWithItemsHandler = ^(UIActivityType activity, BOOL completed, NSArray *returned, NSError *error) {
				log_line(activity ? [NSString stringWithFormat:@"dismissed %@ %s", activity, completed ? "completed" : "cancelled"]
				                  : @"dismissed cancel");
			};
			sheet.popoverPresentationController.sourceView = over.view;
			sheet.popoverPresentationController.sourceRect = CGRectMake(CGRectGetMidX(over.view.bounds), CGRectGetMidY(over.view.bounds), 0, 0);
			[over presentViewController:sheet animated:YES completion:^{
				log_line(@"shown");
			}];
		});
	}
}
