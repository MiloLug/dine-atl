/* SPDX-License-Identifier: MIT */
#ifndef SHELL_IOS_PRESENTER_H
#define SHELL_IOS_PRESENTER_H

#import <UIKit/UIKit.h>

/* The controller to present over for the app's surface, on UIKit's thread: its container's, or what
 * that one presents on top; nil while the surface is in no window (the app isn't in front). */
UIViewController *shell_presenter(UIView *surface);

#endif
