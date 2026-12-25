/*
 * SPDX-License-Identifier: MIT AND Apache-2.0
 *
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/view/ViewRootImpl.java at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md.
 */

package android.view;

import android.atl.ATLLoadedApp;
import android.content.Context;
import android.graphics.Rect;

import java.util.Set;

/**
 * ViewRootImpl's input stages: touch mode, and the way of a key. src/shared/input.c calls them with a
 * window's root; each returns whether the app took the event. The state is the app's.
 */
public final class ATLInput {
	private ATLInput() {}

	static boolean touch(View root, MotionEvent event) {
		int action = event.getActionMasked();
		if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_SCROLL)
			ensureTouchMode(event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN), root);
		Window.Callback callback = callbackOf(root);
		if (callback != null && event.isTouchEvent())
			return callback.dispatchTouchEvent(event);
		return event.isTouchEvent() ? root.dispatchTouchEvent(event) : root.dispatchGenericMotionEvent(event);
	}

	/** An event that comes later than the state it was made for: a root that has gone gets nothing. */
	static boolean touchPosted(View root, MotionEvent event) {
		return root.isAttachedToWindow() && touch(root, event);
	}

	private static Window.Callback callbackOf(View root) {
		return root.decor_window != null ? root.decor_window.getCallback() : null;
	}

	static boolean isInTouchMode(Context context) {
		return context.atl_process_app().touch_mode;
	}

	/** Sets the mode alone, for Instrumentation. */
	public static void setInTouchMode(ATLLoadedApp app, boolean inTouchMode) {
		app.touch_mode = inTouchMode;
	}

	/** Returns whether the focus changed with the mode. */
	static boolean ensureTouchMode(boolean inTouchMode, View root) {
		ATLLoadedApp app = root.getContext().atl_process_app();
		if (app.touch_mode == inTouchMode)
			return false;
		app.touch_mode = inTouchMode;
		root.getViewTreeObserver().dispatchOnTouchModeChanged(inTouchMode);
		return inTouchMode ? enterTouchMode(root) : leaveTouchMode(root);
	}

	/* Copyright (C) 2006 The Android Open Source Project: enterTouchMode to leaveTouchMode */
	private static boolean enterTouchMode(View root) {
		View focused = root.findFocus();
		if (focused == null || focused.isFocusableInTouchMode())
			return false;
		ViewGroup ancestor = findAncestorToTakeFocusInTouchMode(focused);
		if (ancestor != null)
			return ancestor.requestFocus();
		focused.clearFocusInternal(null, true, false);
		return true;
	}

	private static ViewGroup findAncestorToTakeFocusInTouchMode(View focused) {
		ViewParent parent = focused.getParent();
		while (parent instanceof ViewGroup) {
			ViewGroup group = (ViewGroup)parent;
			if (group.getDescendantFocusability() == ViewGroup.FOCUS_AFTER_DESCENDANTS && group.isFocusableInTouchMode())
				return group;
			parent = group.isRootNamespace() ? null : group.getParent();
		}
		return null;
	}

	private static boolean leaveTouchMode(View root) {
		View focused = root.findFocus();
		if (focused != null) {
			// a focused group keeps it unless it wants its children to have it first
			if (!(focused instanceof ViewGroup) || ((ViewGroup)focused).getDescendantFocusability() != ViewGroup.FOCUS_AFTER_DESCENDANTS)
				return false;
		}
		return root.restoreDefaultFocus();
	}

	/* Copyright (C) 2006 The Android Open Source Project: checkForLeavingTouchModeAndConsume and its key sets */
	private static boolean leavesTouchModeAndConsumes(View root, KeyEvent event) {
		if (!isInTouchMode(root.getContext()) || event.getAction() == KeyEvent.ACTION_UP || (event.getFlags() & KeyEvent.FLAG_KEEP_TOUCH_MODE) != 0)
			return false;
		if (isNavigationKey(event))
			return ensureTouchMode(false, root);
		if (event.getUnicodeChar() > 0)
			ensureTouchMode(false, root);
		return false;
	}

	private static boolean isNavigationKey(KeyEvent event) {
		switch (event.getKeyCode()) {
			case KeyEvent.KEYCODE_DPAD_LEFT:
			case KeyEvent.KEYCODE_DPAD_RIGHT:
			case KeyEvent.KEYCODE_DPAD_UP:
			case KeyEvent.KEYCODE_DPAD_DOWN:
			case KeyEvent.KEYCODE_DPAD_CENTER:
			case KeyEvent.KEYCODE_PAGE_UP:
			case KeyEvent.KEYCODE_PAGE_DOWN:
			case KeyEvent.KEYCODE_MOVE_HOME:
			case KeyEvent.KEYCODE_MOVE_END:
			case KeyEvent.KEYCODE_TAB:
			case KeyEvent.KEYCODE_SPACE:
			case KeyEvent.KEYCODE_ENTER:
				return true;
			default:
				return false;
		}
	}

	/** A key at an activity's window is the topmost focusable window's over it. */
	static boolean key(View root, KeyEvent event) {
		if (root.decor_window != null && root.decor_window.isActivity()) {
			Window over = Window.atlKeyWindow(root.getContext());
			if (over != null)
				root = over.getDecorView();
		}
		boolean handled = dispatch(root, event);
		return fallBack(root, event, handled) || handled;
	}

	private static boolean dispatch(View root, KeyEvent event) {
		return menuTakesBack(root, event) || root.dispatchKeyEventPreIme(event) || keyboardTakesBack(root, event) || dispatchPostIme(root, event);
	}

	private static boolean menuTakesBack(View root, KeyEvent event) {
		ATLLoadedApp app = root.getContext().atl_process_app();
		if (event.getKeyCode() != KeyEvent.KEYCODE_BACK || app.open_menu == null)
			return false;
		if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled())
			app.open_menu.dismiss();
		return true;
	}

	private static boolean keyboardTakesBack(View root, KeyEvent event) {
		if (event.getKeyCode() != KeyEvent.KEYCODE_BACK)
			return false;
		ATLLoadedApp app = root.getContext().atl_process_app();
		if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
			app.keyboard_took_back = app.input_method.atlHideKeyboard();
		boolean taken = app.keyboard_took_back;
		if (event.getAction() == KeyEvent.ACTION_UP)
			app.keyboard_took_back = false;
		return taken;
	}

	/** A key that a keyboard or an input connection makes, into the window of the view's root. */
	public static boolean dispatchKeyFromIme(View view, KeyEvent event) {
		return dispatchPostIme(view.getRootView(), event);
	}

	private static boolean dispatchPostIme(View root, KeyEvent event) {
		if (leavesTouchModeAndConsumes(root, event))
			return true;
		Window.Callback callback = callbackOf(root);
		if (callback != null ? callback.dispatchKeyEvent(event) : root.dispatchKeyEvent(event))
			return true;
		return event.getAction() == KeyEvent.ACTION_DOWN && moveFocus(root, event);
	}

	/* What Android's InputDispatcher does with a key nobody took: the character map's fallback follows
	 * each of its events, from its DOWN to its UP. */
	private static boolean fallBack(View root, KeyEvent event, boolean handled) {
		Set<Integer> falling_back = root.getContext().atl_process_app().keys_falling_back;
		int code = event.getKeyCode();
		if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
			falling_back.remove(code);
		boolean first = event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0 && !handled && (event.getFlags() & KeyEvent.FLAG_FALLBACK) == 0;
		if (!first && !falling_back.contains(code))
			return false;
		KeyCharacterMap.FallbackAction action = event.getKeyCharacterMap().getFallbackAction(code, event.getMetaState());
		if (action == null)
			return false;
		falling_back.add(code);
		if (event.getAction() == KeyEvent.ACTION_UP)
			falling_back.remove(code);
		KeyEvent fallback = KeyEvent.obtain(event.getDownTime(), event.getEventTime(), event.getAction(), action.keyCode, event.getRepeatCount(), action.metaState,
		    event.getDeviceId(), event.getScanCode(), event.getFlags() | KeyEvent.FLAG_FALLBACK, event.getSource(), null);
		action.recycle();
		return dispatch(root, fallback);
	}

	/* Copyright (C) 2006 The Android Open Source Project: performFocusNavigation */
	private static boolean moveFocus(View root, KeyEvent event) {
		int direction = focusDirection(event);
		if (direction == 0)
			return false;
		View focused = root.findFocus();
		if (focused == null)
			return root.restoreDefaultFocus();
		View next = focused.focusSearch(direction);
		if (next != null && next != focused) {
			Rect from = new Rect();
			focused.getFocusedRect(from);
			if (root instanceof ViewGroup) {
				((ViewGroup)root).offsetDescendantRectToMyCoords(focused, from);
				((ViewGroup)root).offsetRectIntoDescendantCoords(next, from);
			}
			return next.requestFocus(direction, from);
		}
		return false;
	}

	private static int focusDirection(KeyEvent event) {
		if (event.getKeyCode() == KeyEvent.KEYCODE_TAB && event.hasModifiers(KeyEvent.META_SHIFT_ON))
			return View.FOCUS_BACKWARD;
		if (!event.hasNoModifiers())
			return 0;
		switch (event.getKeyCode()) {
			case KeyEvent.KEYCODE_DPAD_LEFT:
				return View.FOCUS_LEFT;
			case KeyEvent.KEYCODE_DPAD_RIGHT:
				return View.FOCUS_RIGHT;
			case KeyEvent.KEYCODE_DPAD_UP:
				return View.FOCUS_UP;
			case KeyEvent.KEYCODE_DPAD_DOWN:
				return View.FOCUS_DOWN;
			case KeyEvent.KEYCODE_TAB:
				return View.FOCUS_FORWARD;
			default:
				return 0;
		}
	}
}
