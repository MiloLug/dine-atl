/* SPDX-License-Identifier: MIT AND Apache-2.0 */
/*
 * Portions Copyright (C) 2007 The Android Open Source Project, from
 * core/java/android/widget/Spinner.java at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md
 */

package android.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources.Theme;
import android.content.res.TypedArray;
import android.database.DataSetObserver;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.AttributeSet;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;

import com.android.internal.R;

import java.util.ArrayList;

/**
 * A choice shown by the toolkit's drop-down. The control shows the adapter's views, each in a Row;
 * the selection and its listener are AdapterView's.
 */
public class Spinner extends AbsSpinner {
	public static final int MODE_DIALOG = 0;
	public static final int MODE_DROPDOWN = 1;
	private static final int MODE_THEME = -1;

	private static final int MAX_ITEMS_MEASURED = 15;

	// no initializers down to rows: AbsSpinner's constructor calls setAdapter
	private DataSetObserver observer;
	private SpinnerAdapter observed;
	/** The position the control shows. */
	private int shown;
	private Row closedRow;
	/** Holds the views of the rows: the control's widgets only have weak references to them. */
	private ArrayList<Row> rows;

	private final Context popupContext;
	private Drawable popupBackground;
	private CharSequence prompt;
	private int gravity;
	private int dropDownWidth;
	private int dropDownHorizontalOffset;
	private int dropDownVerticalOffset;

	public Spinner(Context context) {
		this(context, null);
	}

	public Spinner(Context context, int mode) {
		this(context, null, 0, mode);
	}

	public Spinner(Context context, AttributeSet attrs) {
		// spinnerStyle's background would hide the toolkit's look
		this(context, attrs, 0);
	}

	public Spinner(Context context, AttributeSet attrs, int defStyleAttr) {
		this(context, attrs, defStyleAttr, MODE_THEME);
	}

	public Spinner(Context context, AttributeSet attrs, int defStyleAttr, int mode) {
		this(context, attrs, defStyleAttr, 0, mode);
	}

	public Spinner(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes, int mode) {
		this(context, attrs, defStyleAttr, defStyleRes, mode, null);
	}

	/** The mode has no effect: the control has one way to show its list. */
	public Spinner(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes, int mode, Theme popupTheme) {
		super(context, attrs, defStyleAttr, defStyleRes);

		TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.Spinner,
		                                              defStyleAttr != 0 ? defStyleAttr : R.attr.spinnerStyle, defStyleRes);
		int popupThemeId = a.getResourceId(R.styleable.Spinner_popupTheme, 0);
		if (popupTheme != null)
			popupContext = new ContextThemeWrapper(context, popupTheme);
		else
			popupContext = popupThemeId != 0 ? new ContextThemeWrapper(context, popupThemeId) : context;
		setGravity(a.getInt(R.styleable.Spinner_gravity, Gravity.CENTER));
		prompt = a.getString(R.styleable.Spinner_prompt);
		dropDownWidth = a.getLayoutDimension(R.styleable.Spinner_dropDownWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
		setPopupBackgroundDrawable(a.getDrawable(R.styleable.Spinner_popupBackground));
		a.recycle();

		a = context.obtainStyledAttributes(new int[] {R.attr.colorControlNormal});
		ColorStateList controlColor = a.getColorStateList(0);
		a.recycle();
		if (controlColor != null)
			native_setControlColor(widget, controlColor.getDefaultColor());
		applyPopupTheme(); // to the adapter of android:entries, which AbsSpinner's constructor set
	}

	@Override
	protected native long native_constructor(Context context, AttributeSet attrs);
	/** New items, all shown again; like native_setSelection not reported back through atlSelected. */
	private native void native_setItems(long widget, int count, int selected);
	private native void native_setSelection(long widget, int position);
	private native void native_setPopupBackground(long widget, long paintable);
	/** The arrow's, and that of text without a colour of its own. */
	private native void native_setControlColor(long widget, int color);
	private native void native_open(long widget);
	@Override
	protected native void native_setBackgroundColor(long widget, int color);
	@Override
	protected native void native_setBackgroundDrawable(long widget, long paintable);

	@Override
	public void setAdapter(SpinnerAdapter adapter) {
		if (observed != null)
			observed.unregisterDataSetObserver(observer);
		observed = null;
		super.setAdapter(adapter);
		if (adapter != null && adapter.getViewTypeCount() != 1
		    && getContext().getApplicationInfo().targetSdkVersion >= Build.VERSION_CODES.LOLLIPOP)
			throw new IllegalArgumentException("Spinner adapter view type count must be 1");
		applyPopupTheme();
		if (adapter != null) {
			if (observer == null) {
				observer = new DataSetObserver() {
					@Override
					public void onChanged() {
						showItems();
					}

					@Override
					public void onInvalidated() {
						showItems();
					}
				};
			}
			adapter.registerDataSetObserver(observer);
			observed = adapter;
		}
		showItems();
	}

	private void applyPopupTheme() {
		if (!(mAdapter instanceof ThemedSpinnerAdapter) || popupContext == null || popupContext == getContext())
			return;
		ThemedSpinnerAdapter themed = (ThemedSpinnerAdapter)mAdapter;
		if (themed.getDropDownViewTheme() == null)
			themed.setDropDownViewTheme(popupContext.getTheme());
	}

	private void showItems() {
		int count = mAdapter != null ? mAdapter.getCount() : 0;
		shown = mNextSelectedPosition < count ? mNextSelectedPosition : INVALID_POSITION;
		native_setItems(widget, count, shown);
	}

	private void showSelection() {
		if (shown == mNextSelectedPosition)
			return;
		shown = mNextSelectedPosition;
		native_setSelection(widget, shown);
		checkSelectedRow();
	}

	/** The open list marks the selected item, as AOSP's does through its choice mode. */
	private void checkSelectedRow() {
		if (rows == null)
			return;
		for (Row row : rows) {
			View view = row.getChildAt(0);
			if (row.dropDown && view instanceof Checkable)
				((Checkable)view).setChecked(row.position == shown);
		}
	}

	@Override
	public void setSelection(int position) {
		super.setSelection(position);
		showSelection();
	}

	/** Called from C: the user chose an item. */
	private void atlSelected(int position) {
		if (position == shown)
			return;
		shown = position;
		checkSelectedRow();
		super.setSelection(position);
	}

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {
		super.onLayout(changed, l, t, r, b);
		mInLayout = true;
		layout(0, false);
		mInLayout = false;
	}

	/** There are no child views: it settles the selection. */
	@Override
	void layout(int delta, boolean animate) {
		if (mDataChanged)
			handleDataChanged();
		if (mItemCount == 0) {
			resetList();
			return;
		}
		if (mNextSelectedPosition >= 0)
			setSelectedPositionInt(mNextSelectedPosition);
		mFirstPosition = mSelectedPosition;
		checkSelectionChanged();
		mDataChanged = false;
		mNeedSync = false;
		setNextSelectedPositionInt(mSelectedPosition);
		if (!mInLayout)
			showSelection();
		else if (shown != mNextSelectedPosition)
			post(this::showSelection); // the toolkit is placing its widgets: it would lose a change now
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		native_measure(widget, widthMeasureSpec, heightMeasureSpec);
		int width = Math.max(getMeasuredWidth(), getSuggestedMinimumWidth());
		int height = Math.max(getMeasuredHeight(), getSuggestedMinimumHeight());
		setMeasuredDimension(resolveSize(width, widthMeasureSpec), resolveSize(height, heightMeasureSpec));
	}

	/** The widest of the items around the selected one, as AOSP sizes a spinner that wraps its content. */
	private int contentWidth() {
		if (mAdapter == null)
			return 0;
		int end = Math.min(mAdapter.getCount(), Math.max(0, shown) + MAX_ITEMS_MEASURED);
		int start = Math.max(0, end - MAX_ITEMS_MEASURED);
		int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
		int width = 0;
		int type = 0;
		View view = null;
		for (int i = start; i < end; i++) {
			if (mAdapter.getItemViewType(i) != type) {
				type = mAdapter.getItemViewType(i);
				view = null;
			}
			view = mAdapter.getView(i, view, this);
			if (view.getLayoutParams() == null) {
				view.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
				                                                ViewGroup.LayoutParams.WRAP_CONTENT));
			}
			view.measure(unspecified, unspecified);
			width = Math.max(width, view.getMeasuredWidth());
		}
		return width;
	}

	/** The view that shows the choice; null before the control showed one. */
	@Override
	public View getSelectedView() {
		return closedRow != null && closedRow.position == mSelectedPosition ? closedRow.getChildAt(0) : null;
	}

	@Override
	public int getBaseline() {
		View view = closedRow != null ? closedRow.getChildAt(0) : null;
		int baseline = view != null ? view.getBaseline() : -1;
		if (baseline < 0)
			return -1;
		// the control centres the row
		return (getMeasuredHeight() - closedRow.getMeasuredHeight()) / 2 + (closedRow.getMeasuredHeight() - view.getMeasuredHeight()) / 2 + baseline;
	}

	@Override
	public void setOnItemClickListener(OnItemClickListener listener) {
		throw new RuntimeException("setOnItemClickListener cannot be used with a spinner.");
	}

	@Override
	public boolean performClick() {
		if (!super.performClick())
			native_open(widget);
		return true;
	}

	/** One item in the control, or in its open list. */
	private static final class Row extends FrameLayout {
		final Spinner spinner;
		final boolean dropDown;
		int position = INVALID_POSITION;
		private int itemsWidth = -1;
		private boolean measuring;

		Row(Spinner spinner, boolean dropDown) {
			super(dropDown ? spinner.getPopupContext() : spinner.getContext());
			this.spinner = spinner;
			this.dropDown = dropDown;
		}

		@Override
		protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
			measuring = true;
			super.onMeasure(widthMeasureSpec, heightMeasureSpec);
			measuring = false;
			if (!dropDown && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.EXACTLY) {
				if (itemsWidth < 0)
					itemsWidth = spinner.contentWidth();
				setMeasuredDimension(resolveSize(Math.max(getMeasuredWidth(), itemsWidth), widthMeasureSpec), getMeasuredHeight());
			}
		}

		/** GTK's list gives a row the least height it takes, and the least must hold the item. */
		@Override
		protected int getSuggestedMinimumHeight() {
			return measuring ? super.getSuggestedMinimumHeight() : getMeasuredHeight();
		}
	}

	/** Called from C: a view for one place of the control or of its open list. */
	private Row atlNewRow(boolean dropDown) {
		Row row = new Row(this, dropDown);
		if (rows == null)
			rows = new ArrayList<>();
		rows.add(row);
		return row;
	}

	/** Called from C: the row shows the item from now on. Returns whether it can be chosen. */
	private boolean atlBindRow(Object object, int position) {
		Row row = (Row)object;
		// a list the control is about to replace
		if (mAdapter == null || position >= mAdapter.getCount())
			return false;
		View old = row.getChildAt(0);
		View view = row.dropDown ? mAdapter.getDropDownView(position, old, this) : mAdapter.getView(position, null, this);
		row.position = position;
		row.itemsWidth = -1;
		if (view != old) {
			row.removeAllViews();
			if (view.getParent() instanceof ViewGroup)
				((ViewGroup)view.getParent()).removeView(view);
			row.addView(view, rowParams(view.getLayoutParams(), row.dropDown));
		}
		if (row.dropDown) {
			if (view instanceof Checkable)
				((Checkable)view).setChecked(position == shown);
		} else {
			closedRow = row;
			requestLayout();
		}
		row.dispatchAttachedToWindow();
		return !(mAdapter instanceof ListAdapter) || ((ListAdapter)mAdapter).isEnabled(position);
	}

	private FrameLayout.LayoutParams rowParams(ViewGroup.LayoutParams params, boolean dropDown) {
		if (params == null)
			params = generateDefaultLayoutParams();
		FrameLayout.LayoutParams result = new FrameLayout.LayoutParams(params);
		int horizontal = dropDown ? Gravity.START : gravity & Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK;
		result.gravity = horizontal | Gravity.CENTER_VERTICAL;
		return result;
	}

	/** Called from C: the row shows nothing until it is bound again. */
	private void atlUnbindRow(Object object) {
		Row row = (Row)object;
		row.dispatchDetachedFromWindow();
		row.position = INVALID_POSITION;
	}

	/** Called from C: the row's place is gone. */
	private void atlFreeRow(Object row) {
		rows.remove(row);
		if (closedRow == row)
			closedRow = null;
	}

	public Context getPopupContext() {
		return popupContext != null ? popupContext : getContext();
	}

	public Drawable getPopupBackground() {
		return popupBackground;
	}

	public void setPopupBackgroundDrawable(Drawable background) {
		popupBackground = background;
		native_setPopupBackground(widget, background != null ? background.paintable : 0);
	}

	public void setPopupBackgroundResource(int resId) {
		setPopupBackgroundDrawable(getPopupContext().getDrawable(resId));
	}

	public CharSequence getPrompt() {
		return prompt;
	}

	public void setPrompt(CharSequence prompt) {
		this.prompt = prompt;
	}

	public void setPromptId(int promptId) {
		setPrompt(getContext().getText(promptId));
	}

	public int getGravity() {
		return gravity;
	}

	public void setGravity(int gravity) {
		if ((gravity & Gravity.HORIZONTAL_GRAVITY_MASK) == 0)
			gravity |= Gravity.START;
		this.gravity = gravity;
		if (closedRow != null && closedRow.getChildAt(0) != null) {
			View view = closedRow.getChildAt(0);
			view.setLayoutParams(rowParams(view.getLayoutParams(), false));
		}
	}

	// the control places its list itself: the four below are kept for their getters

	public int getDropDownWidth() {
		return dropDownWidth;
	}

	public void setDropDownWidth(int pixels) {
		dropDownWidth = pixels;
	}

	public int getDropDownHorizontalOffset() {
		return dropDownHorizontalOffset;
	}

	public void setDropDownHorizontalOffset(int pixels) {
		dropDownHorizontalOffset = pixels;
	}

	public int getDropDownVerticalOffset() {
		return dropDownVerticalOffset;
	}

	public void setDropDownVerticalOffset(int pixels) {
		dropDownVerticalOffset = pixels;
	}
}
