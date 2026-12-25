/* SPDX-License-Identifier: MIT */

package android.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.BlendMode;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.view.animation.Interpolator;

import com.android.internal.R;

/**
 * A bar, or a spinner while indeterminate; the toolkit measures and draws it. Drawables, tints and
 * the secondary progress are kept for their getters.
 */
public class ProgressBar extends View {
	protected int max = 100;
	protected int progress;
	private int min;
	private int secondaryProgress;
	private boolean indeterminate;

	private int minWidth;
	private int maxWidth;
	private int minHeight;
	private int maxHeight;
	private boolean mirrorForRtl;
	private Interpolator interpolator;

	private Drawable progressDrawable;
	private Drawable indeterminateDrawable;
	private final Tint progressTint = new Tint();
	private final Tint progressBackgroundTint = new Tint();
	private final Tint secondaryProgressTint = new Tint();
	private final Tint indeterminateTint = new Tint();

	private final Thread uiThread = Thread.currentThread();
	private boolean refreshPosted;

	{
		haveCustomMeasure = false;
	}

	public ProgressBar(Context context) {
		this(context, null);
	}

	public ProgressBar(Context context, AttributeSet attrs) {
		this(context, attrs, R.attr.progressBarStyle);
	}

	public ProgressBar(Context context, AttributeSet attrs, int defStyleAttr) {
		this(context, attrs, defStyleAttr, 0);
	}

	public ProgressBar(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		super(context, attrs, defStyleAttr, defStyleRes);

		TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.ProgressBar, defStyleAttr, defStyleRes);
		progressTint.read(a, R.styleable.ProgressBar_progressTint, R.styleable.ProgressBar_progressTintMode);
		progressBackgroundTint.read(a, R.styleable.ProgressBar_progressBackgroundTint,
		                            R.styleable.ProgressBar_progressBackgroundTintMode);
		secondaryProgressTint.read(a, R.styleable.ProgressBar_secondaryProgressTint,
		                           R.styleable.ProgressBar_secondaryProgressTintMode);
		indeterminateTint.read(a, R.styleable.ProgressBar_indeterminateTint,
		                       R.styleable.ProgressBar_indeterminateTintMode);
		setProgressDrawable(a.getDrawable(R.styleable.ProgressBar_progressDrawable));
		Drawable spinner = a.getDrawable(R.styleable.ProgressBar_indeterminateDrawable);
		setIndeterminateDrawable(spinner != null ? spinner : new ColorDrawable(Color.TRANSPARENT));

		minWidth = a.getDimensionPixelSize(R.styleable.ProgressBar_minWidth, 24);
		maxWidth = a.getDimensionPixelSize(R.styleable.ProgressBar_maxWidth, 48);
		minHeight = a.getDimensionPixelSize(R.styleable.ProgressBar_minHeight, 24);
		maxHeight = a.getDimensionPixelSize(R.styleable.ProgressBar_maxHeight, 48);
		mirrorForRtl = a.getBoolean(R.styleable.ProgressBar_mirrorForRtl, false);
		int interpolatorId = a.getResourceId(R.styleable.ProgressBar_interpolator, 0);
		if (interpolatorId != 0)
			setInterpolator(context, interpolatorId);

		min = a.getInt(R.styleable.ProgressBar_min, 0);
		setMax(a.getInt(R.styleable.ProgressBar_max, max));
		setProgress(a.getInt(R.styleable.ProgressBar_progress, progress));
		setSecondaryProgress(a.getInt(R.styleable.ProgressBar_secondaryProgress, 0));
		setIndeterminate(a.getBoolean(R.styleable.ProgressBar_indeterminateOnly, false)
		                 || a.getBoolean(R.styleable.ProgressBar_indeterminate, false));
		a.recycle();

		showProgress();
	}

	@Override
	protected native long native_constructor(Context context, AttributeSet attrs);
	protected native void native_setProgress(long widget, float fraction);
	public native void native_setIndeterminate(boolean indeterminate);

	/** Shows the progress on the node. */
	void showProgress() {
		long range = (long)max - min;
		native_setProgress(widget, range > 0 ? (float)((long)progress - min) / range : 0);
	}

	/** The progress or its range changed; scale is the share of the range, 0 to 1. */
	void onProgressRefresh(float scale, boolean fromUser, int progress) {
	}

	private void refresh(boolean fromUser) {
		if (Thread.currentThread() != uiThread) {
			if (!refreshPosted) {
				refreshPosted = true;
				post(() -> {
					synchronized (this) {
						refreshPosted = false;
						refresh(false);
					}
				});
			}
			return;
		}
		showProgress();
		long range = (long)max - min;
		onProgressRefresh(range > 0 ? (float)((long)progress - min) / range : 0, fromUser, progress);
	}

	/** Returns whether the progress changed. */
	synchronized boolean setProgressInternal(int progress, boolean fromUser, boolean animate) {
		if (isIndeterminate())
			return false;
		progress = clamp(progress);
		if (progress == this.progress)
			return false;
		this.progress = progress;
		refresh(fromUser);
		return true;
	}

	private int clamp(int value) {
		return Math.max(min, Math.min(value, max));
	}

	public synchronized void setProgress(int progress) {
		setProgressInternal(progress, false, false);
	}

	public void setProgress(int progress, boolean animate) {
		setProgressInternal(progress, false, animate);
	}

	/** As AOSP's: 0 while indeterminate. */
	public synchronized int getProgress() {
		return isIndeterminate() ? 0 : progress;
	}

	public synchronized void setSecondaryProgress(int secondaryProgress) {
		if (!isIndeterminate())
			this.secondaryProgress = clamp(secondaryProgress);
	}

	public synchronized int getSecondaryProgress() {
		return isIndeterminate() ? 0 : secondaryProgress;
	}

	public final synchronized void incrementProgressBy(int diff) {
		setProgress(progress + diff);
	}

	public final synchronized void incrementSecondaryProgressBy(int diff) {
		setSecondaryProgress(secondaryProgress + diff);
	}

	public synchronized int getMin() {
		return min;
	}

	public synchronized void setMin(int min) {
		setRange(Math.min(min, max), max);
	}

	public synchronized int getMax() {
		return max;
	}

	public synchronized void setMax(int max) {
		setRange(min, Math.max(max, min));
	}

	private void setRange(int min, int max) {
		if (min == this.min && max == this.max)
			return;
		this.min = min;
		this.max = max;
		progress = clamp(progress);
		secondaryProgress = clamp(secondaryProgress);
		refresh(false);
	}

	public synchronized boolean isIndeterminate() {
		return indeterminate;
	}

	public synchronized void setIndeterminate(boolean indeterminate) {
		if (indeterminate == this.indeterminate)
			return;
		this.indeterminate = indeterminate;
		native_setIndeterminate(indeterminate);
		requestLayout();
	}

	public Drawable getCurrentDrawable() {
		return isIndeterminate() ? indeterminateDrawable : progressDrawable;
	}

	public Drawable getProgressDrawable() {
		return progressDrawable;
	}

	public void setProgressDrawable(Drawable drawable) {
		progressDrawable = replace(progressDrawable, drawable);
		applyProgressTints();
	}

	public void setProgressDrawableTiled(Drawable drawable) {
		setProgressDrawable(drawable);
	}

	public Drawable getIndeterminateDrawable() {
		return indeterminateDrawable;
	}

	public void setIndeterminateDrawable(Drawable drawable) {
		indeterminateDrawable = indeterminateTint.apply(replace(indeterminateDrawable, drawable));
	}

	public void setIndeterminateDrawableTiled(Drawable drawable) {
		setIndeterminateDrawable(drawable);
	}

	private Drawable replace(Drawable old, Drawable drawable) {
		if (old != drawable && old != null) {
			old.setCallback(null);
			unscheduleDrawable(old);
		}
		if (drawable != null)
			drawable.setCallback(this);
		return drawable;
	}

	@Override
	protected boolean verifyDrawable(Drawable who) {
		return who == progressDrawable || who == indeterminateDrawable || super.verifyDrawable(who);
	}

	private void applyProgressTints() {
		if (progressDrawable == null || !(progressTint.isSet() || progressBackgroundTint.isSet() || secondaryProgressTint.isSet()))
			return;
		progressDrawable = progressDrawable.mutate();
		if (progressDrawable instanceof LayerDrawable) {
			LayerDrawable layers = (LayerDrawable)progressDrawable;
			progressBackgroundTint.apply(layers.findDrawableByLayerId(R.id.background));
			secondaryProgressTint.apply(layers.findDrawableByLayerId(R.id.secondaryProgress));
			Drawable bar = layers.findDrawableByLayerId(R.id.progress);
			progressTint.apply(bar != null ? bar : progressDrawable);
		} else {
			progressTint.apply(progressDrawable);
		}
	}

	private void applyIndeterminateTint() {
		indeterminateDrawable = indeterminateTint.apply(indeterminateDrawable);
	}

	public void setProgressTintList(ColorStateList tint) {
		progressTint.setList(tint);
		applyProgressTints();
	}

	public ColorStateList getProgressTintList() {
		return progressTint.list;
	}

	public void setProgressTintMode(PorterDuff.Mode mode) {
		setProgressTintBlendMode(blendMode(mode));
	}

	public PorterDuff.Mode getProgressTintMode() {
		return BlendMode.blendModeToPorterDuffMode(progressTint.mode);
	}

	public void setProgressTintBlendMode(BlendMode mode) {
		progressTint.setMode(mode);
		applyProgressTints();
	}

	public BlendMode getProgressTintBlendMode() {
		return progressTint.mode;
	}

	public void setProgressBackgroundTintList(ColorStateList tint) {
		progressBackgroundTint.setList(tint);
		applyProgressTints();
	}

	public ColorStateList getProgressBackgroundTintList() {
		return progressBackgroundTint.list;
	}

	public void setProgressBackgroundTintMode(PorterDuff.Mode mode) {
		setProgressBackgroundTintBlendMode(blendMode(mode));
	}

	public PorterDuff.Mode getProgressBackgroundTintMode() {
		return BlendMode.blendModeToPorterDuffMode(progressBackgroundTint.mode);
	}

	public void setProgressBackgroundTintBlendMode(BlendMode mode) {
		progressBackgroundTint.setMode(mode);
		applyProgressTints();
	}

	public BlendMode getProgressBackgroundTintBlendMode() {
		return progressBackgroundTint.mode;
	}

	public void setSecondaryProgressTintList(ColorStateList tint) {
		secondaryProgressTint.setList(tint);
		applyProgressTints();
	}

	public ColorStateList getSecondaryProgressTintList() {
		return secondaryProgressTint.list;
	}

	public void setSecondaryProgressTintMode(PorterDuff.Mode mode) {
		setSecondaryProgressTintBlendMode(blendMode(mode));
	}

	public PorterDuff.Mode getSecondaryProgressTintMode() {
		return BlendMode.blendModeToPorterDuffMode(secondaryProgressTint.mode);
	}

	public void setSecondaryProgressTintBlendMode(BlendMode mode) {
		secondaryProgressTint.setMode(mode);
		applyProgressTints();
	}

	public BlendMode getSecondaryProgressTintBlendMode() {
		return secondaryProgressTint.mode;
	}

	public void setIndeterminateTintList(ColorStateList tint) {
		indeterminateTint.setList(tint);
		applyIndeterminateTint();
	}

	public ColorStateList getIndeterminateTintList() {
		return indeterminateTint.list;
	}

	public void setIndeterminateTintMode(PorterDuff.Mode mode) {
		setIndeterminateTintBlendMode(blendMode(mode));
	}

	public PorterDuff.Mode getIndeterminateTintMode() {
		return BlendMode.blendModeToPorterDuffMode(indeterminateTint.mode);
	}

	public void setIndeterminateTintBlendMode(BlendMode mode) {
		indeterminateTint.setMode(mode);
		applyIndeterminateTint();
	}

	public BlendMode getIndeterminateTintBlendMode() {
		return indeterminateTint.mode;
	}

	static BlendMode blendMode(PorterDuff.Mode mode) {
		return mode != null ? BlendMode.fromValue(mode.nativeInt) : null;
	}

	/** A tint list and mode; each counts from the moment it was set, null included. */
	static final class Tint {
		ColorStateList list;
		BlendMode mode;
		private boolean hasList;
		private boolean hasMode;

		void read(TypedArray a, int listIndex, int modeIndex) {
			if (a.hasValue(listIndex))
				setList(a.getColorStateList(listIndex));
			if (a.hasValue(modeIndex))
				setMode(Drawable.parseBlendMode(a.getInt(modeIndex, -1), null));
		}

		void setList(ColorStateList list) {
			this.list = list;
			hasList = true;
		}

		void setMode(BlendMode mode) {
			this.mode = mode;
			hasMode = true;
		}

		boolean isSet() {
			return hasList || hasMode;
		}

		/** Returns the tinted drawable, which may be another one. */
		Drawable apply(Drawable drawable) {
			if (drawable == null || !isSet())
				return drawable;
			drawable = drawable.mutate();
			if (hasList)
				drawable.setTintList(list);
			if (hasMode)
				drawable.setTintBlendMode(mode);
			return drawable;
		}
	}

	public int getMinWidth() {
		return minWidth;
	}

	public void setMinWidth(int minWidth) {
		this.minWidth = minWidth;
	}

	public int getMaxWidth() {
		return maxWidth;
	}

	public void setMaxWidth(int maxWidth) {
		this.maxWidth = maxWidth;
	}

	public int getMinHeight() {
		return minHeight;
	}

	public void setMinHeight(int minHeight) {
		this.minHeight = minHeight;
	}

	public int getMaxHeight() {
		return maxHeight;
	}

	public void setMaxHeight(int maxHeight) {
		this.maxHeight = maxHeight;
	}

	public boolean getMirrorForRtl() {
		return mirrorForRtl;
	}

	public void setInterpolator(Context context, int resid) {
		setInterpolator(AnimationUtils.loadInterpolator(context, resid));
	}

	public void setInterpolator(Interpolator interpolator) {
		this.interpolator = interpolator;
	}

	public Interpolator getInterpolator() {
		return interpolator;
	}
}
