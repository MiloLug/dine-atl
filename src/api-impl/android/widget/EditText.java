/* SPDX-License-Identifier: MIT AND Apache-2.0 */
/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/widget/TextView.java at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md
 */

package android.widget;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Rect;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.Selection;
import android.text.SpannedString;
import android.text.TextUtils;
import android.text.method.DateKeyListener;
import android.text.method.DateTimeKeyListener;
import android.text.method.DialerKeyListener;
import android.text.method.DigitsKeyListener;
import android.text.method.KeyListener;
import android.text.method.PasswordTransformationMethod;
import android.text.method.TimeKeyListener;
import android.util.AttributeSet;
import android.view.ATLInput;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;

import com.android.internal.R;

/* The toolkit's own text field. It applies the user's edits at once and reports them (atlEdited);
 * the Editable is the truth, and sync() answers when the field shows something else. */
public class EditText extends TextView {
	// the slot's ui_keyboard, ui_return_key and ui_autocap: C reads them from the generated header
	private static final int KEYBOARD_TEXT = 0;
	private static final int KEYBOARD_NUMBER = 1;
	private static final int KEYBOARD_DECIMAL = 2;
	private static final int KEYBOARD_PHONE = 3;
	private static final int KEYBOARD_EMAIL = 4;
	private static final int KEYBOARD_URL = 5;
	private static final int KEYBOARD_DATETIME = 6;

	private static final int RETURN_DEFAULT = 0;
	private static final int RETURN_DONE = 1;
	private static final int RETURN_GO = 2;
	private static final int RETURN_SEARCH = 3;
	private static final int RETURN_NEXT = 4;
	private static final int RETURN_SEND = 5;

	private static final int AUTOCAP_NONE = 0;
	private static final int AUTOCAP_WORDS = 1;
	private static final int AUTOCAP_SENTENCES = 2;
	private static final int AUTOCAP_CHARACTERS = 3;

	// android:numeric's flags
	private static final int SIGNED = 2;
	private static final int DECIMAL = 4;

	/* TextView's constructor calls setText and setHint: an initializer on a field these use would
	 * undo what they stored */

	private boolean mConstructed;
	private KeyListener mKeyListener;

	private String mFieldText; // what the field holds; null is "", its text when made
	private int mFieldStart, mFieldEnd;
	private int mLastReport;
	private boolean mApplyingReport;
	private boolean mResizePending;
	private Runnable mSync; // posted while not null

	private boolean mHidesSoftInputOnFocus;
	private boolean mEnterDown;

	public EditText(Context context) {
		this(context, null);
	}

	// editTextStyle would put a theme's background over the native look
	public EditText(Context context, AttributeSet attrs) {
		this(context, attrs, 0);
	}

	public EditText(Context context, AttributeSet attrs, int defStyleAttr) {
		this(context, attrs, defStyleAttr, 0);
	}

	public EditText(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		super(context, attrs, defStyleAttr, defStyleRes);
		TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.TextView, defStyleAttr, defStyleRes);
		readInput(a);
		inputContentType |= a.hasValue(R.styleable.TextView_imeOptions);
		a.recycle();

		a = context.obtainStyledAttributes(attrs, R.styleable.View, defStyleAttr, defStyleRes);
		if (!a.hasValue(R.styleable.View_focusable))
			setFocusable(true);
		if (!a.hasValue(R.styleable.View_focusableInTouchMode) && isFocusable())
			setFocusableInTouchMode(true);
		if (!a.hasValue(R.styleable.View_clickable))
			setClickable(true);
		if (!a.hasValue(R.styleable.View_longClickable))
			setLongClickable(true);
		a.recycle();

		mConstructed = true;
		filterEdits(getText());
		atlSendConfig();
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private void readInput(TypedArray a) {
		int type = super.getInputType();
		CharSequence digits = a.getText(R.styleable.TextView_digits);
		int numeric = a.getInt(R.styleable.TextView_numeric, 0);
		if (digits != null) {
			mKeyListener = DigitsKeyListener.getInstance(digits.toString());
			if (type == InputType.TYPE_NULL)
				type = InputType.TYPE_CLASS_TEXT | multiLineFlag();
		} else if (type != InputType.TYPE_NULL) {
			mKeyListener = listenerFor(type);
		} else if (a.getBoolean(R.styleable.TextView_phoneNumber, false)) {
			mKeyListener = DialerKeyListener.getInstance();
			type = InputType.TYPE_CLASS_PHONE;
		} else if (numeric != 0) {
			mKeyListener = DigitsKeyListener.getInstance((numeric & SIGNED) != 0, (numeric & DECIMAL) != 0);
			type = mKeyListener.getInputType();
		} else if (a.getBoolean(R.styleable.TextView_editable, true)) {
			int[] caps = {0, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, InputType.TYPE_TEXT_FLAG_CAP_WORDS,
			              InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS};
			type = InputType.TYPE_CLASS_TEXT | caps[a.getInt(R.styleable.TextView_capitalize, 0)] | multiLineFlag();
		}
		if (a.getBoolean(R.styleable.TextView_password, false) && isText(type))
			type = type & ~InputType.TYPE_MASK_VARIATION | InputType.TYPE_TEXT_VARIATION_PASSWORD;
		super.setRawInputType(type);
	}

	@Override
	protected native long native_constructor(Context context, AttributeSet attrs);

	/* text and selection */

	@Override
	public Editable getText() {
		if (super.getEditableText() == null)
			super.setText(super.getText(), BufferType.EDITABLE);
		return super.getEditableText();
	}

	@Override
	public void setText(CharSequence text, BufferType type) {
		super.setText(text, BufferType.EDITABLE);
	}

	public void selectAll() {
		Selection.selectAll(getText());
	}

	public void extendSelection(int index) {
		Selection.extendSelection(getText(), index);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	@Override
	public void setEllipsize(TextUtils.TruncateAt ellipsis) {
		if (ellipsis == TextUtils.TruncateAt.MARQUEE)
			throw new IllegalArgumentException("EditText cannot use the ellipsize mode TextUtils.TruncateAt.MARQUEE");
		super.setEllipsize(ellipsis);
	}

	@Override
	public void setFilters(InputFilter[] filters) {
		super.setFilters(filters);
		filterEdits(getText());
	}

	// the key listener filters after the app's filters, and only edits: setText takes any text
	private void filterEdits(Editable text) {
		InputFilter[] filters = getFilters();
		if (mKeyListener instanceof InputFilter) {
			InputFilter[] all = new InputFilter[filters.length + 1];
			System.arraycopy(filters, 0, all, 0, filters.length);
			all[filters.length] = (InputFilter)mKeyListener;
			filters = all;
		}
		text.setFilters(filters);
	}

	@Override
	void atlEditableCreated(Editable editable) {
		filterEdits(editable);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	@Override
	CharSequence atlFiltered(CharSequence text) {
		for (InputFilter filter : getFilters()) {
			CharSequence out = filter.filter(text, 0, text.length(), new SpannedString(""), 0, 0);
			if (out != null)
				text = out;
		}
		return text;
	}

	@Override
	void atlTextReplaced(CharSequence text) {
		Selection.setSelection((Editable)text, 0);
		scheduleSync();
	}

	@Override
	void atlTextChanged() {
		scheduleSync();
	}

	@Override
	void atlSpanChanged(Object what) {
		if (what == Selection.SELECTION_START || what == Selection.SELECTION_END)
			scheduleSync();
	}

	// the field gets its text from sync()
	@Override
	void sendText() {}

	@Override
	void runsChanged() {}

	// the field's size follows its text, which it has only after sync()
	@Override
	void checkForResize() {
		mResizePending = true;
		scheduleSync();
	}

	private void scheduleSync() {
		if (mApplyingReport || mSync != null)
			return;
		mSync = new Runnable() {
			@Override
			public void run() {
				mSync = null;
				sync();
			}
		};
		post(mSync);
	}

	private void sync() {
		Editable text = getText();
		String now = text.toString();
		int start = Math.max(Selection.getSelectionStart(text), 0);
		int end = Math.max(Selection.getSelectionEnd(text), 0);
		boolean sameText = now.equals(mFieldText != null ? mFieldText : "");
		if (!sameText || start != mFieldStart || end != mFieldEnd) {
			mFieldText = now;
			mFieldStart = start;
			mFieldEnd = end;
			native_setState(now, start, end, mLastReport);
		}
		if (!sameText || mResizePending) {
			mResizePending = false;
			super.checkForResize();
		}
	}

	/**
	 * @hide the user's edit in the field: its text and selection before and after, UTF-16, and the
	 * report's number
	 */
	public void atlEdited(String before, int beforeStart, int beforeEnd, String after, int start, int end, int seq) {
		mLastReport = seq;
		mFieldText = after;
		mFieldStart = start;
		mFieldEnd = end;
		mApplyingReport = true;
		try {
			if (!before.equals(after))
				applyEdit(before, Math.min(beforeStart, beforeEnd), Math.max(beforeStart, beforeEnd), after, start, end);
			else if (start != beforeStart || end != beforeEnd)
				select(start, end);
		} finally {
			mApplyingReport = false;
		}
		if (mSync != null) {
			removeCallbacks(mSync);
			mSync = null;
		}
		sync();
	}

	private void select(int start, int end) {
		Editable text = getText();
		int length = text.length();
		Selection.setSelection(text, Math.max(0, Math.min(start, length)), Math.max(0, Math.min(end, length)));
	}

	// the change moves along with the selection it was made at: Java's may differ from the field's by now
	private void applyEdit(String before, int selStart, int selEnd, String after, int start, int end) {
		int[] change = changedRange(before, selStart, selEnd, after, Math.min(start, end));
		String inserted = after.substring(change[0], change[2]);

		Editable text = getText();
		int length = text.length();
		int caret = Math.max(Selection.getSelectionStart(text), 0), other = Math.max(Selection.getSelectionEnd(text), 0);
		int from = clamp(Math.min(caret, other) + change[0] - selStart, length);
		int to = Math.max(from, clamp(Math.max(caret, other) + change[1] - selEnd, length));
		if (splitsPair(text, from))
			from--;
		if (splitsPair(text, to))
			to++;

		// set before the replacement, as BaseInputConnection does: spans, filters and watchers decide where it ends
		Selection.setSelection(text, to);
		text.replace(from, to, inserted);

		text = getText();
		int typedEnd = from + inserted.length();
		boolean untouched = text.length() == length - (to - from) + inserted.length()
		                    && Selection.getSelectionStart(text) == typedEnd && Selection.getSelectionEnd(text) == typedEnd;
		if (untouched)
			select(from + start - change[0], from + end - change[0]);
	}

	// {start, end in before, end in after}
	private static int[] changedRange(String before, int selStart, int selEnd, String after, int caret) {
		int shorter = Math.min(before.length(), after.length());
		int prefix = 0, suffix = 0;
		while (prefix < shorter && before.charAt(prefix) == after.charAt(prefix))
			prefix++;
		while (suffix < shorter && before.charAt(before.length() - 1 - suffix) == after.charAt(after.length() - 1 - suffix))
			suffix++;

		int tail = before.length() - selEnd;
		if (prefix >= selStart && suffix >= tail && selStart + tail <= after.length())
			return new int[] {selStart, selEnd, after.length() - tail};

		// among equal characters ("aa" to "a") the change is the one next to the caret
		if (prefix + suffix > shorter)
			prefix = Math.max(shorter - suffix, Math.min(prefix, Math.min(selStart, caret)));
		suffix = Math.min(suffix, shorter - prefix);
		if (splitsPair(before, prefix) || splitsPair(after, prefix))
			prefix--;
		if (splitsPair(before, before.length() - suffix) || splitsPair(after, after.length() - suffix))
			suffix--;
		return new int[] {prefix, before.length() - suffix, after.length() - suffix};
	}

	private static boolean splitsPair(CharSequence text, int at) {
		return at > 0 && at < text.length() && Character.isSurrogatePair(text.charAt(at - 1), text.charAt(at));
	}

	private static int clamp(int value, int max) {
		return Math.max(0, Math.min(value, max));
	}

	/* input type, key listener and the field's configuration */

	private static boolean isText(int type) {
		return (type & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT;
	}

	private int multiLineFlag() {
		return single_line ? 0 : InputType.TYPE_TEXT_FLAG_MULTI_LINE;
	}

	// null for text, where AOSP has a TextKeyListener
	private static KeyListener listenerFor(int type) {
		switch (type & InputType.TYPE_MASK_CLASS) {
			case InputType.TYPE_CLASS_NUMBER:
				return DigitsKeyListener.getInstance((type & InputType.TYPE_NUMBER_FLAG_SIGNED) != 0,
				                                     (type & InputType.TYPE_NUMBER_FLAG_DECIMAL) != 0);
			case InputType.TYPE_CLASS_PHONE:
				return DialerKeyListener.getInstance();
			case InputType.TYPE_CLASS_DATETIME:
				switch (type & InputType.TYPE_MASK_VARIATION) {
					case InputType.TYPE_DATETIME_VARIATION_DATE:
						return DateKeyListener.getInstance();
					case InputType.TYPE_DATETIME_VARIATION_TIME:
						return TimeKeyListener.getInstance();
					default:
						return DateTimeKeyListener.getInstance();
				}
			default:
				return null;
		}
	}

	@Override
	public void setInputType(int type) {
		mKeyListener = listenerFor(type);
		super.setInputType(type);
		filterEdits(getText());
		atlSendConfig();
	}

	@Override
	public void setRawInputType(int type) {
		super.setRawInputType(type);
		atlSendConfig();
	}

	@Override
	public KeyListener getKeyListener() {
		return mKeyListener;
	}

	// not TextView's, which stops a view without a listener from taking focus: AOSP's EditText keeps its
	// movement method and so its focus
	@Override
	public void setKeyListener(KeyListener input) {
		mKeyListener = input;
		int type = input != null ? input.getInputType() : InputType.TYPE_NULL;
		if (isText(type))
			type = type & ~InputType.TYPE_TEXT_FLAG_MULTI_LINE | multiLineFlag();
		super.setRawInputType(type);
		filterEdits(getText());
		atlSendConfig();
	}

	@Override
	public void setSingleLine(boolean singleLine) {
		super.setSingleLine(singleLine);
		int type = getInputType();
		if (isText(type))
			super.setRawInputType(type & ~InputType.TYPE_TEXT_FLAG_MULTI_LINE | multiLineFlag());
		atlSendConfig();
	}

	@Override
	public void setImeOptions(int imeOptions) {
		super.setImeOptions(imeOptions);
		inputContentType = true;
		atlSendConfig();
	}

	@Override
	public void setHint(CharSequence hint) {
		super.setHint(hint);
		atlSendConfig();
	}

	@Override
	void transformationChanged() {
		atlSendConfig();
	}

	@Override
	public void setFocusable(int focusable) {
		super.setFocusable(focusable);
		atlSendConfig();
	}

	@Override
	public void setFocusableInTouchMode(boolean focusableInTouchMode) {
		super.setFocusableInTouchMode(focusableInTouchMode);
		atlSendConfig();
	}

	@Override
	public void setShowSoftInputOnFocus(boolean show) {
		mHidesSoftInputOnFocus = !show;
		atlSendConfig();
	}

	@Override
	public boolean onCheckIsTextEditor() {
		return getInputType() != InputType.TYPE_NULL;
	}

	/** @hide sends the field its keyboard, return key, hint and what a tap may do */
	public void atlSendConfig() {
		if (!mConstructed)
			return;
		int type = getInputType();
		boolean hidden = getTransformationMethod() instanceof PasswordTransformationMethod;
		boolean secure = hidden || isPassword(type);
		CharSequence hint = getHint();
		native_setConfig(keyboardFor(type), returnKey(), capitalsFor(type), secure, hidden, isMultiLine(type), !secure && isProse(type),
		                 isFocusable() && isFocusableInTouchMode(), !mHidesSoftInputOnFocus && onCheckIsTextEditor(),
		                 onCheckIsTextEditor(), hint != null ? hint.toString() : null);
	}

	private static int keyboardFor(int type) {
		switch (type & InputType.TYPE_MASK_CLASS) {
			case InputType.TYPE_CLASS_NUMBER:
				if ((type & InputType.TYPE_NUMBER_FLAG_SIGNED) != 0)
					return KEYBOARD_DATETIME; // the number pads have no minus sign
				return (type & InputType.TYPE_NUMBER_FLAG_DECIMAL) != 0 ? KEYBOARD_DECIMAL : KEYBOARD_NUMBER;
			case InputType.TYPE_CLASS_PHONE:
				return KEYBOARD_PHONE;
			case InputType.TYPE_CLASS_DATETIME:
				return KEYBOARD_DATETIME;
			case InputType.TYPE_CLASS_TEXT:
				switch (type & InputType.TYPE_MASK_VARIATION) {
					case InputType.TYPE_TEXT_VARIATION_URI:
						return KEYBOARD_URL;
					case InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS:
					case InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS:
						return KEYBOARD_EMAIL;
				}
		}
		return KEYBOARD_TEXT;
	}

	private static int capitalsFor(int type) {
		if (!isText(type))
			return AUTOCAP_NONE;
		if ((type & InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0)
			return AUTOCAP_CHARACTERS;
		if ((type & InputType.TYPE_TEXT_FLAG_CAP_WORDS) != 0)
			return AUTOCAP_WORDS;
		return (type & InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0 ? AUTOCAP_SENTENCES : AUTOCAP_NONE;
	}

	private static boolean isMultiLine(int type) {
		return isText(type) && (type & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
	}

	private static boolean isPassword(int type) {
		int variation = type & InputType.TYPE_MASK_VARIATION;
		if (isText(type))
			return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
			       || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
		return (type & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER
		       && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static boolean isProse(int type) {
		if (!isText(type) || (type & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0)
			return false;
		int variation = type & InputType.TYPE_MASK_VARIATION;
		return variation == InputType.TYPE_TEXT_VARIATION_NORMAL
		       || variation == InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT
		       || variation == InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE
		       || variation == InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
		       || variation == InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT;
	}

	private int returnKey() {
		if (isMultiLine(getInputType()) || (getImeOptions() & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0)
			return RETURN_DEFAULT;
		switch (imeAction()) {
			case EditorInfo.IME_ACTION_GO:
				return RETURN_GO;
			case EditorInfo.IME_ACTION_SEARCH:
				return RETURN_SEARCH;
			case EditorInfo.IME_ACTION_SEND:
				return RETURN_SEND;
			case EditorInfo.IME_ACTION_NEXT:
				return RETURN_NEXT;
			case EditorInfo.IME_ACTION_DONE:
				return RETURN_DONE;
			default:
				return RETURN_DEFAULT;
		}
	}

	private int imeAction() {
		int action = getImeOptions() & EditorInfo.IME_MASK_ACTION;
		if (action != EditorInfo.IME_ACTION_UNSPECIFIED)
			return action;
		return focusSearch(FOCUS_DOWN) != null ? EditorInfo.IME_ACTION_NEXT : EditorInfo.IME_ACTION_DONE;
	}

	/* keys, focus and the keyboard */

	/** @hide the toolkit's return key */
	public void atlEditorAction() {
		int action = imeAction();
		if (action != EditorInfo.IME_ACTION_NONE && (getImeOptions() & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0) {
			onEditorAction(action);
			return;
		}
		long down = SystemClock.uptimeMillis();
		for (int keyAction : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
			ATLInput.dispatchKeyFromIme(this, new KeyEvent(down, SystemClock.uptimeMillis(), keyAction, KeyEvent.KEYCODE_ENTER, 0, 0,
			    KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_SOFT_KEYBOARD | KeyEvent.FLAG_KEEP_TOUCH_MODE));
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private boolean advancesFocusOnEnter(KeyEvent event) {
		if ((event.getFlags() & KeyEvent.FLAG_EDITOR_ACTION) != 0)
			return true;
		if (!onCheckIsTextEditor())
			return false;
		int variation = getInputType() & InputType.TYPE_MASK_VARIATION;
		return single_line || isText(getInputType())
		                          && (variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
		                              || variation == InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT);
	}

	// the key listener gets no keys: the toolkit has put the characters into the field
	/* Copyright (C) 2006 The Android Open Source Project */
	@Override
	public boolean onKeyDown(int keyCode, KeyEvent event) {
		if (isEnabled() && keyCode == KeyEvent.KEYCODE_ENTER && event.hasNoModifiers()) {
			if (editorActionListener != null && editorActionListener.onEditorAction(this, EditorInfo.IME_NULL, event)) {
				mEnterDown = true;
				return true;
			}
			if (advancesFocusOnEnter(event) && !hasOnClickListeners())
				return true;
		}
		return super.onKeyDown(keyCode, event);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	@Override
	public boolean onKeyUp(int keyCode, KeyEvent event) {
		if (!isEnabled() || !event.hasNoModifiers())
			return super.onKeyUp(keyCode, event);

		if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER && !hasOnClickListeners() && onCheckIsTextEditor() && !mHidesSoftInputOnFocus) {
			InputMethodManager.atlOf(getContext()).showSoftInput(this, 0);
		} else if (keyCode == KeyEvent.KEYCODE_ENTER) {
			if (mEnterDown) {
				mEnterDown = false;
				if (editorActionListener != null && editorActionListener.onEditorAction(this, EditorInfo.IME_NULL, event))
					return true;
			}
			if (advancesFocusOnEnter(event) && !hasOnClickListeners()) {
				View next = focusSearch(FOCUS_DOWN);
				if (next != null) {
					if (!next.requestFocus(FOCUS_DOWN))
						throw new IllegalStateException("focus search returned a view that wasn't able to take focus!");
					super.onKeyUp(keyCode, event);
					return true;
				}
				InputMethodManager imm = InputMethodManager.atlOf(getContext());
				if ((event.getFlags() & KeyEvent.FLAG_EDITOR_ACTION) != 0 && imm.isActive(this))
					imm.hideSoftInputFromWindow(getWindowToken(), 0);
			}
		}
		return super.onKeyUp(keyCode, event);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	@Override
	public boolean onTouchEvent(MotionEvent event) {
		boolean handled = super.onTouchEvent(event);
		if (event.getActionMasked() != MotionEvent.ACTION_UP || !isFocused() || !isEnabled() || !onCheckIsTextEditor())
			return handled;
		if (!mHidesSoftInputOnFocus)
			InputMethodManager.atlOf(getContext()).showSoftInput(this, 0);
		return true;
	}

	@Override
	protected void onFocusChanged(boolean gainFocus, int direction, Rect previouslyFocusedRect) {
		super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
		InputMethodManager imm = InputMethodManager.atlOf(getContext());
		if (gainFocus)
			imm.atlFocusIn(this);
		else
			imm.atlFocusOut(this);
	}

	/** @hide the toolkit's field got or lost its focus; keyboard: it shows one with it */
	public void atlToolkitFocus(boolean focused, boolean keyboard) {
		InputMethodManager.atlOf(getContext()).atlToolkitFocus(this, focused, keyboard);
	}

	/** @hide Java's focus did not follow the toolkit's: the toolkit's goes back */
	public void atlToolkitFocusRefused() {
		atlSetKeyboard(false);
		post(new Runnable() { // the toolkit is still inside its own focus change
			@Override
			public void run() {
				if (isFocused())
					return;
				native_setFocused(widget, false);
				View focus = getRootView().findFocus();
				if (focus != null)
					focus.atlToolkitRefocus();
			}
		});
	}

	/** @hide makes this the field the toolkit's keyboard types into, or takes it away; whether one shows */
	public boolean atlSetKeyboard(boolean shown) {
		if (shown)
			atlSendConfig();
		return native_setKeyboard(shown);
	}

	private native void native_setConfig(int keyboard, int returnKey, int autocap, boolean secure, boolean hidden, boolean multiline,
	                                     boolean autocorrect, boolean tapFocus, boolean tapKeyboard, boolean editable, String hint);
	private native void native_setState(String text, int start, int end, int ack);
	private native boolean native_setKeyboard(boolean shown);
}
