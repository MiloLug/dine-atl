/* SPDX-License-Identifier: MIT */
#import <UIKit/UIKit.h>
#import <UniformTypeIdentifiers/UniformTypeIdentifiers.h>

#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/upcall.h"
#include "src/slots/shell.h"
#include "src/slots/ui.h"

#include "presenter.h"

/* Picks are in place: the app works on the file the person picked, through its path, while the
 * security scope of the URL the picker gave stays open (its token, until shell_release). A new
 * file goes into a folder the person picks. */

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static NSMutableDictionary<NSNumber *, NSURL *> *scopes; // by token; under lock, as last_token
static uint64_t last_token;

static void log_line(NSString *line)
{
	printf("shell: pick %s\n", line.UTF8String);
	fflush(stdout);
}

// 0: the URL has no scope to keep (e.g. a file of Dine's own)
static uint64_t hold(NSURL *url)
{
	if (![url startAccessingSecurityScopedResource]) {
		log_line([NSString stringWithFormat:@"no security scope for %@", url.path]);
		return 0;
	}
	pthread_mutex_lock(&lock);
	if (!scopes)
		scopes = [NSMutableDictionary dictionary];
	uint64_t token = ++last_token;
	scopes[@(token)] = url;
	pthread_mutex_unlock(&lock);
	return token;
}

void shell_release(uint64_t token)
{
	@autoreleasepool {
		pthread_mutex_lock(&lock);
		NSURL *url = scopes[@(token)];
		[scopes removeObjectForKey:@(token)];
		pthread_mutex_unlock(&lock);
		[url stopAccessingSecurityScopedResource];
	}
}

@interface ATLPicker : UIDocumentPickerViewController <UIDocumentPickerDelegate>
@end

// UIKit's thread
@implementation ATLPicker {
@public
	uint64_t request;
	enum shell_pick_kind kind;
	NSString *name;
	bool answered;
}

static void answer(ATLPicker *picker, const struct shell_picked *files, int n, NSString *how)
{
	if (picker->answered)
		return;
	picker->answered = true;
	log_line([@"dismissed " stringByAppendingString:how]);
	atl_upcall_shell_picked(picker->request, files, n);
}

// name, else "name (1).ext" and so on, made empty in folder; nil when none could be made
static NSString *create(NSString *folder, NSString *name)
{
	NSString *base = name.stringByDeletingPathExtension, *extension = name.pathExtension;
	if (!base.length) { // ".txt" is a name without an extension
		base = name;
		extension = @"";
	}
	for (int n = 0; n < 1000; n++) {
		NSString *file = n ? [NSString stringWithFormat:@"%@ (%d)", base, n] : base;
		if (extension.length)
			file = [file stringByAppendingPathExtension:extension];
		NSString *path = [folder stringByAppendingPathComponent:file];
		int fd = open(path.fileSystemRepresentation, O_WRONLY | O_CREAT | O_EXCL, 0666);
		if (fd >= 0) {
			close(fd);
			return path;
		}
		if (errno != EEXIST) {
			log_line([NSString stringWithFormat:@"can't create %@: %s", path, strerror(errno)]);
			return nil;
		}
	}
	log_line([NSString stringWithFormat:@"no free name for %@ in %@", name, folder]);
	return nil;
}

- (void)documentPicker:(UIDocumentPickerViewController *)controller didPickDocumentsAtURLs:(NSArray<NSURL *> *)urls
{
	if (kind == SHELL_PICK_CREATE) {
		NSURL *folder = urls.firstObject;
		uint64_t token = folder ? hold(folder) : 0;
		NSString *path = folder ? create(folder.path, name) : nil;
		if (!path) {
			shell_release(token);
			answer(self, NULL, 0, @"failed");
			return;
		}
		answer(self, &(struct shell_picked){path.fileSystemRepresentation, token}, 1, @"picked 1");
		return;
	}
	struct shell_picked *files = calloc(urls.count + 1, sizeof(*files));
	if (!files)
		abort();
	for (NSUInteger i = 0; i < urls.count; i++)
		files[i] = (struct shell_picked){urls[i].fileSystemRepresentation, hold(urls[i])};
	answer(self, files, (int)urls.count, [NSString stringWithFormat:@"picked %lu", (unsigned long)urls.count]);
	free(files);
}

- (void)documentPickerWasCancelled:(UIDocumentPickerViewController *)controller
{
	answer(self, NULL, 0, @"cancel");
}

// taken down with what presented it, or before it showed: no delegate call came
- (void)dealloc
{
	answer(self, NULL, 0, @"gone");
}
@end

static NSArray<UTType *> *content_types(const char *const *mimes, int n)
{
	NSMutableArray<UTType *> *types = [NSMutableArray array];
	for (int i = 0; i < n; i++) {
		NSString *mime = mimes[i] ? [NSString stringWithUTF8String:mimes[i]].lowercaseString : nil;
		UTType *type = nil;
		if ([mime isEqualToString:@"*/*"]) {
			type = UTTypeItem;
		} else if ([mime hasSuffix:@"/*"]) {
			NSDictionary<NSString *, UTType *> *groups = @{@"image": UTTypeImage, @"audio": UTTypeAudio, @"video": UTTypeMovie,
			                                               @"text": UTTypeText};
			type = groups[[mime substringToIndex:mime.length - 2]] ?: UTTypeItem;
		} else if (mime) {
			type = [UTType typeWithMIMEType:mime];
			if (type.isDynamic) // iOS doesn't know the type: no file would match
				type = nil;
		}
		if (type)
			[types addObject:type];
	}
	return types.count ? types : @[UTTypeItem];
}

void shell_pick(struct atl_app *app, uint64_t request, enum shell_pick_kind kind, const char *const *mimes, int n_mimes,
                const char *name, bool multiple)
{
	@autoreleasepool {
		UIView *surface = (__bridge UIView *)ui_window_host_view(atl_app_window(app));
		NSArray<UTType *> *types = kind == SHELL_PICK_CREATE ? @[UTTypeFolder] : content_types(mimes, n_mimes);
		NSString *file_name = name ? [[NSString stringWithUTF8String:name] stringByReplacingOccurrencesOfString:@"/" withString:@"_"] : nil;
		dispatch_async(dispatch_get_main_queue(), ^{
			UIViewController *over = shell_presenter(surface);
			if (!over) {
				log_line(@"not shown: the app has no window");
				atl_upcall_shell_picked(request, NULL, 0);
				return;
			}
			ATLPicker *picker = [[ATLPicker alloc] initForOpeningContentTypes:types asCopy:NO];
			picker->request = request;
			picker->kind = kind;
			picker->name = file_name;
			picker.delegate = picker;
			picker.allowsMultipleSelection = multiple;
			[over presentViewController:picker animated:YES completion:^{
				log_line(@"shown");
			}];
		});
	}
}
