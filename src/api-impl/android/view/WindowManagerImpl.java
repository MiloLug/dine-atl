/*
 * SPDX-License-Identifier: MIT AND Apache-2.0
 *
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/view/WindowManagerGlobal.java at android-security-10.0.0_r75, Apache License
 * 2.0; see licensing/AOSP.md.
 */

package android.view;

import android.content.Context;

/** Opens a {@link Window} for each added view; a view's window is its {@code decor_window}. */
public final class WindowManagerImpl implements WindowManager {
	private final Context context;
	private final Window parent_window;
	private final Display display = new Display();

	/** parentWindow: gives added windows its token, null for a context without a window. */
	public WindowManagerImpl(Context context, Window parentWindow) {
		this.context = context;
		parent_window = parentWindow;
	}

	/* Copyright (C) 2006 The Android Open Source Project: the checks of addView, updateViewLayout and removeView */
	private static WindowManager.LayoutParams checked(View view, ViewGroup.LayoutParams params) {
		checkView(view);
		if (!(params instanceof WindowManager.LayoutParams))
			throw new IllegalArgumentException("Params must be WindowManager.LayoutParams");
		return (WindowManager.LayoutParams)params;
	}

	private static void checkView(View view) {
		if (view == null)
			throw new IllegalArgumentException("view must not be null");
	}

	private static Window windowOf(View view) {
		if (view.decor_window == null)
			throw new IllegalArgumentException("View=" + view + " not attached to window manager");
		return view.decor_window;
	}

	@Override
	public void addView(View view, ViewGroup.LayoutParams params) {
		WindowManager.LayoutParams wparams = checked(view, params);
		if (view.decor_window != null)
			throw new IllegalStateException("View " + view + " has already been added to the window manager.");
		if (parent_window != null)
			parent_window.adjustLayoutParams(wparams);
		Window.atlAddView(context, view, wparams);
	}

	@Override
	public void updateViewLayout(View view, ViewGroup.LayoutParams params) {
		WindowManager.LayoutParams wparams = checked(view, params);
		Window window = windowOf(view);
		view.setLayoutParams(wparams);
		window.setAttributes(wparams);
	}

	@Override
	public void removeView(View view) {
		removeViewImmediate(view);
	}

	@Override
	public void removeViewImmediate(View view) {
		checkView(view);
		windowOf(view).atlRemoveView();
	}

	@Override
	public Display getDefaultDisplay() {
		return display;
	}
}
