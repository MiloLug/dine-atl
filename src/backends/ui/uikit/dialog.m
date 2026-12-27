/* SPDX-License-Identifier: MIT */
#import <UIKit/UIKit.h>

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "src/shared/alert.h"
#include "src/shared/app_end.h"
#include "src/shared/upcall.h"
#include "src/shared/watchdog.h"
#include "src/slots/loop.h"
#include "src/slots/ui.h"

#include "../records/records.h"
#import "dialog.h"
#import "panel.h"
#import "queue.h"

/* Plain alerts as UIAlertControllers over the topmost presented view controller; items make an
 * action sheet. A panel alert is an ATLPanelView that view.m puts around its window's root. The ui
 * calls queue on the Android main thread with the views' changes, taps hop back through
 * loop_main_post. */

/* A dialog's UIKit side; UIKit's thread only once shown. The blocks hold it, so a tap on an alert
 * still dismissing after ui_dialog_free reads a NULL ref, not freed memory. The alert is built from
 * the model when it presents: changes queued after a show in the same batch are in it; a button that a
 * later one (onShow's) relabels or hides rebuilds it. */
@interface ATLDialog : NSObject {
@public
	struct atl_app *app;
	struct atl_ref *ref; // the Android main thread's, NULL once freed
	NSString *title, *message;
	NSArray<NSString *> *items;
	NSString *buttons[3]; // nil: none or hidden
	bool disabled[3];
	bool cancelable;
	bool panel;                    // an ATLPanelView, not a UIAlertController
	ATLPanelView *panelView;
	bool covered;                  // a newer window over the activities is shown: no controller
	bool wanted;                   // shown and not closed: an alert UIKit dismissed on a tap comes back
	bool presenting;               // a present is on its way: posted or waiting for a transition
	bool stale;                    // the model changed in a way the presented alert can't show
	UIAlertController *controller; // built and presenting, presented or dismissing
	UIAlertAction *actions[3];     // the controller's buttons
	int rank;                      // its place among the windows over the activities, the bottom 0 (view.m)
}
@end

@implementation ATLDialog
@end

// the actions' handlers hold the dialog: they go with the controller
static void forget_controller(ATLDialog *dialog)
{
	dialog->controller = nil;
	for (int i = 0; i < 3; i++)
		dialog->actions[i] = nil;
}

struct ui_dialog_state {
	void *dialog; // an ATLDialog, retained
	// Android main thread: the shown alert as changed since, for ui_dialog_chrome
	struct ui_alert alert;
	unsigned changes;
	struct {
		int avail_width, avail_height;
		unsigned changes;
		struct ui_chrome chrome;
	} measured;
};

/* Every alert of the process, for the order of the stack: UIKit's thread only. UIKit stacks the
 * controllers in the order they present, and the registry has its own: an alert goes in its place by
 * taking the ones above it down and presenting them again after it. */
static NSHashTable<ATLDialog *> *live_dialogs(void)
{
	static NSHashTable<ATLDialog *> *table;
	if (!table)
		table = [NSHashTable weakObjectsHashTable];
	return table;
}

// the alerts presented above a controller, bottom first: UIKit takes them down with the controller's child
static NSArray<ATLDialog *> *presented_above(UIViewController *controller)
{
	NSMutableArray<ATLDialog *> *above = [NSMutableArray array];
	for (UIViewController *up = controller.presentedViewController; up; up = up.presentedViewController) {
		for (ATLDialog *other in live_dialogs()) {
			if (other->controller == up)
				[above addObject:other];
		}
	}
	return above;
}

// the alerts of its app that the registry has above it and that are presented, bottom first
static NSArray<ATLDialog *> *uppers_of(ATLDialog *dialog)
{
	NSMutableArray<ATLDialog *> *uppers = [NSMutableArray array];
	for (ATLDialog *other in live_dialogs()) {
		if (other != dialog && other->app == dialog->app && other->controller.presentingViewController && other->rank > dialog->rank)
			[uppers addObject:other];
	}
	[uppers sortUsingComparator:^NSComparisonResult(ATLDialog *a, ATLDialog *b) {
		return a->rank < b->rank ? NSOrderedAscending : a->rank > b->rank ? NSOrderedDescending : NSOrderedSame;
	}];
	return uppers;
}

static ATLDialog *get_dialog(struct ui_window *window)
{
	return (__bridge ATLDialog *)window->dialog->dialog;
}

struct ui_window *ui_dialog_new(struct atl_app *app, struct atl_ref *dialog_ref)
{
	@autoreleasepool {
		ATLDialog *dialog = [ATLDialog new];
		dialog->app = app;
		dialog->ref = dialog_ref;
		struct ui_window *window = calloc(1, sizeof(*window));
		window->app = app;
		window->dialog = calloc(1, sizeof(*window->dialog));
		window->dialog->dialog = (void *)CFBridgingRetain(dialog);
		uikit_enqueue(app, ^{
			[live_dialogs() addObject:dialog];
		});
		return window;
	}
}

static void log_line(const char *line)
{
#ifdef ATL_TEST_HOOKS
	printf("dialog: %s\n", line);
	fflush(stdout);
#endif
}

#ifdef ATL_TEST_HOOKS
// the presented alert's title, and the one it is presented over: the order of stacked alerts shows in the lines
static void log_presented(ATLDialog *dialog)
{
	ATLDialog *under = nil;
	for (ATLDialog *other in live_dialogs()) {
		if (other->controller && other->controller == dialog->controller.presentingViewController)
			under = other;
	}
	if (under)
		printf("dialog: presented \"%s\" above \"%s\"\n", dialog->title.UTF8String ?: "", under->title.UTF8String ?: "");
	else
		printf("dialog: presented \"%s\"\n", dialog->title.UTF8String ?: "");
	fflush(stdout);
}
#else
static void log_presented(ATLDialog *dialog) {}
#endif

static void request_present(ATLDialog *dialog, bool animated);

struct answer {
	void *dialog; // an ATLDialog, retained
	int which;
};

// UIKit dismissed the alert on the tap: while the dialog stays drawn it comes back
static void give_answer(void *data)
{
	@autoreleasepool {
		struct answer *answer = data;
		ATLDialog *dialog = CFBridgingRelease(answer->dialog);
		if (dialog->ref && atl_upcall_dialog_result(dialog->ref, answer->which)) {
			uikit_enqueue(dialog->app, ^{
				if (dialog->wanted && !dialog->controller)
					request_present(dialog, false);
			});
		}
		free(answer);
	}
}

static void post_answer(ATLDialog *dialog, int which)
{
	struct answer *answer = malloc(sizeof(*answer));
	*answer = (struct answer){(void *)CFBridgingRetain(dialog), which};
	if (!atl_input_post(dialog->app, give_answer, answer)) {
		CFRelease(answer->dialog);
		free(answer);
	}
}

static UIAlertAction *action(ATLDialog *dialog, UIAlertController *controller, NSString *title, UIAlertActionStyle style, int which)
{
	__weak UIAlertController *weak_controller = controller;
	return [UIAlertAction actionWithTitle:title style:style handler:^(UIAlertAction *tapped) {
		// UIKit dismissed the alert before calling this; a newer one may be up already
		if (dialog->controller == weak_controller)
			forget_controller(dialog);
		log_line("closed");
		post_answer(dialog, which);
	}];
}

static UIAlertController *build(ATLDialog *dialog)
{
	UIAlertControllerStyle style = dialog->items.count ? UIAlertControllerStyleActionSheet : UIAlertControllerStyleAlert;
	UIAlertController *controller = [UIAlertController alertControllerWithTitle:dialog->title message:dialog->message preferredStyle:style];
	for (NSUInteger i = 0; i < dialog->items.count; i++)
		[controller addAction:action(dialog, controller, dialog->items[i], UIAlertActionStyleDefault, (int)i)];
	for (int i = 2; i >= 0; i--) { // Android's order: neutral, negative, positive
		dialog->actions[i] = nil;
		if (!dialog->buttons[i])
			continue;
		UIAlertAction *button = dialog->actions[i] = action(dialog, controller, dialog->buttons[i], UIAlertActionStyleDefault, -1 - i);
		button.enabled = !dialog->disabled[i];
		[controller addAction:button];
	}
	// a list or an alert without buttons is otherwise left only by Android's back
	bool add_cancel = dialog->cancelable && (dialog->items.count || (!dialog->buttons[0] && !dialog->buttons[1] && !dialog->buttons[2]));
	if (add_cancel)
		[controller addAction:action(dialog, controller, @"Cancel", UIAlertActionStyleCancel, UI_DIALOG_CANCEL)];
	return controller;
}

// of the window that holds the apps, which isn't always the key one: the host may show windows of its own above it
static UIViewController *top_controller(void)
{
	UIWindow *apps = nil;
	for (UIScene *scene in UIApplication.sharedApplication.connectedScenes) {
		if (![scene isKindOfClass:UIWindowScene.class])
			continue;
		for (UIWindow *window in ((UIWindowScene *)scene).windows) {
			if (window.windowLevel == UIWindowLevelNormal)
				apps = window;
		}
	}
	UIViewController *top = apps.rootViewController;
	while (top.presentedViewController && !top.presentedViewController.isBeingDismissed)
		top = top.presentedViewController;
	return top;
}

static void rebuild(ATLDialog *dialog);
static void dismiss_controller(ATLDialog *dialog);

/* UIKit's dismiss on a controller takes down its child and everything above it, whichever alerts
 * those are: they lose their controllers here, and present_again (bottom first) puts back the ones
 * still wanted once the dismissal is done. */
static NSArray<ATLDialog *> *forget_above(UIViewController *controller)
{
	NSArray<ATLDialog *> *above = presented_above(controller);
	for (ATLDialog *upper in above)
		forget_controller(upper);
	return above;
}

static void present_again(NSArray<ATLDialog *> *alerts)
{
	for (ATLDialog *alert in alerts) {
		if (alert->wanted && !alert->panel && !alert->covered)
			request_present(alert, false);
	}
}

// a controller that presents another leaves with that one: the alerts above go first, one dismiss, then it goes
static void take_down(UIAlertController *controller, bool animated, void (^done)(void))
{
	NSArray<ATLDialog *> *above = forget_above(controller);
	void (^finish)(void) = ^{
		if (done)
			done();
		present_again(above);
	};
	if (!controller.presentingViewController || controller.isBeingDismissed) {
		finish();
	} else if (controller.presentedViewController) {
		[controller dismissViewControllerAnimated:NO completion:^{
			[controller dismissViewControllerAnimated:animated completion:finish];
		}];
	} else {
		[controller dismissViewControllerAnimated:animated completion:finish];
	}
}

static void present(ATLDialog *dialog, bool animated)
{
	// closed before it could show, shown again meanwhile, or not a controller's now
	if (!dialog->wanted || dialog->controller || dialog->panel || dialog->covered || atl_app_has_ended(dialog->app)) {
		dialog->presenting = false;
		return;
	}
	UIViewController *top = top_controller();
	if (!top) {
		dialog->presenting = false;
		log_line("no view controller to present on");
		return;
	}
	// presenting while another presentation or dismissal animates fails
	id<UIViewControllerTransitionCoordinator> coordinator = top.transitionCoordinator;
	if (coordinator) {
		[coordinator animateAlongsideTransition:nil completion:^(id<UIViewControllerTransitionCoordinatorContext> context) {
			present(dialog, animated);
		}];
		return;
	}
	/* The registry's order: the presented alerts it has above this one go first and come back after it;
	 * the dismissal from the lowest one's presenter takes down everything above that one. */
	NSArray<ATLDialog *> *uppers = uppers_of(dialog);
	if (uppers.count) {
		UIViewController *presenter = uppers.firstObject->controller.presentingViewController;
		NSArray<ATLDialog *> *above = forget_above(presenter);
		[presenter dismissViewControllerAnimated:NO completion:^{
			present(dialog, animated);
			present_again(above);
		}];
		return;
	}
	dialog->presenting = false;
	dialog->stale = false;
	UIAlertController *controller = dialog->controller = build(dialog);
	controller.popoverPresentationController.sourceView = top.view;
	controller.popoverPresentationController.sourceRect = CGRectMake(CGRectGetMidX(top.view.bounds), CGRectGetMidY(top.view.bounds), 0, 0);
	[top presentViewController:controller animated:animated completion:^{
		log_presented(dialog);
		if (dialog->controller != controller)
			return;
		if (atl_app_has_ended(dialog->app)) // it ended while UIKit brought the alert up
			dismiss_controller(dialog);
		else if (dialog->stale)
			rebuild(dialog);
	}];
}

// after the queued batch, so changes queued with the show are in the alert
static void request_present(ATLDialog *dialog, bool animated)
{
	if (dialog->presenting)
		return;
	dialog->presenting = true;
	dispatch_async(dispatch_get_main_queue(), ^{
		present(dialog, animated);
	});
}

// a presented alert can't change its actions' titles or drop one: a new one replaces it
static void rebuild(ATLDialog *dialog)
{
	UIAlertController *old = dialog->controller;
	forget_controller(dialog);
	take_down(old, false, ^{
		request_present(dialog, false);
	});
}

static NSString *string(const char *chars)
{
	return chars ? [NSString stringWithUTF8String:chars] : nil;
}

// UIKit's thread: a controller that shows no more goes without an answer
static void dismiss_controller(ATLDialog *dialog)
{
	UIAlertController *controller = dialog->controller;
	forget_controller(dialog);
	if (controller.presentingViewController && !controller.isBeingDismissed)
		take_down(controller, false, nil);
}

void uikit_dialogs_app_ending(struct atl_app *app)
{
	for (ATLDialog *dialog in live_dialogs().allObjects) {
		if (dialog->app != app)
			continue;
		dialog->wanted = false;
		if (dialog->controller && !dialog->controller.isBeingPresented) { // else the present's completion does it
			log_line("gone with its app");
			dismiss_controller(dialog);
		}
	}
}

static void show_panel(struct ui_window *window, const struct ui_alert *alert)
{
	ATLDialog *dialog = get_dialog(window);
	struct ui_alert *copy = malloc(sizeof(*copy));
	atl_alert_copy(copy, alert);
	uikit_enqueue(window->app, ^{
		dialog->panel = true;
		dialog->wanted = true;
		dismiss_controller(dialog);
		if (!dialog->panelView) {
			dialog->panelView = [ATLPanelView new];
			dialog->panelView.action = ^(int which) {
				post_answer(dialog, which);
			};
		}
		[dialog->panelView atlSetAlert:copy];
		atl_alert_clear(copy);
		free(copy);
	});
}

void ui_dialog_show(struct ui_window *window, const struct ui_alert *alert)
{
	struct ui_dialog_state *state = window->dialog;
	atl_alert_clear(&state->alert);
	atl_alert_copy(&state->alert, alert);
	state->changes++;
	if (alert->panel) {
		@autoreleasepool {
			show_panel(window, alert);
		}
		return;
	}
	@autoreleasepool {
		ATLDialog *dialog = get_dialog(window);
		NSString *title = string(alert->title);
		NSString *message = string(alert->message);
		NSMutableArray<NSString *> *items = [NSMutableArray array];
		for (int i = 0; i < alert->n_items; i++)
			[items addObject:string(alert->items[i]) ?: @""];
		NSMutableArray *buttons = [NSMutableArray array];
		struct {
			bool disabled[3];
		} flags; // a block can't capture an array itself
		for (int i = 0; i < 3; i++) {
			[buttons addObject:string(alert->buttons[i]) ?: NSNull.null];
			flags.disabled[i] = alert->disabled[i];
		}
		bool cancelable = alert->cancelable;
		uikit_enqueue(window->app, ^{
			dialog->title = title;
			dialog->message = message;
			dialog->items = items;
			for (int i = 0; i < 3; i++) {
				dialog->buttons[i] = buttons[i] != NSNull.null ? buttons[i] : nil;
				dialog->disabled[i] = flags.disabled[i];
			}
			dialog->cancelable = cancelable;
			dialog->panel = false;
			dialog->wanted = true;
			UIAlertController *controller = dialog->controller;
			if (!controller)
				request_present(dialog, true);
			else if (controller.isBeingPresented) // rebuilt once presented
				dialog->stale = true;
			else if (!controller.isBeingDismissed) // still up: the new content replaces it
				rebuild(dialog);
		});
	}
}

void ui_dialog_set_button(struct ui_window *window, int which, const char *label_chars, bool enabled)
{
	int i = -1 - which;
	atl_alert_set_button(&window->dialog->alert, which, label_chars, enabled);
	window->dialog->changes++;
	@autoreleasepool {
		ATLDialog *dialog = get_dialog(window);
		NSString *label = string(label_chars);
		uikit_enqueue(window->app, ^{
			bool relabeled = (label == nil) != (dialog->buttons[i] == nil) || (label && ![label isEqualToString:dialog->buttons[i]]);
			dialog->buttons[i] = label;
			dialog->disabled[i] = !enabled;
			if (dialog->panel) {
				[dialog->panelView atlSetButton:i label:label enabled:enabled];
				return;
			}
			UIAlertController *controller = dialog->controller;
			if (!controller || controller.isBeingDismissed) // the model is what a present builds from
				return;
			dialog->actions[i].enabled = enabled;
			if (!relabeled)
				return;
			if (controller.isBeingPresented || !controller.presentingViewController)
				dialog->stale = true; // rebuilt once presented
			else
				rebuild(dialog);
		});
	}
}

void ui_dialog_close(struct ui_window *window)
{
	@autoreleasepool {
		ATLDialog *dialog = get_dialog(window);
		uikit_enqueue(window->app, ^{
			dialog->wanted = false;
			UIAlertController *controller = dialog->controller;
			if (!controller) // a tap closed it already, or it never showed
				return;
			forget_controller(dialog);
			// dialog 2 may be up already: dismiss only this one, and only while it is presented
			if (controller.presentingViewController && !controller.isBeingDismissed) {
				take_down(controller, true, ^{
					log_line("closed");
				});
			}
		});
	}
}

void ui_dialog_free(struct ui_window *window)
{
	@autoreleasepool {
		ATLDialog *dialog = CFBridgingRelease(window->dialog->dialog);
		struct atl_app *app = window->app;
		records_observations_orphan(window);
		atl_alert_clear(&window->dialog->alert);
		free(window->dialog);
		free(window);
		atl_ref_free(dialog->ref);
		dialog->ref = NULL;
		uikit_enqueue(app, ^{
			dialog->wanted = false;
			forget_controller(dialog);
			dialog->panelView.action = nil; // it holds the dialog
			dialog->panelView = nil;
		});
	}
}

void ui_dialog_set_cancel_on_touch_outside(struct ui_window *dialog, bool cancel) {}

void ui_dialog_set_progress(struct ui_window *window, int value, int max, bool indeterminate)
{
	if (atl_alert_set_progress(&window->dialog->alert, value, max, indeterminate)) // a spinner in place of the bar, or back
		window->dialog->changes++;
	@autoreleasepool {
		ATLDialog *dialog = get_dialog(window);
		uikit_enqueue(window->app, ^{
			[dialog->panelView atlSetProgress:value max:max indeterminate:indeterminate];
		});
	}
}

static CGFloat scale(void)
{
	return atl_screen_get()->density_dpi / 160.;
}

// measured on a panel of its own, as text is: the shown one may still wait for queued changes
void ui_dialog_chrome(struct ui_window *window, int avail_width, int avail_height, struct ui_chrome *chrome)
{
	struct ui_dialog_state *state = window->dialog;
	if (state->measured.changes == state->changes && state->measured.avail_width == avail_width && state->measured.avail_height == avail_height) {
		*chrome = state->measured.chrome;
		return;
	}
	CGFloat s = scale();
	CGFloat width = panel_width(avail_width / s), max_height = avail_height / s - 2 * panel_margin;
	const struct ui_alert *alert = &state->alert;
	__block CGFloat header, footer;
	@autoreleasepool {
		dispatch_sync(dispatch_get_main_queue(), ^{
			static ATLPanelView *scratch;
			if (!scratch)
				scratch = [ATLPanelView new];
			[scratch atlSetAlert:alert];
			footer = [scratch atlFooterHeightForWidth:width];
			header = [scratch atlHeaderHeightForWidth:width cap:atl_alert_header_cap(max_height, footer, alert->content)];
		});
	}
	*chrome = (struct ui_chrome){
		.width = round(width * s),
		.max_height = round(max_height * s),
		.left = round(panel_side * s),
		.top = ceil(header * s),
		.right = round(panel_side * s),
		.bottom = ceil(footer * s),
	};
	state->measured.avail_width = avail_width;
	state->measured.avail_height = avail_height;
	state->measured.changes = state->changes;
	state->measured.chrome = *chrome;
}

ATLDialog *uikit_dialog_of(struct ui_window *window)
{
	return get_dialog(window);
}

UIView *uikit_dialog_panel(ATLDialog *dialog)
{
	return dialog->panel ? dialog->panelView : nil;
}

void uikit_dialog_set_covered(ATLDialog *dialog, bool covered)
{
	if (dialog->covered == covered)
		return;
	dialog->covered = covered;
	if (covered)
		dismiss_controller(dialog);
	else if (dialog->wanted && !dialog->panel && !dialog->controller)
		request_present(dialog, false);
}

void uikit_dialog_set_rank(ATLDialog *dialog, int rank)
{
	dialog->rank = rank;
}
