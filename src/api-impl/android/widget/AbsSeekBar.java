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
import android.util.AttributeSet;

import com.android.internal.R;

/** A progress bar with a thumb. The toolkit draws the thumb: what is set here is kept for its getters. */
public abstract class AbsSeekBar extends ProgressBar {
	private Drawable thumb;
	private int thumbOffset;
	private final Tint thumbTint = new Tint();
	private Drawable tickMark;
	private final Tint tickMarkTint = new Tint();
	private boolean splitTrack;
	/** AOSP's: ProgressBar's constructor calls setMax before this class's fields are set. */
	private int keyProgressIncrement = 1;
	boolean mIsUserSeekable = true;

	public AbsSeekBar(Context context) {
		super(context);
	}

	public AbsSeekBar(Context context, AttributeSet attrs) {
		super(context, attrs);
	}

	public AbsSeekBar(Context context, AttributeSet attrs, int defStyleAttr) {
		this(context, attrs, defStyleAttr, 0);
	}

	public AbsSeekBar(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		super(context, attrs, defStyleAttr, defStyleRes);
		TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.SeekBar, defStyleAttr, defStyleRes);
		thumbTint.read(a, R.styleable.SeekBar_thumbTint, R.styleable.SeekBar_thumbTintMode);
		setThumb(a.getDrawable(R.styleable.SeekBar_thumb));
		tickMarkTint.read(a, R.styleable.SeekBar_tickMarkTint, R.styleable.SeekBar_tickMarkTintMode);
		setTickMark(a.getDrawable(R.styleable.SeekBar_tickMark));
		setSplitTrack(a.getBoolean(R.styleable.SeekBar_splitTrack, false));
		setThumbOffset(a.getDimensionPixelOffset(R.styleable.SeekBar_thumbOffset, thumbOffset));
		a.recycle();
	}

	/** Never null: apps ask it for its bounds. */
	public Drawable getThumb() {
		if (thumb == null)
			thumb = new ColorDrawable(Color.TRANSPARENT);
		return thumb;
	}

	public void setThumb(Drawable thumb) {
		if (thumb != null) {
			thumb.setCallback(this);
			thumbOffset = thumb.getIntrinsicWidth() / 2;
		}
		if (this.thumb != null && this.thumb != thumb)
			this.thumb.setCallback(null);
		this.thumb = thumbTint.apply(thumb);
	}

	public int getThumbOffset() {
		return thumbOffset;
	}

	public void setThumbOffset(int thumbOffset) {
		this.thumbOffset = thumbOffset;
	}

	public ColorStateList getThumbTintList() {
		return thumbTint.list;
	}

	public void setThumbTintList(ColorStateList tint) {
		thumbTint.setList(tint);
		thumb = thumbTint.apply(thumb);
	}

	public PorterDuff.Mode getThumbTintMode() {
		return BlendMode.blendModeToPorterDuffMode(thumbTint.mode);
	}

	public void setThumbTintMode(PorterDuff.Mode mode) {
		setThumbTintBlendMode(blendMode(mode));
	}

	public BlendMode getThumbTintBlendMode() {
		return thumbTint.mode;
	}

	public void setThumbTintBlendMode(BlendMode mode) {
		thumbTint.setMode(mode);
		thumb = thumbTint.apply(thumb);
	}

	public Drawable getTickMark() {
		return tickMark;
	}

	public void setTickMark(Drawable tickMark) {
		this.tickMark = tickMarkTint.apply(tickMark);
	}

	public ColorStateList getTickMarkTintList() {
		return tickMarkTint.list;
	}

	public void setTickMarkTintList(ColorStateList tint) {
		tickMarkTint.setList(tint);
		tickMark = tickMarkTint.apply(tickMark);
	}

	public PorterDuff.Mode getTickMarkTintMode() {
		return BlendMode.blendModeToPorterDuffMode(tickMarkTint.mode);
	}

	public void setTickMarkTintMode(PorterDuff.Mode mode) {
		setTickMarkTintBlendMode(blendMode(mode));
	}

	public BlendMode getTickMarkTintBlendMode() {
		return tickMarkTint.mode;
	}

	public void setTickMarkTintBlendMode(BlendMode mode) {
		tickMarkTint.setMode(mode);
		tickMark = tickMarkTint.apply(tickMark);
	}

	public boolean getSplitTrack() {
		return splitTrack;
	}

	public void setSplitTrack(boolean splitTrack) {
		this.splitTrack = splitTrack;
	}

	public int getKeyProgressIncrement() {
		return keyProgressIncrement;
	}

	public void setKeyProgressIncrement(int increment) {
		keyProgressIncrement = Math.abs(increment);
	}

	@Override
	public synchronized void setMin(int min) {
		super.setMin(min);
		limitKeyPresses();
	}

	@Override
	public synchronized void setMax(int max) {
		super.setMax(max);
		limitKeyPresses();
	}

	/** At most 20 presses for the whole range, unless the app sets another step afterwards. */
	private void limitKeyPresses() {
		int range = getMax() - getMin();
		if (keyProgressIncrement == 0 || range / keyProgressIncrement > 20)
			setKeyProgressIncrement(Math.max(1, Math.round(range / 20f)));
	}

	@Override
	protected boolean verifyDrawable(Drawable who) {
		return who == thumb || who == tickMark || super.verifyDrawable(who);
	}
}
