/* Portions Copyright (C) 2007 The Android Open Source Project, from core/java/android/widget/CheckedTextView.java
 * at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import com.android.internal.R;

/* Keeps the checked state and the check mark, but draws no mark (general-todo ATL-294). The mark
 * from a style is inflated only when asked for: the themes' is an <animated-selector>, and every
 * choice row would pay for it. */
public class CheckedTextView extends TextView implements Checkable {
	private static final int[] CHECKED_STATE_SET = {R.attr.state_checked};

	private boolean checked;
	private int checkMarkResource;
	private Drawable checkMarkDrawable;
	private ColorStateList checkMarkTintList;
	private PorterDuff.Mode checkMarkTintMode;
	private boolean hasCheckMarkTint;
	private boolean hasCheckMarkTintMode;

	public CheckedTextView(Context context) {
		this(context, null);
	}

	public CheckedTextView(Context context, AttributeSet attrs) {
		this(context, attrs, R.attr.checkedTextViewStyle);
	}

	public CheckedTextView(Context context, AttributeSet attrs, int defStyleAttr) {
		this(context, attrs, defStyleAttr, 0);
	}

	public CheckedTextView(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		super(context, attrs, defStyleAttr, defStyleRes);
		TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.CheckedTextView, defStyleAttr, defStyleRes);
		checkMarkResource = a.getResourceId(R.styleable.CheckedTextView_checkMark, 0);
		if (a.hasValue(R.styleable.CheckedTextView_checkMarkTintMode)) {
			checkMarkTintMode = Drawable.parseTintMode(a.getInt(R.styleable.CheckedTextView_checkMarkTintMode, -1), checkMarkTintMode);
			hasCheckMarkTintMode = true;
		}
		if (a.hasValue(R.styleable.CheckedTextView_checkMarkTint)) {
			checkMarkTintList = a.getColorStateList(R.styleable.CheckedTextView_checkMarkTint);
			hasCheckMarkTint = true;
		}
		setChecked(a.getBoolean(R.styleable.CheckedTextView_checked, false));
		a.recycle();
	}

	@Override
	public void toggle() {
		setChecked(!checked);
	}

	@Override
	public boolean isChecked() {
		return checked;
	}

	@Override
	public void setChecked(boolean checked) {
		if (this.checked != checked) {
			this.checked = checked;
			refreshDrawableState();
		}
	}

	public void setCheckMarkDrawable(int resId) {
		if (resId != 0 && resId == checkMarkResource)
			return;
		checkMarkDrawable = null;
		checkMarkResource = resId;
	}

	public void setCheckMarkDrawable(Drawable d) {
		checkMarkResource = 0;
		checkMarkDrawable = d;
		if (d != null) {
			applyCheckMarkTint();
			d.setState(getDrawableState());
		}
	}

	public Drawable getCheckMarkDrawable() {
		if (checkMarkDrawable == null && checkMarkResource != 0) {
			checkMarkDrawable = getContext().getDrawable(checkMarkResource);
			if (checkMarkDrawable != null) {
				applyCheckMarkTint();
				checkMarkDrawable.setState(getDrawableState());
			}
		}
		return checkMarkDrawable;
	}

	public void setCheckMarkTintList(ColorStateList tint) {
		checkMarkTintList = tint;
		hasCheckMarkTint = true;
		applyCheckMarkTint();
	}

	public ColorStateList getCheckMarkTintList() {
		return checkMarkTintList;
	}

	public void setCheckMarkTintMode(PorterDuff.Mode tintMode) {
		checkMarkTintMode = tintMode;
		hasCheckMarkTintMode = true;
		applyCheckMarkTint();
	}

	public PorterDuff.Mode getCheckMarkTintMode() {
		return checkMarkTintMode;
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	private void applyCheckMarkTint() {
		if (checkMarkDrawable != null && (hasCheckMarkTint || hasCheckMarkTintMode)) {
			checkMarkDrawable = checkMarkDrawable.mutate();
			if (hasCheckMarkTint) {
				checkMarkDrawable.setTintList(checkMarkTintList);
			}
			if (hasCheckMarkTintMode) {
				checkMarkDrawable.setTintMode(checkMarkTintMode);
			}
			if (checkMarkDrawable.isStateful()) {
				checkMarkDrawable.setState(getDrawableState());
			}
		}
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	@Override
	protected int[] onCreateDrawableState(int extraSpace) {
		final int[] drawableState = super.onCreateDrawableState(extraSpace + 1);
		if (isChecked()) {
			mergeDrawableStates(drawableState, CHECKED_STATE_SET);
		}
		return drawableState;
	}

	@Override
	protected void drawableStateChanged() {
		super.drawableStateChanged();
		if (checkMarkDrawable != null && checkMarkDrawable.isStateful())
			checkMarkDrawable.setState(getDrawableState());
	}

	@Override
	public CharSequence getAccessibilityClassName() {
		return CheckedTextView.class.getName();
	}
}
