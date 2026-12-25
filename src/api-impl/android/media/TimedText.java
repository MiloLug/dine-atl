/*
 * Portions Copyright (C) 2011 The Android Open Source Project, from
 * media/java/android/media/TimedText.java at android-16.0.0_r4, Apache License 2.0; see
 * licensing/AOSP.md.
 */
package android.media;

import android.graphics.Rect;

/** What MediaPlayer's OnTimedTextListener names; none is made, as no source gives timed text. */
public final class TimedText {
	/* Copyright (C) 2011 The Android Open Source Project */
	private Rect mTextBounds = null;
	private String mTextChars = null;

	private TimedText() {
	}

	public String getText() {
		return mTextChars;
	}

	public Rect getBounds() {
		return mTextBounds;
	}
}
