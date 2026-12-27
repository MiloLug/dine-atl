/* SPDX-License-Identifier: MIT */
#ifndef UIKIT_QUEUE_H
#define UIKIT_QUEUE_H

#import <UIKit/UIKit.h>

struct atl_app;
struct ui_window;

/* Any thread (apps build views off the main one): op runs on UIKit's thread after every op of app
 * queued before it, the views' and the dialogs' alike (view.m). app NULL (a view made on a thread of
 * no app) or an app whose last window closed: op goes to UIKit's thread at once. */
void uikit_enqueue(struct atl_app *app, dispatch_block_t op);
/* Any thread: the host's view for window, nil for a dialog's and once the window closed. An op of window
 * captures it. */
UIView *uikit_surface(struct ui_window *window);

#endif
