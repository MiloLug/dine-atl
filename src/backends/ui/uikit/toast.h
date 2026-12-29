/* SPDX-License-Identifier: MIT */
#ifndef UIKIT_TOAST_H
#define UIKIT_TOAST_H

#import <UIKit/UIKit.h>

/* UIKit's thread: an app surface closed; its toast, which lives in the toast window, goes too. */
void uikit_toast_surface_closed(UIView *surface);

/* UIKit's thread: the host has the app's new frame; a toast's window on top answers for the bars. */
void uikit_toast_frame_changed(UIView *surface);

#endif
