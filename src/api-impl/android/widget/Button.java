/* SPDX-License-Identifier: MIT */

package android.widget;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;

import com.android.internal.R;

/** A text view shown by one of the toolkit's native controls. */
public class Button extends TextView {
	/** The values of enum ui_button. */
	static final int KIND_PUSH = 0;
	static final int KIND_TOGGLE = 1;
	static final int KIND_CHECK = 2;
	static final int KIND_RADIO = 3;
	static final int KIND_SWITCH = 4;

	public Button(Context context) {
		this(context, null);
	}

	public Button(Context context, AttributeSet attrs) {
		// buttonStyle would put a theme's background over the native look
		this(context, attrs, 0);
	}

	public Button(Context context, AttributeSet attrs, int defStyleAttr) {
		this(context, attrs, defStyleAttr, 0);
	}

	public Button(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		super(context, attrs, defStyleAttr, defStyleRes);
		TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.View, defStyleAttr, defStyleRes);
		if (!a.hasValue(R.styleable.View_clickable))
			setClickable(true);
		if (!a.hasValue(R.styleable.View_focusable))
			setFocusable(true);
		a.recycle();
	}

	/** Runs inside View's constructor: it may depend on nothing but the class. */
	int buttonKind() {
		return KIND_PUSH;
	}

	@Override
	protected long native_constructor(Context context, AttributeSet attrs) {
		return native_new(buttonKind());
	}

	@Override
	protected void drawableStateChanged() {
		super.drawableStateChanged();
		native_setState(widget, isPressed(), this instanceof Checkable && ((Checkable)this).isChecked());
	}

	private native long native_new(int kind);
	private native void native_setState(long widget, boolean pressed, boolean checked);
}
