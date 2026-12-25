/* Portions Copyright (C) 2013 The Android Open Source Project, from core/java/android/transition/Visibility.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.transition;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import com.android.internal.R;

public abstract class Visibility extends Transition {
	public static final int MODE_IN = 0x1;
	public static final int MODE_OUT = 0x2;

	private int mode = MODE_IN | MODE_OUT;

	public Visibility() {}

	/* Copyright (C) 2013 The Android Open Source Project */
	public Visibility(Context context, AttributeSet attrs) {
		super(context, attrs);
		TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.VisibilityTransition);
		int mode = a.getInt(R.styleable.VisibilityTransition_transitionVisibilityMode, 0);
		a.recycle();
		if (mode != 0) {
			setMode(mode);
		}
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	public void setMode(int mode) {
		if ((mode & ~(MODE_IN | MODE_OUT)) != 0) {
			throw new IllegalArgumentException("Only MODE_IN and MODE_OUT flags are allowed");
		}
		this.mode = mode;
	}

	public int getMode() {
		return mode;
	}
}
