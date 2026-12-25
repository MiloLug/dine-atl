/* SPDX-License-Identifier: MIT */
#import <Foundation/Foundation.h>
#import <UniformTypeIdentifiers/UniformTypeIdentifiers.h>

#include <stdlib.h>
#include <string.h>

#include "src/slots/shell.h"

bool shell_mime_of(const char *path, char **mime)
{
	@autoreleasepool {
		NSString *extension = [@(path) pathExtension];
		UTType *type = extension.length ? [UTType typeWithFilenameExtension:extension] : nil;
		NSString *preferred = type.preferredMIMEType;
		*mime = preferred ? strdup(preferred.UTF8String) : NULL;
	}
	return true;
}
