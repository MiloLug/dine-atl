/* SPDX-License-Identifier: MIT */
#import <UIKit/UIKit.h>
#import <objc/runtime.h>

#include <stdio.h>

#include "src/slots/ui.h"
#include "src/shared/gravity.h"
#include "src/shared/nav.h"
#include "src/shared/upcall.h"

#include "../records/records.h"
#import "queue.h"
#import "toast.h"

/* A Toast's text as a glass capsule in a window of its own above the alerts, as Android shows
 * toasts over dialogs: it takes no touches and never becomes key. One capsule per app surface. */

@interface ATLToastWindow : UIWindow
@end

@implementation ATLToastWindow
- (BOOL)canBecomeKeyWindow
{
	return NO;
}
@end

/* The bars stay as the app has them: UIKit asks the topmost window that is shown, and shows the status bar for one without a controller. */
@interface ATLToastController : UIViewController
@property(nonatomic, weak) UIWindow *under;
@end

@implementation ATLToastController
- (UIViewController *)shown
{
	UIViewController *top = _under.rootViewController;
	for (UIViewController *next = top.presentedViewController; next && !next.isBeingDismissed && next.modalPresentationStyle == UIModalPresentationFullScreen;
	     next = next.presentedViewController)
		top = next;
	return top;
}

- (UIStatusBarStyle)preferredStatusBarStyle
{
	return self.shown.preferredStatusBarStyle;
}

- (BOOL)prefersStatusBarHidden
{
	return self.shown.prefersStatusBarHidden;
}

- (BOOL)prefersHomeIndicatorAutoHidden
{
	return self.shown.prefersHomeIndicatorAutoHidden;
}

- (UIRectEdge)preferredScreenEdgesDeferringSystemGestures
{
	return self.shown.preferredScreenEdgesDeferringSystemGestures;
}
@end

static const void *capsule_key = &capsule_key;

static NSMapTable<UIWindowScene *, ATLToastWindow *> *toast_windows(void)
{
	static NSMapTable<UIWindowScene *, ATLToastWindow *> *windows;
	if (!windows)
		windows = [NSMapTable weakToStrongObjectsMapTable];
	return windows;
}

static void bars_changed(UIWindow *toasts)
{
	UIViewController *controller = toasts.rootViewController;
	[controller setNeedsStatusBarAppearanceUpdate];
	[controller setNeedsUpdateOfHomeIndicatorAutoHidden];
	[controller setNeedsUpdateOfScreenEdgesDeferringSystemGestures];
}

static ATLToastWindow *toast_window(UIWindowScene *scene)
{
	ATLToastWindow *window = [toast_windows() objectForKey:scene];
	if (!window) {
		window = [[ATLToastWindow alloc] initWithWindowScene:scene];
		window.windowLevel = UIWindowLevelAlert + 1;
		window.userInteractionEnabled = NO;
		window.backgroundColor = UIColor.clearColor;
		window.rootViewController = [ATLToastController new];
		[toast_windows() setObject:window forKey:scene];
	}
	return window;
}

static void capsule_remove(UIVisualEffectView *capsule)
{
	UIWindow *toasts = capsule.window;
	[capsule removeFromSuperview];
	for (UIView *view in toasts.subviews) {
		if ([view isKindOfClass:[UIVisualEffectView class]])
			return;
	}
	toasts.hidden = YES;
}

static UIVisualEffectView *capsule_new(void)
{
	UIVisualEffect *effect;
	if (@available(iOS 26, *))
		effect = [UIGlassEffect effectWithStyle:UIGlassEffectStyleRegular];
	else
		effect = [UIBlurEffect effectWithStyle:UIBlurEffectStyleSystemMaterial];
	UIVisualEffectView *capsule = [[UIVisualEffectView alloc] initWithEffect:effect];
	capsule.clipsToBounds = YES;
	UILabel *label = [[UILabel alloc] init];
	label.font = [UIFont preferredFontForTextStyle:UIFontTextStyleSubheadline];
	label.adjustsFontForContentSizeCategory = YES;
	label.numberOfLines = 0;
	label.textAlignment = NSTextAlignmentCenter;
	label.tag = 1;
	[capsule.contentView addSubview:label];
	capsule.isAccessibilityElement = NO;
	return capsule;
}

void ui_toast_show(struct ui_window *window, const char *text, int gravity, int x, int y)
{
	CGFloat scale = atl_screen_get()->density_dpi / 160.;
	@autoreleasepool {
		UIView *surface = uikit_surface(window);
		NSString *string = @(text);
		struct atl_app *app = window->app;
		uikit_enqueue(app, ^{
			UIWindowScene *scene = surface.window.windowScene;
			if (!scene || atl_app_has_ended(app))
				return;
			ATLToastWindow *toasts = toast_window(scene);
			UIVisualEffectView *capsule = objc_getAssociatedObject(surface, capsule_key);
			if (!capsule) {
				capsule = capsule_new();
				objc_setAssociatedObject(surface, capsule_key, capsule, OBJC_ASSOCIATION_RETAIN_NONATOMIC);
			}
			UILabel *label = [capsule.contentView viewWithTag:1];
			label.text = string;
			capsule.accessibilityLabel = string;
			// the surface's frame in the toast window, within its safe area
			CGRect area = [surface convertRect:UIEdgeInsetsInsetRect(surface.bounds, surface.safeAreaInsets) toView:toasts];
			CGFloat margin = 16;
			CGSize text_size = [label sizeThatFits:CGSizeMake(area.size.width - 4 * margin, CGFLOAT_MAX)];
			CGSize size = CGSizeMake(text_size.width + 2 * margin, text_size.height + margin);
			capsule.layer.cornerRadius = MIN(size.height / 2, 22);
			// the shared Gravity.apply and applyDisplay in the safe area, in px as the toast's offsets are:
			// FILL stretches the capsule, an offset past the area's edge stays inside it
			struct atl_window_frame area_px = {0, 0, lround(area.size.width * scale), lround(area.size.height * scale)};
			struct atl_window_frame placed = atl_gravity_place(gravity, lround(size.width * scale), lround(size.height * scale), x, y, &area_px, &area_px);
			capsule.frame = CGRectMake(CGRectGetMinX(area) + placed.left / scale, CGRectGetMinY(area) + placed.top / scale, placed.width / scale,
			                           placed.height / scale);
			label.frame = CGRectMake(margin, margin / 2, capsule.frame.size.width - 2 * margin, text_size.height);
			if (capsule.superview != toasts) {
				capsule.alpha = 0;
				[toasts addSubview:capsule];
			}
			((ATLToastController *)toasts.rootViewController).under = surface.window;
			toasts.hidden = NO;
			bars_changed(toasts);
			[UIView animateWithDuration:0.2 animations:^{
				capsule.alpha = 1;
			} completion:^(BOOL finished) {
#ifdef ATL_TEST_HOOKS
				if (finished) {
					printf("toast: shown \"%s\"\n", string.UTF8String);
					fflush(stdout);
				}
#endif
			}];
			UIAccessibilityPostNotification(UIAccessibilityAnnouncementNotification, string);
		});
	}
}

void uikit_toast_frame_changed(UIView *surface)
{
	UIWindowScene *scene = surface.window.windowScene;
	if (scene)
		bars_changed([toast_windows() objectForKey:scene]);
}

void uikit_toast_surface_closed(UIView *surface)
{
	UIVisualEffectView *capsule = objc_getAssociatedObject(surface, capsule_key);
#ifdef ATL_TEST_HOOKS
	if (capsule.superview) {
		printf("toast: gone with its window\n");
		fflush(stdout);
	}
#endif
	capsule_remove(capsule);
	objc_setAssociatedObject(surface, capsule_key, nil, OBJC_ASSOCIATION_RETAIN_NONATOMIC);
}

void ui_toast_hide(struct ui_window *window)
{
	@autoreleasepool {
		UIView *surface = uikit_surface(window);
		uikit_enqueue(window->app, ^{
			UIVisualEffectView *capsule = surface ? objc_getAssociatedObject(surface, capsule_key) : nil;
			if (!capsule || !capsule.superview)
				return;
			[UIView animateWithDuration:0.2 animations:^{
				capsule.alpha = 0;
			} completion:^(BOOL finished) {
				if (capsule.alpha != 0)
					return;
				capsule_remove(capsule);
#ifdef ATL_TEST_HOOKS
				printf("toast: hidden\n");
				fflush(stdout);
#endif
			}];
		});
	}
}
