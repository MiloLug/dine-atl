/* Portions Copyright (C) 2013 The Android Open Source Project, from core/java/android/transition/ChangeBounds.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.transition;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import com.android.internal.R;

public class ChangeBounds extends Transition {
	private boolean resizeClip;

	public ChangeBounds() {}

	/* Copyright (C) 2013 The Android Open Source Project */
	public ChangeBounds(Context context, AttributeSet attrs) {
		super(context, attrs);
		TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.ChangeBounds);
		boolean resizeClip = a.getBoolean(R.styleable.ChangeBounds_resizeClip, false);
		a.recycle();
		setResizeClip(resizeClip);
	}

	public void setResizeClip(boolean resizeClip) {
		this.resizeClip = resizeClip;
	}

	public boolean getResizeClip() {
		return resizeClip;
	}
}
