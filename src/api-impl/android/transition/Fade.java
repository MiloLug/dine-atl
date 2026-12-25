/* Portions Copyright (C) 2013 The Android Open Source Project, from core/java/android/transition/Fade.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.transition;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import com.android.internal.R;

public class Fade extends Visibility {
	public static final int IN = Visibility.MODE_IN;
	public static final int OUT = Visibility.MODE_OUT;

	public Fade() {}

	public Fade(int fadingMode) {
		setMode(fadingMode);
	}

	/* Copyright (C) 2013 The Android Open Source Project */
	public Fade(Context context, AttributeSet attrs) {
		super(context, attrs);
		TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.Fade);
		int fadingMode = a.getInt(R.styleable.Fade_fadingMode, getMode());
		setMode(fadingMode);
		a.recycle();
	}
}
