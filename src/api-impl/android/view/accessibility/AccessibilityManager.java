/*
 * Portions Copyright (C) 2009 The Android Open Source Project, from
 * core/java/android/view/accessibility/AccessibilityManager.java at android-security-10.0.0_r75,
 * Apache License 2.0; see doc/AOSP.md.
 */
package android.view.accessibility;

import java.util.ArrayList;
import java.util.List;

public class AccessibilityManager {

	/* Copyright (C) 2009 The Android Open Source Project */
	public static final int FLAG_CONTENT_ICONS = 1;
	public static final int FLAG_CONTENT_TEXT = 2;
	public static final int FLAG_CONTENT_CONTROLS = 4;

	// ATL has no "Time to take action" setting: both stay at Android's default
	private int mInteractiveUiTimeout = 0;
	private int mNonInteractiveUiTimeout = 0;

	public interface AccessibilityStateChangeListener {}

	public interface TouchExplorationStateChangeListener {}

	public boolean isTouchExplorationEnabled() { return false; }

	public boolean isEnabled() { return false; }

	/* Copyright (C) 2009 The Android Open Source Project */
	public int getRecommendedTimeoutMillis(int originalTimeout, int uiContentFlags) {
		boolean hasControls = (uiContentFlags & FLAG_CONTENT_CONTROLS) != 0;
		boolean hasIconsOrText = (uiContentFlags & FLAG_CONTENT_ICONS) != 0
		                      || (uiContentFlags & FLAG_CONTENT_TEXT) != 0;
		int recommendedTimeout = originalTimeout;
		if (hasControls) {
			recommendedTimeout = Math.max(recommendedTimeout, mInteractiveUiTimeout);
		}
		if (hasIconsOrText) {
			recommendedTimeout = Math.max(recommendedTimeout, mNonInteractiveUiTimeout);
		}
		return recommendedTimeout;
	}

	public List getEnabledAccessibilityServiceList(int feedbackTypeFlags) {
		return new ArrayList<>();
	}

	public boolean addAccessibilityStateChangeListener(AccessibilityStateChangeListener listener) {
		return false;
	}

	public boolean addTouchExplorationStateChangeListener(TouchExplorationStateChangeListener listener) {
		return false;
	}

	public boolean removeAccessibilityStateChangeListener(AccessibilityStateChangeListener listener) {
		return false;
	}

	public boolean removeTouchExplorationStateChangeListener(TouchExplorationStateChangeListener listener) {
		return false;
	}
}
