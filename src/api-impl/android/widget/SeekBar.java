/* SPDX-License-Identifier: MIT */

package android.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.ViewParent;

import com.android.internal.R;

/** A slider. The toolkit's control does the dragging and the keys; its range starts at 0. */
public class SeekBar extends AbsSeekBar {
	public interface OnSeekBarChangeListener {
		void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser);
		void onStartTrackingTouch(SeekBar seekBar);
		void onStopTrackingTouch(SeekBar seekBar);
	}

	private OnSeekBarChangeListener listener;

	public SeekBar(Context context) {
		this(context, null);
	}

	public SeekBar(Context context, AttributeSet attrs) {
		this(context, attrs, R.attr.seekBarStyle);
	}

	public SeekBar(Context context, AttributeSet attrs, int defStyleAttr) {
		this(context, attrs, defStyleAttr, 0);
	}

	public SeekBar(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		super(context, attrs, defStyleAttr, defStyleRes);
		showProgress(); // the key increment got its value after ProgressBar's constructor
	}

	@Override
	protected native long native_constructor(Context context, AttributeSet attrs);
	/** Not reported back through atlValueChanged. */
	private native void native_setRange(long widget, int max, int value, int keyStep);

	public void setOnSeekBarChangeListener(OnSeekBarChangeListener listener) {
		this.listener = listener;
	}

	@Override
	void showProgress() {
		native_setRange(widget, max - getMin(), progress - getMin(), getKeyProgressIncrement());
	}

	@Override
	public void setKeyProgressIncrement(int increment) {
		super.setKeyProgressIncrement(increment);
		showProgress();
	}

	@Override
	void onProgressRefresh(float scale, boolean fromUser, int progress) {
		if (listener != null)
			listener.onProgressChanged(this, progress, fromUser);
	}

	/** Called from C: the user moved the slider. */
	private void atlValueChanged(int value) {
		setProgressInternal(getMin() + value, true, false);
	}

	/** Called from C: a press on the slider began or ended. */
	private void atlTracking(boolean tracking) {
		if (tracking) {
			ViewParent parent = getParent();
			if (parent != null)
				parent.requestDisallowInterceptTouchEvent(true);
			if (listener != null)
				listener.onStartTrackingTouch(this);
		} else if (listener != null) {
			listener.onStopTrackingTouch(this);
		}
	}

	/** A slider always shows a value. */
	@Override
	public synchronized void setIndeterminate(boolean indeterminate) {
	}

	@Override
	public void native_setIndeterminate(boolean indeterminate) {
	}
}
