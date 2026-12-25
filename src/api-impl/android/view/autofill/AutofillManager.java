/*
 * SPDX-License-Identifier: MIT AND Apache-2.0
 * Portions Copyright (C) 2017 The Android Open Source Project, from
 * core/java/android/view/autofill/AutofillManager.java at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md.
 */

package android.view.autofill;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.graphics.Rect;
import android.view.View;

/** Answers for a system without an autofill service; no context hands one out. */
public final class AutofillManager {
	/* Copyright (C) 2017 The Android Open Source Project */
	/** Hears what the autofill UI does. */
	public abstract static class AutofillCallback {
		/** The input UI of a view was shown. */
		public static final int EVENT_INPUT_SHOWN = 1;
		/** The input UI of a view was hidden. */
		public static final int EVENT_INPUT_HIDDEN = 2;
		/** The input UI isn't shown, as autofill isn't available. */
		public static final int EVENT_INPUT_UNAVAILABLE = 3;

		public void onAutofillEvent(@NonNull View view, int event) {
		}

		public void onAutofillEvent(@NonNull View view, int virtualId, int event) {
		}
	}

	/** What an activity gives to autofill. */
	public interface AutofillClient {
	}

	AutofillManager() {
	}

	public boolean isEnabled() {
		return false;
	}

	public boolean isAutofillSupported() {
		return false;
	}

	public boolean hasEnabledAutofillServices() {
		return false;
	}

	public void requestAutofill(@NonNull View view) {
	}

	public void requestAutofill(@NonNull View view, int virtualId, @NonNull Rect absBounds) {
	}

	public void notifyViewEntered(@NonNull View view) {
	}

	public void notifyViewEntered(@NonNull View view, int virtualId, @NonNull Rect absBounds) {
	}

	public void notifyViewExited(@NonNull View view) {
	}

	public void notifyViewExited(@NonNull View view, int virtualId) {
	}

	public void notifyViewVisibilityChanged(@NonNull View view, boolean isVisible) {
	}

	public void notifyViewVisibilityChanged(@NonNull View view, int virtualId, boolean isVisible) {
	}

	public void notifyValueChanged(View view) {
	}

	public void notifyValueChanged(View view, int virtualId, AutofillValue value) {
	}

	public void notifyViewClicked(@NonNull View view) {
	}

	public void notifyViewClicked(@NonNull View view, int virtualId) {
	}

	public void commit() {
	}

	public void cancel() {
	}

	public void disableAutofillServices() {
	}

	/** Without a service no event comes, so the callback isn't kept. */
	public void registerCallback(@Nullable AutofillCallback callback) {
	}

	public void unregisterCallback(@Nullable AutofillCallback callback) {
	}
}
