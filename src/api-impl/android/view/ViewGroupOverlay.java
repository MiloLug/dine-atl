/*
 * SPDX-License-Identifier: MIT AND Apache-2.0
 * Portions Copyright (C) 2013 The Android Open Source Project, from core/java/android/view/ViewGroupOverlay.java and
 * ViewOverlay.java at android-17.0.0_r2, Apache License 2.0; see licensing/AOSP.md.
 */

package android.view;

import android.annotation.NonNull;

import java.util.ArrayList;

/** The overlay of a {@link ViewGroup}, which also takes views. */
public class ViewGroupOverlay extends ViewOverlay {
	private final ArrayList<View> views = new ArrayList<>();

	ViewGroupOverlay() {
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	/** Adds a view to the overlay. It leaves the parent it has. */
	public void add(@NonNull View view) {
		if (view == null) {
			throw new IllegalArgumentException("view must be non-null");
		}
		if (view.getParent() instanceof ViewGroup) {
			((ViewGroup)view.getParent()).removeView(view);
		}
		if (!views.contains(view)) {
			views.add(view);
		}
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	/** Removes the view from the overlay. */
	public void remove(@NonNull View view) {
		if (view == null) {
			throw new IllegalArgumentException("view must be non-null");
		}
		views.remove(view);
	}

	@Override
	public void clear() {
		super.clear();
		views.clear();
	}
}
