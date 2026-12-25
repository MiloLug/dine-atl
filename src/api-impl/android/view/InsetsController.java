/*
 * SPDX-License-Identifier: MIT AND Apache-2.0
 *
 * Portions Copyright (C) 2018 The Android Open Source Project, from
 * core/java/android/view/ViewRootImpl.java and ViewRootInsetsControllerHost.java at
 * android-11.0.0_r48, Apache License 2.0; see licensing/AOSP.md.
 */

package android.view;

import android.os.CancellationSignal;
import android.view.WindowInsets.Type;
import android.view.animation.Interpolator;
import android.view.inputmethod.InputMethodManager;

/** A window's bars: what the app asks for here, merged with its window flags and system UI flags. */
final class InsetsController implements WindowInsetsController {
	private final Window window;
	private int system_ui;
	private int hidden_types, hidden_by_flags;
	private int appearance, behavior;
	private boolean appearance_controlled, behavior_controlled;

	InsetsController(Window window) {
		this.window = window;
	}

	/* Copyright (C) 2018 The Android Open Source Project: controlInsetsForCompatibility and
	 * adjustLayoutParamsForCompatibility; the last of a flag change, hide() and show() decides */
	void setFlags(int systemUi, int windowFlags) {
		system_ui = systemUi;
		int by_flags = 0;
		int fullscreenFlags = WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN;
		boolean fullscreen = (windowFlags & fullscreenFlags) == WindowManager.LayoutParams.FLAG_FULLSCREEN;
		if (fullscreen || (systemUi & View.SYSTEM_UI_FLAG_FULLSCREEN) != 0)
			by_flags |= Type.statusBars();
		if ((systemUi & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) != 0)
			by_flags |= Type.navigationBars();
		hidden_types |= by_flags & ~hidden_by_flags;
		hidden_types &= ~(hidden_by_flags & ~by_flags);
		hidden_by_flags = by_flags;
	}

	boolean hides(int type) {
		return (hidden_types & type) != 0;
	}

	boolean immersive() {
		if (behavior_controlled)
			return behavior != BEHAVIOR_SHOW_BARS_BY_TOUCH;
		return (system_ui & (View.SYSTEM_UI_FLAG_IMMERSIVE | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)) != 0;
	}

	boolean lightStatusBar() {
		return (currentAppearance() & APPEARANCE_LIGHT_STATUS_BARS) != 0;
	}

	private int currentAppearance() {
		if (appearance_controlled)
			return appearance;
		int from_flags = 0;
		if ((system_ui & View.SYSTEM_UI_FLAG_LOW_PROFILE) != 0)
			from_flags |= APPEARANCE_LOW_PROFILE_BARS;
		if ((system_ui & View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) != 0)
			from_flags |= APPEARANCE_LIGHT_STATUS_BARS;
		if ((system_ui & View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) != 0)
			from_flags |= APPEARANCE_LIGHT_NAVIGATION_BARS;
		return from_flags;
	}

	@Override
	public void show(int types) {
		if ((types & Type.ime()) != 0) {
			View focus = window.getCurrentFocus();
			if (focus != null)
				InputMethodManager.atlOf(window.getContext()).showSoftInput(focus, 0);
		}
		hidden_types &= ~types;
		window.barsChanged();
	}

	@Override
	public void hide(int types) {
		if ((types & Type.ime()) != 0)
			InputMethodManager.atlOf(window.getContext()).hideSoftInputFromWindow(window.token, 0);
		hidden_types |= types & Type.systemBars();
		window.barsChanged();
	}

	@Override
	public void setSystemBarsAppearance(int appearance, int mask) {
		this.appearance = currentAppearance() & ~mask | appearance & mask;
		appearance_controlled = true;
		window.barsChanged();
	}

	@Override
	public int getSystemBarsAppearance() {
		return appearance_controlled ? appearance : 0;
	}

	@Override
	public void setSystemBarsBehavior(int behavior) {
		this.behavior = behavior;
		behavior_controlled = true;
		window.barsChanged();
	}

	@Override
	public int getSystemBarsBehavior() {
		return behavior_controlled ? behavior : BEHAVIOR_SHOW_BARS_BY_TOUCH;
	}

	/** Always canceled: the host moves the bars and the keyboard itself. */
	@Override
	public void controlWindowInsetsAnimation(int types, long durationMillis, Interpolator interpolator,
	                                         CancellationSignal cancellationSignal, WindowInsetsAnimationControlListener listener) {
		listener.onCancelled(null);
	}

	/** Called once, with no types: none can be controlled. */
	@Override
	public void addOnControllableInsetsChangedListener(OnControllableInsetsChangedListener listener) {
		listener.onControllableInsetsChanged(this, 0);
	}

	@Override
	public void removeOnControllableInsetsChangedListener(OnControllableInsetsChangedListener listener) {}

	@Override
	public void setCaptionInsetsHeight(int height) {}

	@Override
	public void setAnimationsDisabled(boolean disable) {}
}
