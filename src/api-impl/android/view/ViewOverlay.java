/*
 * SPDX-License-Identifier: MIT AND Apache-2.0
 * Portions Copyright (C) 2013 The Android Open Source Project, from core/java/android/view/ViewOverlay.java at
 * android-17.0.0_r2, Apache License 2.0; see licensing/AOSP.md.
 */

package android.view;

import android.annotation.NonNull;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;

/** Keeps what an app puts over a view. {@code View} doesn't draw it yet. */
public class ViewOverlay {
	private final ArrayList<Drawable> drawables = new ArrayList<>();

	ViewOverlay() {
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	/**
	 * Adds a {@link Drawable} to the overlay. The bounds of the drawable are relative to the view.
	 */
	public void add(@NonNull Drawable drawable) {
		if (drawable == null) {
			throw new IllegalArgumentException("drawable must be non-null");
		}
		if (!drawables.contains(drawable)) {
			drawables.add(drawable);
		}
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	/** Removes the {@link Drawable} from the overlay. */
	public void remove(@NonNull Drawable drawable) {
		if (drawable == null) {
			throw new IllegalArgumentException("drawable must be non-null");
		}
		drawables.remove(drawable);
	}

	/** Removes everything from the overlay. */
	public void clear() {
		drawables.clear();
	}
}
