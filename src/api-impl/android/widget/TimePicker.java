/* SPDX-License-Identifier: MIT */

package android.widget;

import android.content.Context;
import android.util.AttributeSet;

import com.android.internal.R;

import java.util.Calendar;

/** Hours and minutes as two of the toolkit's number fields. They always show 24 hours. */
public class TimePicker extends FrameLayout {
	public static final int MODE_SPINNER = 1;
	public static final int MODE_CLOCK = 2;

	public interface OnTimeChangedListener {
		void onTimeChanged(TimePicker view, int hourOfDay, int minute);
	}

	private int hour;
	private int minute;
	private boolean is24HourView;
	private OnTimeChangedListener listener;

	public TimePicker(Context context) {
		this(context, null);
	}

	public TimePicker(Context context, AttributeSet attrs) {
		this(context, attrs, R.attr.timePickerStyle);
	}

	public TimePicker(Context context, AttributeSet attrs, int defStyleAttr) {
		this(context, attrs, defStyleAttr, 0);
	}

	public TimePicker(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		super(context, attrs, defStyleAttr, defStyleRes);
		Calendar now = Calendar.getInstance();
		hour = now.get(Calendar.HOUR_OF_DAY);
		minute = now.get(Calendar.MINUTE);
		native_setTime(widget, hour, minute);
	}

	@Override
	protected native long native_constructor(Context context, AttributeSet attrs);
	/** Not reported back through onTimeChange. */
	private native void native_setTime(long widget, int hour, int minute);
	/** Takes over what is typed but not confirmed; a change comes through onTimeChange before it returns. */
	private native void native_commit(long widget);

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		native_measure(widget, widthMeasureSpec, heightMeasureSpec);
	}

	public int getMode() {
		return MODE_SPINNER;
	}

	private void setTime(int hour, int minute) {
		hour = Math.max(0, Math.min(hour, 23));
		minute = Math.max(0, Math.min(minute, 59));
		if (hour == this.hour && minute == this.minute)
			return;
		this.hour = hour;
		this.minute = minute;
		native_setTime(widget, hour, minute);
		if (listener != null)
			listener.onTimeChanged(this, hour, minute);
	}

	/** Called from C: the user changed the time. */
	private void onTimeChange(int hour, int minute) {
		setTime(hour, minute);
	}

	public void setHour(int hour) {
		native_commit(widget);
		setTime(hour, minute);
	}

	public int getHour() {
		native_commit(widget);
		return hour;
	}

	public void setMinute(int minute) {
		native_commit(widget);
		setTime(hour, minute);
	}

	public int getMinute() {
		native_commit(widget);
		return minute;
	}

	@Deprecated
	public void setCurrentHour(Integer currentHour) {
		setHour(currentHour);
	}

	@Deprecated
	public Integer getCurrentHour() {
		return getHour();
	}

	@Deprecated
	public void setCurrentMinute(Integer currentMinute) {
		setMinute(currentMinute);
	}

	@Deprecated
	public Integer getCurrentMinute() {
		return getMinute();
	}

	public void setIs24HourView(Boolean is24HourView) {
		if (is24HourView != null)
			this.is24HourView = is24HourView;
	}

	public boolean is24HourView() {
		return is24HourView;
	}

	public void setOnTimeChangedListener(OnTimeChangedListener listener) {
		this.listener = listener;
	}

	public boolean validateInput() {
		native_commit(widget);
		return true;
	}
}
