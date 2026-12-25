/*
 * SPDX-License-Identifier: MIT AND Apache-2.0
 * Portions Copyright (C) 2009 The Android Open Source Project, from
 * core/java/android/view/accessibility/AccessibilityManager.java at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md.
 */

package android.view.accessibility;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Handler;

import java.util.Collections;
import java.util.List;

/** Answers for a system without any accessibility service. */
public class AccessibilityManager {
	/* Copyright (C) 2009 The Android Open Source Project */
	/** Flag for {@link #getRecommendedTimeoutMillis}: the UI holds icons. */
	public static final int FLAG_CONTENT_ICONS = 1;
	/** Flag for {@link #getRecommendedTimeoutMillis}: the UI holds text. */
	public static final int FLAG_CONTENT_TEXT = 2;
	/** Flag for {@link #getRecommendedTimeoutMillis}: the UI holds controls. */
	public static final int FLAG_CONTENT_CONTROLS = 4;

	/** Hears when accessibility goes on or off. */
	public interface AccessibilityStateChangeListener {
		void onAccessibilityStateChanged(boolean enabled);
	}

	/** Hears when touch exploration goes on or off. */
	public interface TouchExplorationStateChangeListener {
		void onTouchExplorationStateChanged(boolean enabled);
	}

	public boolean isEnabled() {
		return false;
	}

	public boolean isTouchExplorationEnabled() {
		return false;
	}

	/** Does nothing: only an enabled service hears events, and AOSP's callers ask {@link #isEnabled} first. */
	public void interrupt() {
	}

	/** Returns the installed services, of which there are none. */
	public List getInstalledAccessibilityServiceList() {
		return Collections.emptyList();
	}

	/** Returns the enabled services with a feedback type, of which there are none. */
	public List getEnabledAccessibilityServiceList(int feedbackTypeFlags) {
		return Collections.emptyList();
	}

	/** Returns the longer of the app's timeout and the user's, which is 0 here. */
	public int getRecommendedTimeoutMillis(int originalTimeout, int uiContentFlags) {
		return uiContentFlags != 0 ? Math.max(originalTimeout, 0) : originalTimeout;
	}

	/** The state never changes, so the listener is never called and isn't kept. */
	public boolean addAccessibilityStateChangeListener(@NonNull AccessibilityStateChangeListener listener) {
		return true;
	}

	/** See {@link #addAccessibilityStateChangeListener(AccessibilityStateChangeListener)}. */
	public void addAccessibilityStateChangeListener(@NonNull AccessibilityStateChangeListener listener,
	                                                @Nullable Handler handler) {
	}

	public boolean removeAccessibilityStateChangeListener(@NonNull AccessibilityStateChangeListener listener) {
		return true;
	}

	/** See {@link #addAccessibilityStateChangeListener(AccessibilityStateChangeListener)}. */
	public boolean addTouchExplorationStateChangeListener(@NonNull TouchExplorationStateChangeListener listener) {
		return true;
	}

	/** See {@link #addAccessibilityStateChangeListener(AccessibilityStateChangeListener)}. */
	public void addTouchExplorationStateChangeListener(@NonNull TouchExplorationStateChangeListener listener,
	                                                   @Nullable Handler handler) {
	}

	public boolean removeTouchExplorationStateChangeListener(@NonNull TouchExplorationStateChangeListener listener) {
		return true;
	}
}
