/* SPDX-License-Identifier: MIT */

package android.widget;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;

import com.android.internal.R;

import java.util.Calendar;

/** A calendar, the toolkit's own. Months count from 0. */
public class DatePicker extends FrameLayout {
	public static final int MODE_SPINNER = 1;
	public static final int MODE_CALENDAR = 2;

	public interface OnDateChangedListener {
		void onDateChanged(DatePicker view, int year, int monthOfYear, int dayOfMonth);
	}

	private final Calendar current = Calendar.getInstance();
	/** AOSP's default range. */
	private final Calendar min = date(1900, Calendar.JANUARY, 1);
	private final Calendar max = date(2100, Calendar.DECEMBER, 31);
	private int firstDayOfWeek;
	private OnDateChangedListener listener;

	public DatePicker(Context context) {
		this(context, null);
	}

	public DatePicker(Context context, AttributeSet attrs) {
		this(context, attrs, R.attr.datePickerStyle);
	}

	public DatePicker(Context context, AttributeSet attrs, int defStyleAttr) {
		this(context, attrs, defStyleAttr, 0);
	}

	public DatePicker(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		super(context, attrs, defStyleAttr, defStyleRes);
		TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.DatePicker, defStyleAttr, defStyleRes);
		int day = a.getInt(R.styleable.DatePicker_firstDayOfWeek, 0);
		a.recycle();
		if (day != 0)
			setFirstDayOfWeek(day);
		show();
	}

	@Override
	protected native long native_constructor(Context context, AttributeSet attrs);
	/** Not reported back through onDateChange. */
	private native void native_setDate(long widget, int year, int month, int day);

	private static Calendar date(int year, int month, int day) {
		Calendar date = Calendar.getInstance();
		date.clear();
		date.set(year, month, day);
		return date;
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		native_measure(widget, widthMeasureSpec, heightMeasureSpec);
	}

	public int getMode() {
		return MODE_CALENDAR;
	}

	public void init(int year, int monthOfYear, int dayOfMonth, OnDateChangedListener listener) {
		setDate(year, monthOfYear, dayOfMonth);
		setOnDateChangedListener(listener);
	}

	public void setOnDateChangedListener(OnDateChangedListener listener) {
		this.listener = listener;
	}

	/** Reports to the listener, also when the date stays the same. */
	public void updateDate(int year, int month, int dayOfMonth) {
		setDate(year, month, dayOfMonth);
		report();
	}

	private void setDate(int year, int month, int dayOfMonth) {
		current.set(year, month, dayOfMonth);
		show();
	}

	private void report() {
		if (listener != null)
			listener.onDateChanged(this, getYear(), getMonth(), getDayOfMonth());
	}

	private void show() {
		if (current.before(min)) {
			current.setTimeInMillis(min.getTimeInMillis());
		} else if (current.after(max)) {
			current.setTimeInMillis(max.getTimeInMillis());
		}
		native_setDate(widget, getYear(), getMonth(), getDayOfMonth());
	}

	/** Called from C: the user selected a date. */
	private void onDateChange(int year, int month, int day) {
		int oldYear = getYear();
		int oldMonth = getMonth();
		int oldDay = getDayOfMonth();
		setDate(year, month, day);
		if (getYear() != oldYear || getMonth() != oldMonth || getDayOfMonth() != oldDay)
			report();
	}

	public int getYear() {
		return current.get(Calendar.YEAR);
	}

	public int getMonth() {
		return current.get(Calendar.MONTH);
	}

	public int getDayOfMonth() {
		return current.get(Calendar.DAY_OF_MONTH);
	}

	public long getMinDate() {
		return min.getTimeInMillis();
	}

	public void setMinDate(long minDate) {
		min.setTimeInMillis(minDate);
		show();
	}

	public long getMaxDate() {
		return max.getTimeInMillis();
	}

	public void setMaxDate(long maxDate) {
		max.setTimeInMillis(maxDate);
		show();
	}

	/** GTK's calendar begins its week as the locale says and has no call for another day. */
	public void setFirstDayOfWeek(int firstDayOfWeek) {
		if (firstDayOfWeek < Calendar.SUNDAY || firstDayOfWeek > Calendar.SATURDAY)
			throw new IllegalArgumentException("firstDayOfWeek must be between 1 and 7");
		this.firstDayOfWeek = firstDayOfWeek;
	}

	public int getFirstDayOfWeek() {
		return firstDayOfWeek != 0 ? firstDayOfWeek : current.getFirstDayOfWeek();
	}

	@Deprecated
	public boolean getCalendarViewShown() {
		return false;
	}

	@Deprecated
	public void setCalendarViewShown(boolean shown) {
	}

	@Deprecated
	public boolean getSpinnersShown() {
		return false;
	}

	@Deprecated
	public void setSpinnersShown(boolean shown) {
	}
}
