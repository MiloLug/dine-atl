/* SPDX-License-Identifier: MIT */
#import "presenter.h"

UIViewController *shell_presenter(UIView *surface)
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
