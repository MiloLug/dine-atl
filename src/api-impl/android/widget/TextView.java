/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/widget/TextView.java at android-security-10.0.0_r75, Apache License 2.0;
 * see licensing/AOSP.md.
 */
package android.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputFilter;
import android.text.Layout;
import android.text.Selection;
import android.text.SpanWatcher;
import android.text.Spannable;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristic;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.KeyListener;
import android.text.method.LinkMovementMethod;
import android.text.method.MovementMethod;
import android.text.method.PasswordTransformationMethod;
import android.text.method.TransformationMethod;
import android.text.style.CharacterStyle;
import android.text.style.ForegroundColorSpan;
import android.text.style.MetricAffectingSpan;
import android.text.style.URLSpan;
import android.text.util.Linkify;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.ATLInput;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;

/* The toolkit's text node measures and draws the text. */
public class TextView extends View {
	// android_widget_TextView.c reads these through the generated header
	private static final int RUN_INTS = 7, RUN_FLOATS = 3;
	private static final int RUN_COLOR = 1, RUN_BACKGROUND = 2, RUN_SIZE = 4, RUN_STYLE = 8, RUN_FAMILY = 16,
	                         RUN_UNDERLINE = 32, RUN_STRIKE = 64, RUN_BASELINE = 128, RUN_SCALE_X = 256;
	private static final int ELLIPSIZE_NONE = 0, ELLIPSIZE_START = 1, ELLIPSIZE_MIDDLE = 2, ELLIPSIZE_END = 3;

	private static final int LINES = 1, PIXELS = 2;
	private static final int DEFAULT_COLOR = 0xff000000;
	private static final int CHANGE_WATCHER_PRIORITY = 100;
	// compound drawables: the four sides, then the two that follow the layout direction
	private static final int LEFT = 0, TOP = 1, RIGHT = 2, BOTTOM = 3, START = 4, END = 5;

	public enum BufferType {
		NORMAL,
		SPANNABLE,
		EDITABLE,
	}

	public interface OnEditorActionListener {
		boolean onEditorAction(TextView v, int actionId, KeyEvent event);
	}

	// EditText reads these
	boolean single_line;
	OnEditorActionListener editorActionListener;
	boolean inputContentType;

	private final TextPaint mTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final TextPaint mRunPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

	private CharSequence mText = "";
	private CharSequence mTransformed = "";
	private CharSequence mHint;
	private BufferType mBufferType = BufferType.NORMAL;
	private Editable.Factory mEditableFactory = Editable.Factory.getInstance();
	private final Spannable.Factory mSpannableFactory = Spannable.Factory.getInstance();
	private InputFilter[] mFilters = new InputFilter[0];
	private ArrayList<TextWatcher> mListeners;
	private ChangeWatcher mChangeWatcher;
	private TransformationMethod mTransformation;
	private MovementMethod mMovement;
	private KeyListener mKeyListener;
	private Layout mLayout;

	private ColorStateList mTextColor = ColorStateList.valueOf(DEFAULT_COLOR);
	private ColorStateList mHintTextColor;
	private ColorStateList mLinkTextColor;
	private int mCurTextColor = DEFAULT_COLOR;
	private int mCurHintTextColor = DEFAULT_COLOR;
	private int mHighlightColor = 0x6633b5e5;
	// the node keeps the toolkit's colour until the app gives one
	private boolean mTextColorGiven;
	private boolean mShowsHintColor;

	private int mGravity = Gravity.CENTER;
	private int mMinimum, mMaximum = Integer.MAX_VALUE;
	private int mMinMode = LINES, mMaxMode = LINES;
	private int mTextMinWidth, mTextMaxWidth = Integer.MAX_VALUE;
	private float mSpacingMult = 1.0f, mSpacingAdd = 0.0f;
	private boolean mIncludePad = true;
	private TextUtils.TruncateAt mEllipsize;
	private boolean mHorizontallyScrolling;

	private final Drawable[] mCompound = new Drawable[6];
	// width of a side's drawable, height for the top and bottom ones; gtk's snapshot changes bounds
	private final int[] mCompoundSize = new int[6];
	private int mDrawablePadding;
	private ColorStateList mDrawableTint;
	private boolean mHasDrawableTint;

	private int mAutoLinkMask;
	private boolean mLinksClickable = true;
	private boolean mTextSelectable;
	private boolean mSelectAllOnFocus;
	private int mInputType;
	private int mImeOptions;
	private Bundle mInputExtras;
	private CharSequence mError;
	private boolean mErrorWasChanged;
	private int mBreakStrategy;
	private int mHyphenationFrequency;

	public TextView(Context context) {
		this(context, null);
	}

	// Widget.TextView is not the default style here
	public TextView(Context context, AttributeSet attrs) {
		this(context, attrs, 0);
	}

	public TextView(Context context, AttributeSet attrs, int defStyleAttr) {
		this(context, attrs, defStyleAttr, 0);
	}

	/* EditText's fields are not set yet: of the methods it overrides, call only setText and setHint */
	public TextView(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		super(context, attrs, defStyleAttr, defStyleRes);
		haveCustomMeasure = false;
		mTextPaint.density = context.getResources().getDisplayMetrics().density;
		float nodeSize = native_getTextSize();
		if (nodeSize > 0)
			mTextPaint.setTextSize(nodeSize);
		mHintTextColor = themeColor(android.R.attr.textColorHint);
		mLinkTextColor = themeColor(android.R.attr.textColorLink);
		updateTextColors(false);
		readAttributes(context, attrs, defStyleAttr, defStyleRes);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private void readAttributes(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		Appearance appearance = new Appearance();
		TypedArray a = context.obtainStyledAttributes(attrs, com.android.internal.R.styleable.TextViewAppearance,
		                                              defStyleAttr, defStyleRes);
		int appearanceId = a.getResourceId(com.android.internal.R.styleable.TextViewAppearance_textAppearance, -1);
		a.recycle();
		if (appearanceId != -1) {
			a = context.obtainStyledAttributes(appearanceId, com.android.internal.R.styleable.TextAppearance);
			appearance.read(a, Appearance.OF_APPEARANCE);
			a.recycle();
		}
		// a default style's appearance would upper-case ToggleButton but not Button, which takes no style
		a = context.obtainStyledAttributes(attrs, com.android.internal.R.styleable.TextViewAppearance);
		if (a.getResourceId(com.android.internal.R.styleable.TextViewAppearance_textAppearance, -1) != appearanceId)
			appearance.allCaps = false;
		a.recycle();

		a = context.obtainStyledAttributes(attrs, com.android.internal.R.styleable.TextView, defStyleAttr, defStyleRes);
		appearance.read(a, Appearance.OF_VIEW);
		CharSequence text = a.getText(com.android.internal.R.styleable.TextView_text);
		CharSequence hint = a.getText(com.android.internal.R.styleable.TextView_hint);
		int buffer = a.getInt(com.android.internal.R.styleable.TextView_bufferType, 0);
		int ellipsize = a.getInt(com.android.internal.R.styleable.TextView_ellipsize, -1);
		boolean singleLine = a.getBoolean(com.android.internal.R.styleable.TextView_singleLine, false);
		boolean password = a.getBoolean(com.android.internal.R.styleable.TextView_password, false);
		int maxLength = a.getInt(com.android.internal.R.styleable.TextView_maxLength, -1);
		mInputType = a.getInt(com.android.internal.R.styleable.TextView_inputType, EditorInfo.TYPE_NULL);
		mImeOptions = a.getInt(com.android.internal.R.styleable.TextView_imeOptions, EditorInfo.IME_NULL);
		mAutoLinkMask = a.getInt(com.android.internal.R.styleable.TextView_autoLink, 0);
		mLinksClickable = a.getBoolean(com.android.internal.R.styleable.TextView_linksClickable, true);
		mSelectAllOnFocus = a.getBoolean(com.android.internal.R.styleable.TextView_selectAllOnFocus, false);
		if (a.hasValue(com.android.internal.R.styleable.TextView_gravity))
			setGravity(a.getInt(com.android.internal.R.styleable.TextView_gravity, mGravity));
		mSpacingAdd = a.getDimensionPixelSize(com.android.internal.R.styleable.TextView_lineSpacingExtra, 0);
		mSpacingMult = a.getFloat(com.android.internal.R.styleable.TextView_lineSpacingMultiplier, mSpacingMult);
		mIncludePad = a.getBoolean(com.android.internal.R.styleable.TextView_includeFontPadding, true);
		if (a.hasValue(com.android.internal.R.styleable.TextView_enabled))
			setEnabled(a.getBoolean(com.android.internal.R.styleable.TextView_enabled, true));
		readLimits(a);
		readDrawables(a);
		boolean selectable = a.getBoolean(com.android.internal.R.styleable.TextView_textIsSelectable, false);
		a.recycle();

		if (mInputType != EditorInfo.TYPE_NULL)
			singleLine = !isMultilineInputType(mInputType);
		if (password || isPasswordInputType(mInputType)) {
			mTransformation = PasswordTransformationMethod.getInstance();
			appearance.typeface = Appearance.MONOSPACE;
			appearance.family = null;
		} else if (appearance.allCaps) {
			mTransformation = new AllCaps();
		}
		apply(appearance);
		if (maxLength >= 0)
			mFilters = new InputFilter[] {new InputFilter.LengthFilter(maxLength)};
		if (ellipsize > 0) {
			TextUtils.TruncateAt[] ellipsizes = {TextUtils.TruncateAt.START, TextUtils.TruncateAt.MIDDLE,
			                                     TextUtils.TruncateAt.END, TextUtils.TruncateAt.MARQUEE};
			setEllipsize(ellipsizes[ellipsize - 1]);
		}
		if (singleLine)
			applySingleLine(true);

		setText(text != null ? text : "", BufferType.values()[buffer]);
		if (hint != null)
			setHint(hint);
		if (selectable)
			setTextIsSelectable(true);
	}

	private void readLimits(TypedArray a) {
		int lines = a.getInt(com.android.internal.R.styleable.TextView_maxLines, -1);
		if (lines != -1)
			setMaxLines(lines);
		int pixels = a.getDimensionPixelSize(com.android.internal.R.styleable.TextView_maxHeight, -1);
		if (pixels != -1)
			setMaxHeight(pixels);
		lines = a.getInt(com.android.internal.R.styleable.TextView_lines, -1);
		if (lines != -1)
			setLines(lines);
		pixels = a.getDimensionPixelSize(com.android.internal.R.styleable.TextView_height, -1);
		if (pixels != -1)
			setHeight(pixels);
		lines = a.getInt(com.android.internal.R.styleable.TextView_minLines, -1);
		if (lines != -1)
			setMinLines(lines);
		pixels = a.getDimensionPixelSize(com.android.internal.R.styleable.TextView_minHeight, -1);
		if (pixels != -1)
			setMinHeight(pixels);
		pixels = a.getDimensionPixelSize(com.android.internal.R.styleable.TextView_maxWidth, -1);
		if (pixels != -1)
			setMaxWidth(pixels);
		pixels = a.getDimensionPixelSize(com.android.internal.R.styleable.TextView_minWidth, -1);
		if (pixels != -1)
			setMinWidth(pixels);
		pixels = a.getDimensionPixelSize(com.android.internal.R.styleable.TextView_width, -1);
		if (pixels != -1)
			setWidth(pixels);
	}

	private void readDrawables(TypedArray a) {
		mDrawablePadding = a.getDimensionPixelSize(com.android.internal.R.styleable.TextView_drawablePadding, 0);
		mHasDrawableTint = a.hasValue(com.android.internal.R.styleable.TextView_drawableTint);
		mDrawableTint = a.getColorStateList(com.android.internal.R.styleable.TextView_drawableTint);
		Drawable[] drawables = {
		    a.getDrawable(com.android.internal.R.styleable.TextView_drawableLeft),
		    a.getDrawable(com.android.internal.R.styleable.TextView_drawableTop),
		    a.getDrawable(com.android.internal.R.styleable.TextView_drawableRight),
		    a.getDrawable(com.android.internal.R.styleable.TextView_drawableBottom),
		    a.getDrawable(com.android.internal.R.styleable.TextView_drawableStart),
		    a.getDrawable(com.android.internal.R.styleable.TextView_drawableEnd),
		};
		for (Drawable drawable : drawables) {
			if (drawable != null) {
				setIntrinsicBounds(drawables);
				assignDrawables(drawables);
				return;
			}
		}
	}

	@Override
	protected native long native_constructor(Context context, AttributeSet attrs);
	private native void native_setText(String text, int[] runInts, float[] runFloats);
	private native void native_setTextSize(float size);
	private native float native_getTextSize();
	public final native void native_setTextColor(int color);
	private native void native_setTextStyle(int style);
	private native void native_setEllipsize(int ellipsize);
	private native void native_setLines(int min, int max);
	private native void native_setCompoundDrawables(long widget, long left, long top, long right, long bottom);
	private native void native_setSelectable(boolean selectable);

	public CharSequence getText() {
		return mText;
	}

	public int length() {
		return mText.length();
	}

	public Editable getEditableText() {
		return mText instanceof Editable ? (Editable)mText : null;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public final void setText(CharSequence text) {
		setText(text, mBufferType);
	}

	public final void setText(int resid) {
		setText(getContext().getResources().getText(resid));
	}

	public final void setText(int resid, BufferType type) {
		setText(getContext().getResources().getText(resid), type);
	}

	public final void setText(char[] text, int start, int len) {
		setText(new String(text, start, len), mBufferType);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void setText(CharSequence text, BufferType type) {
		text = text != null ? atlFiltered(text) : "";

		if (mListeners != null) {
			for (int i = 0; i < mListeners.size(); i++)
				mListeners.get(i).beforeTextChanged(mText, 0, mText.length(), text.length());
		}
		boolean notifyAfter = mListeners != null && !mListeners.isEmpty();
		int oldLength = mText.length();

		if (type == BufferType.EDITABLE || getKeyListener() != null || notifyAfter) {
			Editable editable = mEditableFactory.newEditable(text);
			atlEditableCreated(editable);
			text = editable;
		} else if (type == BufferType.SPANNABLE || mMovement != null) {
			text = mSpannableFactory.newSpannable(text);
		} else {
			text = TextUtils.stringOrSpannedString(text);
		}

		if (mAutoLinkMask != 0) {
			Spannable linked = text instanceof Spannable ? (Spannable)text : mSpannableFactory.newSpannable(text);
			if (Linkify.addLinks(linked, mAutoLinkMask) && linked.getSpans(0, linked.length(), URLSpan.class).length > 0) {
				text = linked;
				type = type == BufferType.EDITABLE ? BufferType.EDITABLE : BufferType.SPANNABLE;
				mText = text;
				if (mLinksClickable && !mTextSelectable)
					setMovementMethod(LinkMovementMethod.getInstance());
			}
		}

		mBufferType = type;
		mText = text;
		transform();
		mLayout = null;
		int length = text.length();

		if (text instanceof Spannable) {
			Spannable spannable = (Spannable)text;
			// another view's watcher came along with a copied buffer
			for (ChangeWatcher watcher : spannable.getSpans(0, spannable.length(), ChangeWatcher.class))
				spannable.removeSpan(watcher);
			if (mChangeWatcher == null)
				mChangeWatcher = new ChangeWatcher();
			spannable.setSpan(mChangeWatcher, 0, length,
			                  Spanned.SPAN_INCLUSIVE_INCLUSIVE | (CHANGE_WATCHER_PRIORITY << Spanned.SPAN_PRIORITY_SHIFT));
			if (mMovement != null)
				mMovement.initialize(this, spannable);
		}

		atlTextReplaced(mText);
		sendText();
		relayout();

		if (mListeners != null) {
			for (int i = 0; i < mListeners.size(); i++)
				mListeners.get(i).onTextChanged(text, 0, oldLength, length);
		}
		onTextChanged(text, 0, oldLength, length);
		if (notifyAfter) {
			for (int i = 0; i < mListeners.size(); i++)
				mListeners.get(i).afterTextChanged((Editable)text);
		}
		atlTextChanged();
	}

	public final void append(CharSequence text) {
		append(text, 0, text.length());
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void append(CharSequence text, int start, int end) {
		if (!(mText instanceof Editable))
			setText(mText, BufferType.EDITABLE);
		((Editable)mText).append(text, start, end);
		if (mAutoLinkMask != 0 && Linkify.addLinks((Spannable)mText, mAutoLinkMask)
		    && ((Spanned)mText).getSpans(0, mText.length(), URLSpan.class).length > 0 && mLinksClickable && !mTextSelectable)
			setMovementMethod(LinkMovementMethod.getInstance());
	}

	protected void onTextChanged(CharSequence text, int start, int lengthBefore, int lengthAfter) {}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void addTextChangedListener(TextWatcher watcher) {
		if (mListeners == null)
			mListeners = new ArrayList<TextWatcher>();
		mListeners.add(watcher);
	}

	public void removeTextChangedListener(TextWatcher watcher) {
		if (mListeners != null)
			mListeners.remove(watcher);
	}

	public final void setEditableFactory(Editable.Factory factory) {
		mEditableFactory = factory;
		setText(mText);
	}

	public void setFilters(InputFilter[] filters) {
		if (filters == null)
			throw new IllegalArgumentException();
		mFilters = filters;
		if (mText instanceof Editable)
			((Editable)mText).setFilters(filters);
	}

	public InputFilter[] getFilters() {
		return mFilters;
	}

	/* EditText's hooks, in the order setText calls them */

	CharSequence atlFiltered(CharSequence text) {
		return text;
	}

	void atlEditableCreated(Editable editable) {
		editable.setFilters(getFilters());
	}

	void atlTextReplaced(CharSequence text) {}

	// the last step of setText and of an edit
	void atlTextChanged() {}

	// for each span added, removed or changed on the view's own text
	void atlSpanChanged(Object what) {}

	// EditText sends its node's text itself
	void sendText() {
		if (mText.length() == 0 && mHint != null && mHint.length() > 0) {
			sendRuns(mHint, false);
			if (mHintTextColor != null) {
				mShowsHintColor = true;
				native_setTextColor(mCurHintTextColor);
			}
		} else {
			if (mShowsHintColor) {
				mShowsHintColor = false;
				sendColorAfterHint();
			}
			sendRuns(mTransformed, isAllCaps());
		}
	}

	// the node has no call that unsets a colour
	private void sendColorAfterHint() {
		if (mTextColorGiven) {
			native_setTextColor(mCurTextColor);
			return;
		}
		ColorStateList primary = themeColor(android.R.attr.textColorPrimary);
		if (primary != null)
			native_setTextColor(primary.getColorForState(getDrawableState(), primary.getDefaultColor()));
	}

	/* A run for each stretch between span edges whose look differs from what the node knows of the
	 * view: its size, style and colour. */
	private void sendRuns(CharSequence text, boolean allCaps) {
		int length = text.length();
		CharacterStyle[] spans = text instanceof Spanned ? ((Spanned)text).getSpans(0, length, CharacterStyle.class)
		                                                 : new CharacterStyle[0];
		int family = family(mTextPaint);
		int viewBits = (family != 0 ? RUN_FAMILY : 0) | (mTextPaint.isUnderlineText() ? RUN_UNDERLINE : 0)
		               | (mTextPaint.isStrikeThruText() ? RUN_STRIKE : 0);
		if (spans.length == 0 && viewBits == 0 && !allCaps) {
			native_setText(text.toString(), null, null);
			return;
		}
		int[] edges = new int[2 + 2 * spans.length];
		edges[1] = length;
		// each span position lookup scans all spans
		int[] starts = new int[spans.length], ends = new int[spans.length];
		for (int i = 0; i < spans.length; i++) {
			edges[2 + 2 * i] = starts[i] = ((Spanned)text).getSpanStart(spans[i]);
			edges[3 + 2 * i] = ends[i] = ((Spanned)text).getSpanEnd(spans[i]);
		}
		Arrays.sort(edges);
		// a subSequence of the text would copy the view's own watcher and call it back
		String plain = text.toString();
		StringBuilder shown = new StringBuilder(length);
		int[] ints = new int[RUN_INTS * (edges.length - 1)];
		float[] floats = new float[RUN_FLOATS * (edges.length - 1)];
		int runs = 0;
		for (int i = 0; i + 1 < edges.length; i++) {
			int start = edges[i], end = edges[i + 1];
			if (start == end)
				continue;
			String part = plain.substring(start, end);
			int from = shown.length();
			// uppercasing can change the length, so runs count in what is shown
			shown.append(allCaps ? part.toUpperCase(Locale.getDefault()) : part);

			TextPaint paint = mRunPaint;
			paint.set(mTextPaint);
			paint.setColor(mCurTextColor);
			paint.bgColor = 0;
			paint.baselineShift = 0;
			boolean colored = false;
			for (int k = 0; k < spans.length; k++) {
				if (starts[k] < end && ends[k] > start) {
					spans[k].updateDrawState(paint);
					colored |= spans[k] instanceof ForegroundColorSpan;
				}
			}

			int set = viewBits;
			if (colored || paint.getColor() != mCurTextColor)
				set |= RUN_COLOR;
			if (paint.bgColor != 0)
				set |= RUN_BACKGROUND;
			if (paint.getTextSize() != mTextPaint.getTextSize())
				set |= RUN_SIZE;
			if (style(paint) != style(mTextPaint))
				set |= RUN_STYLE;
			if (family(paint) != family)
				set |= RUN_FAMILY;
			if (paint.isUnderlineText())
				set |= RUN_UNDERLINE;
			if (paint.isStrikeThruText())
				set |= RUN_STRIKE;
			if (paint.baselineShift != 0)
				set |= RUN_BASELINE;
			if (paint.getTextScaleX() != mTextPaint.getTextScaleX())
				set |= RUN_SCALE_X;
			if (set == 0)
				continue;
			int[] run = {from, shown.length(), set, paint.getColor(), paint.bgColor, style(paint), family(paint)};
			System.arraycopy(run, 0, ints, RUN_INTS * runs, RUN_INTS);
			floats[RUN_FLOATS * runs] = paint.getTextSize();
			floats[RUN_FLOATS * runs + 1] = paint.baselineShift;
			floats[RUN_FLOATS * runs + 2] = paint.getTextScaleX();
			runs++;
		}
		if (runs == 0)
			native_setText(shown.toString(), null, null);
		else
			native_setText(shown.toString(), Arrays.copyOf(ints, RUN_INTS * runs), Arrays.copyOf(floats, RUN_FLOATS * runs));
	}

	// a Typeface style, with what the paint fakes for a typeface that lacks it
	private static int style(Paint paint) {
		Typeface typeface = paint.getTypeface();
		return (typeface != null ? typeface.getStyle() : Typeface.NORMAL) | (paint.isFakeBoldText() ? Typeface.BOLD : 0)
		       | (paint.getTextSkewX() < 0 ? Typeface.ITALIC : 0);
	}

	// Typeface.atlFamily(), 0 for the default
	private static int family(Paint paint) {
		Typeface typeface = paint.getTypeface();
		return typeface != null ? typeface.atlFamily() : 0;
	}

	// called after an edit and for a CharacterStyle span
	void runsChanged() {
		sendText();
	}

	// called after an edit and for a MetricAffectingSpan
	void checkForResize() {
		relayout();
	}

	// a node whose size is fixed both ways keeps it whatever the text
	private void relayout() {
		android.view.ViewGroup.LayoutParams params = getLayoutParams();
		if (params == null || params.width < 0 || params.height < 0)
			requestLayout();
		invalidate();
	}

	private void remeasure() {
		mLayout = null;
		requestLayout();
		invalidate();
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private class ChangeWatcher implements TextWatcher, SpanWatcher {
		public void beforeTextChanged(CharSequence buffer, int start, int before, int after) {
			if (buffer == mText && mListeners != null) {
				for (int i = 0; i < mListeners.size(); i++)
					mListeners.get(i).beforeTextChanged(buffer, start, before, after);
			}
		}

		public void onTextChanged(CharSequence buffer, int start, int before, int after) {
			if (buffer != mText)
				return;
			transform();
			mLayout = null;
			mErrorWasChanged = false;
			if (mListeners != null) {
				for (int i = 0; i < mListeners.size(); i++)
					mListeners.get(i).onTextChanged(buffer, start, before, after);
			}
			TextView.this.onTextChanged(buffer, start, before, after);
		}

		public void afterTextChanged(Editable buffer) {
			if (buffer != mText)
				return;
			if (mListeners != null) {
				for (int i = 0; i < mListeners.size(); i++)
					mListeners.get(i).afterTextChanged(buffer);
			}
			if (mError != null && !mErrorWasChanged)
				setError(null);
			runsChanged();
			checkForResize();
			atlTextChanged();
		}

		public void onSpanChanged(Spannable buffer, Object what, int oldStart, int oldEnd, int newStart, int newEnd) {
			spanChange(buffer, what);
		}

		public void onSpanAdded(Spannable buffer, Object what, int start, int end) {
			spanChange(buffer, what);
		}

		public void onSpanRemoved(Spannable buffer, Object what, int start, int end) {
			spanChange(buffer, what);
		}
	}

	private void spanChange(Spanned buffer, Object what) {
		// a copy of the text takes the watcher along
		if (buffer != mText)
			return;
		atlSpanChanged(what);
		if (what == Selection.SELECTION_START || what == Selection.SELECTION_END) {
			if ((buffer.getSpanFlags(what) & Spanned.SPAN_INTERMEDIATE) == 0)
				onSelectionChanged(Selection.getSelectionStart(buffer), Selection.getSelectionEnd(buffer));
			return;
		}
		if (what instanceof CharacterStyle) {
			mLayout = null;
			runsChanged();
			if (what instanceof MetricAffectingSpan)
				checkForResize();
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public final void setHint(int resid) {
		setHint(getContext().getResources().getText(resid));
	}

	public void setHint(CharSequence hint) {
		mHint = hint != null ? TextUtils.stringOrSpannedString(hint) : null;
		if (mText.length() == 0) {
			sendText();
			relayout();
		}
	}

	public CharSequence getHint() {
		return mHint;
	}

	public final void setTransformationMethod(TransformationMethod method) {
		if (method == mTransformation)
			return;
		// no span as AOSP sets one: PasswordTransformationMethod.afterTextChanged throws
		mTransformation = method;
		transform();
		mLayout = null;
		sendText();
		requestLayout();
		invalidate();
		transformationChanged();
	}

	public final TransformationMethod getTransformationMethod() {
		return mTransformation;
	}

	void transformationChanged() {}

	private void transform() {
		mTransformed = mTransformation == null ? mText : mTransformation.getTransformation(mText, this);
		if (mTransformed == null)
			mTransformed = "";
	}

	// marks allCaps: the text is uppercased as it is shown
	private static final class AllCaps implements TransformationMethod {
		public CharSequence getTransformation(CharSequence source, View view) {
			return source;
		}

		public void onFocusChanged(View view, CharSequence sourceText, boolean focused, int direction,
		                           Rect previouslyFocusedRect) {}
	}

	public void setAllCaps(boolean allCaps) {
		setTransformationMethod(allCaps ? new AllCaps() : null);
	}

	public boolean isAllCaps() {
		return mTransformation instanceof AllCaps;
	}

	private static final class Appearance {
		static final int MONOSPACE = 3;

		static final int[] OF_APPEARANCE = {
		    com.android.internal.R.styleable.TextAppearance_textColor,
		    com.android.internal.R.styleable.TextAppearance_textColorHint,
		    com.android.internal.R.styleable.TextAppearance_textColorLink,
		    com.android.internal.R.styleable.TextAppearance_textColorHighlight,
		    com.android.internal.R.styleable.TextAppearance_textSize,
		    com.android.internal.R.styleable.TextAppearance_typeface,
		    com.android.internal.R.styleable.TextAppearance_fontFamily,
		    com.android.internal.R.styleable.TextAppearance_textStyle,
		    com.android.internal.R.styleable.TextAppearance_textAllCaps,
		    com.android.internal.R.styleable.TextAppearance_letterSpacing,
		};
		static final int[] OF_VIEW = {
		    com.android.internal.R.styleable.TextView_textColor,
		    com.android.internal.R.styleable.TextView_textColorHint,
		    com.android.internal.R.styleable.TextView_textColorLink,
		    com.android.internal.R.styleable.TextView_textColorHighlight,
		    com.android.internal.R.styleable.TextView_textSize,
		    com.android.internal.R.styleable.TextView_typeface,
		    com.android.internal.R.styleable.TextView_fontFamily,
		    com.android.internal.R.styleable.TextView_textStyle,
		    com.android.internal.R.styleable.TextView_textAllCaps,
		    com.android.internal.R.styleable.TextView_letterSpacing,
		};

		ColorStateList color, hint, link;
		int highlight, size = -1, typeface = -1, style = -1;
		String family;
		boolean allCaps;
		float letterSpacing = Float.NaN;

		void read(TypedArray a, int[] at) {
			if (a.hasValue(at[0]))
				color = a.getColorStateList(at[0]);
			if (a.hasValue(at[1]))
				hint = a.getColorStateList(at[1]);
			if (a.hasValue(at[2]))
				link = a.getColorStateList(at[2]);
			highlight = a.getColor(at[3], highlight);
			size = a.getDimensionPixelSize(at[4], size);
			if (a.hasValue(at[5])) {
				typeface = a.getInt(at[5], typeface);
				family = null;
			}
			if (a.hasValue(at[6]))
				family = a.getString(at[6]);
			style = a.getInt(at[7], style);
			allCaps = a.getBoolean(at[8], allCaps);
			letterSpacing = a.getFloat(at[9], letterSpacing);
		}
	}

	// allCaps is the caller's: it changes the transformation method
	private void apply(Appearance appearance) {
		if (appearance.color != null)
			setTextColor(appearance.color);
		if (appearance.hint != null)
			setHintTextColor(appearance.hint);
		if (appearance.link != null)
			setLinkTextColor(appearance.link);
		if (appearance.highlight != 0)
			setHighlightColor(appearance.highlight);
		if (appearance.size != -1)
			setRawTextSize(appearance.size);
		if (appearance.typeface != -1 || appearance.family != null || appearance.style != -1) {
			Typeface typeface = null;
			if (appearance.family != null)
				typeface = Typeface.create(appearance.family, Typeface.NORMAL);
			else if (appearance.typeface == 1)
				typeface = Typeface.SANS_SERIF;
			else if (appearance.typeface == 2)
				typeface = Typeface.SERIF;
			else if (appearance.typeface == Appearance.MONOSPACE)
				typeface = Typeface.MONOSPACE;
			setTypeface(typeface, Math.max(appearance.style, Typeface.NORMAL));
		}
		if (!Float.isNaN(appearance.letterSpacing))
			setLetterSpacing(appearance.letterSpacing);
	}

	public void setTextAppearance(int resid) {
		setTextAppearance(getContext(), resid);
	}

	public void setTextAppearance(Context context, int resid) {
		Appearance appearance = new Appearance();
		TypedArray a = context.obtainStyledAttributes(resid, com.android.internal.R.styleable.TextAppearance);
		appearance.read(a, Appearance.OF_APPEARANCE);
		a.recycle();
		apply(appearance);
		if (appearance.allCaps)
			setAllCaps(true);
	}

	public TextPaint getPaint() {
		return mTextPaint;
	}

	public int getPaintFlags() {
		return mTextPaint.getFlags();
	}

	public void setPaintFlags(int flags) {
		if (mTextPaint.getFlags() == flags)
			return;
		mTextPaint.setFlags(flags);
		typefaceChanged();
	}

	public float getTextSize() {
		return mTextPaint.getTextSize();
	}

	public void setTextSize(float size) {
		setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
	}

	public void setTextSize(int unit, float size) {
		setRawTextSize(TypedValue.applyDimension(unit, size, getContext().getResources().getDisplayMetrics()));
	}

	private void setRawTextSize(float size) {
		if (size == mTextPaint.getTextSize())
			return;
		mTextPaint.setTextSize(size);
		native_setTextSize(size);
		sendText();
		remeasure();
	}

	public Typeface getTypeface() {
		return mTextPaint.getTypeface();
	}

	public void setTypeface(Typeface typeface) {
		if (mTextPaint.getTypeface() == typeface)
			return;
		mTextPaint.setTypeface(typeface);
		typefaceChanged();
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void setTypeface(Typeface typeface, int style) {
		if (style > 0) {
			typeface = typeface == null ? Typeface.defaultFromStyle(style) : Typeface.create(typeface, style);
			setTypeface(typeface);
			int need = style & ~(typeface != null ? typeface.getStyle() : 0);
			mTextPaint.setFakeBoldText((need & Typeface.BOLD) != 0);
			mTextPaint.setTextSkewX((need & Typeface.ITALIC) != 0 ? -0.25f : 0);
		} else {
			mTextPaint.setFakeBoldText(false);
			mTextPaint.setTextSkewX(0);
			setTypeface(typeface);
		}
		typefaceChanged();
	}

	private void typefaceChanged() {
		native_setTextStyle(style(mTextPaint));
		sendText();
		remeasure();
	}

	public float getLetterSpacing() {
		return mTextPaint.getLetterSpacing();
	}

	public void setLetterSpacing(float letterSpacing) {
		if (letterSpacing == mTextPaint.getLetterSpacing())
			return;
		mTextPaint.setLetterSpacing(letterSpacing);
		remeasure();
	}

	public void setShadowLayer(float radius, float dx, float dy, int color) {
		mTextPaint.setShadowLayer(radius, dx, dy, color);
	}

	public void setHighlightColor(int color) {
		mHighlightColor = color;
	}

	private ColorStateList themeColor(int attr) {
		TypedArray a = getContext().obtainStyledAttributes(new int[] {attr});
		ColorStateList colors = a.getColorStateList(0);
		a.recycle();
		return colors;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void setTextColor(int color) {
		setTextColor(ColorStateList.valueOf(color));
	}

	public void setTextColor(ColorStateList colors) {
		if (colors == null)
			throw new NullPointerException();
		mTextColor = colors;
		mTextColorGiven = true;
		updateTextColors(true);
	}

	public final ColorStateList getTextColors() {
		return mTextColor;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public static ColorStateList getTextColors(Context context, TypedArray attrs) {
		ColorStateList colors = attrs.getColorStateList(com.android.internal.R.styleable.TextView_textColor);
		if (colors == null) {
			int appearance = attrs.getResourceId(com.android.internal.R.styleable.TextView_textAppearance, -1);
			if (appearance != -1) {
				TypedArray a = context.obtainStyledAttributes(appearance, com.android.internal.R.styleable.TextAppearance);
				colors = a.getColorStateList(com.android.internal.R.styleable.TextAppearance_textColor);
				a.recycle();
			}
		}
		return colors;
	}

	public final int getCurrentTextColor() {
		return mCurTextColor;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public final void setHintTextColor(int color) {
		setHintTextColor(ColorStateList.valueOf(color));
	}

	public final void setHintTextColor(ColorStateList colors) {
		mHintTextColor = colors;
		updateTextColors(true);
		// a hint that showed with no colour of its own takes this one
		if (!mShowsHintColor)
			sendText();
	}

	public final ColorStateList getHintTextColors() {
		return mHintTextColor;
	}

	public final int getCurrentHintTextColor() {
		return mHintTextColor != null ? mCurHintTextColor : mCurTextColor;
	}

	public final void setLinkTextColor(int color) {
		setLinkTextColor(ColorStateList.valueOf(color));
	}

	public final void setLinkTextColor(ColorStateList colors) {
		mLinkTextColor = colors;
		updateTextColors(false);
	}

	public final ColorStateList getLinkTextColors() {
		return mLinkTextColor;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private void updateTextColors(boolean send) {
		int[] state = getDrawableState();
		boolean changed = false;
		int color = mTextColor.getColorForState(state, 0);
		if (color != mCurTextColor) {
			mCurTextColor = color;
			changed = true;
		}
		mTextPaint.setColor(mCurTextColor);
		if (mLinkTextColor != null) {
			color = mLinkTextColor.getColorForState(state, 0);
			if (color != mTextPaint.linkColor) {
				mTextPaint.linkColor = color;
				changed = true;
			}
		}
		boolean hintChanged = false;
		if (mHintTextColor != null) {
			color = mHintTextColor.getColorForState(state, 0);
			if (color != mCurHintTextColor) {
				mCurHintTextColor = color;
				hintChanged = true;
			}
		}
		if (changed && mText instanceof Spanned)
			sendText();
		if (send || changed || hintChanged) {
			if (mShowsHintColor)
				native_setTextColor(getCurrentHintTextColor());
			else if (mTextColorGiven)
				native_setTextColor(mCurTextColor);
			invalidate();
		}
	}

	@Override
	protected void drawableStateChanged() {
		super.drawableStateChanged();
		// View's constructor runs this before the fields are set
		if (mCompound == null)
			return;
		updateTextColors(false);
		int[] state = getDrawableState();
		for (Drawable drawable : mCompound) {
			if (drawable != null && drawable.isStateful() && drawable.setState(state))
				invalidateDrawable(drawable);
		}
	}

	private void assignDrawables(Drawable... drawables) {
		for (Drawable old : mCompound) {
			if (old != null)
				old.setCallback(null);
		}
		for (int i = 0; i < mCompound.length; i++) {
			Drawable drawable = drawables[i];
			mCompoundSize[i] = 0;
			if (drawable != null) {
				Rect bounds = drawable.getBounds();
				mCompoundSize[i] = i == TOP || i == BOTTOM ? bounds.height() : bounds.width();
				if (mHasDrawableTint) {
					drawable = drawable.mutate();
					drawable.setTintList(mDrawableTint);
				}
				drawable.setState(getDrawableState());
				drawable.setCallback(this);
			}
			mCompound[i] = drawable;
		}
		sendDrawables();
		invalidate();
		requestLayout();
	}

	// the slot of the drawable a side shows: a start or end one wins over left or right
	private int shown(int side) {
		if (side == LEFT || side == RIGHT) {
			boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
			int relative = (side == LEFT) != rtl ? START : END;
			if (mCompound[relative] != null)
				return relative;
		}
		return side;
	}

	private long paintable(int side) {
		Drawable drawable = mCompound[shown(side)];
		return drawable != null ? drawable.paintable : 0;
	}

	private void sendDrawables() {
		native_setCompoundDrawables(widget, paintable(LEFT), paintable(TOP), paintable(RIGHT), paintable(BOTTOM));
	}

	private boolean isCompound(Drawable drawable) {
		if (mCompound == null)
			return false;
		for (Drawable compound : mCompound) {
			if (compound == drawable)
				return true;
		}
		return false;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	@Override
	protected boolean verifyDrawable(Drawable drawable) {
		return isCompound(drawable) || super.verifyDrawable(drawable);
	}

	@Override
	public void invalidateDrawable(Drawable drawable) {
		if (drawable != null && isCompound(drawable)) {
			sendDrawables();
			invalidate();
		} else {
			super.invalidateDrawable(drawable);
		}
	}

	@Override
	public void jumpDrawablesToCurrentState() {
		super.jumpDrawablesToCurrentState();
		if (mCompound == null)
			return;
		for (Drawable drawable : mCompound) {
			if (drawable != null)
				drawable.jumpToCurrentState();
		}
	}

	@Override
	public void drawableHotspotChanged(float x, float y) {
		super.drawableHotspotChanged(x, y);
		if (mCompound == null)
			return;
		for (Drawable drawable : mCompound) {
			if (drawable != null)
				drawable.setHotspot(x, y);
		}
	}

	@Override
	public void onRtlPropertiesChanged(int layoutDirection) {
		super.onRtlPropertiesChanged(layoutDirection);
		if (mCompound != null && (mCompound[START] != null || mCompound[END] != null))
			sendDrawables();
	}

	private static void setIntrinsicBounds(Drawable... drawables) {
		for (Drawable drawable : drawables) {
			if (drawable != null)
				drawable.setBounds(0, 0, drawable.getIntrinsicWidth(), drawable.getIntrinsicHeight());
		}
	}

	private Drawable drawable(int resid) {
		return resid != 0 ? getContext().getDrawable(resid) : null;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void setCompoundDrawables(Drawable left, Drawable top, Drawable right, Drawable bottom) {
		assignDrawables(left, top, right, bottom, null, null);
	}

	public void setCompoundDrawablesRelative(Drawable start, Drawable top, Drawable end, Drawable bottom) {
		assignDrawables(null, top, null, bottom, start, end);
	}

	public void setCompoundDrawablesWithIntrinsicBounds(Drawable left, Drawable top, Drawable right, Drawable bottom) {
		setIntrinsicBounds(left, top, right, bottom);
		setCompoundDrawables(left, top, right, bottom);
	}

	public void setCompoundDrawablesWithIntrinsicBounds(int left, int top, int right, int bottom) {
		setCompoundDrawablesWithIntrinsicBounds(drawable(left), drawable(top), drawable(right), drawable(bottom));
	}

	public void setCompoundDrawablesRelativeWithIntrinsicBounds(Drawable start, Drawable top, Drawable end,
	                                                            Drawable bottom) {
		setIntrinsicBounds(start, top, end, bottom);
		setCompoundDrawablesRelative(start, top, end, bottom);
	}

	public void setCompoundDrawablesRelativeWithIntrinsicBounds(int start, int top, int end, int bottom) {
		setCompoundDrawablesRelativeWithIntrinsicBounds(drawable(start), drawable(top), drawable(end), drawable(bottom));
	}

	public Drawable[] getCompoundDrawables() {
		return new Drawable[] {mCompound[shown(LEFT)], mCompound[TOP], mCompound[shown(RIGHT)], mCompound[BOTTOM]};
	}

	public Drawable[] getCompoundDrawablesRelative() {
		return new Drawable[] {mCompound[START], mCompound[TOP], mCompound[END], mCompound[BOTTOM]};
	}

	public void setCompoundDrawableTintList(ColorStateList tint) {
		mHasDrawableTint = true;
		mDrawableTint = tint;
		// sizes stay as set: gtk's snapshot has changed the bounds
		for (Drawable drawable : mCompound) {
			if (drawable != null) {
				drawable.mutate().setTintList(tint);
				drawable.setState(getDrawableState());
			}
		}
		sendDrawables();
		invalidate();
	}

	public void setCompoundDrawablePadding(int pad) {
		mDrawablePadding = pad;
		invalidate();
		requestLayout();
	}

	public int getCompoundDrawablePadding() {
		return mDrawablePadding;
	}

	// a side's padding with its drawable and the gap beside it
	private int compoundPadding(int side, int padding) {
		int slot = shown(side);
		return mCompound[slot] != null ? padding + mDrawablePadding + mCompoundSize[slot] : padding;
	}

	public int getCompoundPaddingLeft() {
		return compoundPadding(LEFT, getPaddingLeft());
	}

	public int getCompoundPaddingTop() {
		return compoundPadding(TOP, getPaddingTop());
	}

	public int getCompoundPaddingRight() {
		return compoundPadding(RIGHT, getPaddingRight());
	}

	public int getCompoundPaddingBottom() {
		return compoundPadding(BOTTOM, getPaddingBottom());
	}

	public int getExtendedPaddingTop() {
		return getCompoundPaddingTop();
	}

	public int getExtendedPaddingBottom() {
		return getCompoundPaddingBottom();
	}

	public int getTotalPaddingLeft() {
		return getCompoundPaddingLeft();
	}

	public int getTotalPaddingTop() {
		return getExtendedPaddingTop();
	}

	public int getTotalPaddingRight() {
		return getCompoundPaddingRight();
	}

	public int getTotalPaddingBottom() {
		return getExtendedPaddingBottom();
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		// the node wraps at the width cap
		if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.EXACTLY && mTextMaxWidth != Integer.MAX_VALUE) {
			int size = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
			               ? mTextMaxWidth
			               : Math.min(MeasureSpec.getSize(widthMeasureSpec), mTextMaxWidth);
			super.onMeasure(MeasureSpec.makeMeasureSpec(size, MeasureSpec.AT_MOST), heightMeasureSpec);
		} else {
			super.onMeasure(widthMeasureSpec, heightMeasureSpec);
		}
		int width = getMeasuredWidth();
		if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.EXACTLY) {
			width = Math.max(Math.max(Math.min(width, mTextMaxWidth), mTextMinWidth), getSuggestedMinimumWidth());
			if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.AT_MOST)
				width = Math.min(width, MeasureSpec.getSize(widthMeasureSpec));
		}
		int height = getMeasuredHeight();
		if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY) {
			if (mMaxMode == PIXELS)
				height = Math.min(height, mMaximum);
			if (mMinMode == PIXELS)
				height = Math.max(height, mMinimum);
			height = Math.max(height, getSuggestedMinimumHeight());
			if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.AT_MOST)
				height = Math.min(height, MeasureSpec.getSize(heightMeasureSpec));
		}
		setMeasuredDimension(width, height);
	}

	// pixel limits are onMeasure's, the node takes line counts
	private void limitsChanged() {
		native_setLines(mMinMode == LINES ? mMinimum : 0,
		                mMaxMode == LINES && mMaximum != Integer.MAX_VALUE ? mMaximum : -1);
		requestLayout();
		invalidate();
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void setMinLines(int minLines) {
		mMinimum = minLines;
		mMinMode = LINES;
		limitsChanged();
	}

	public int getMinLines() {
		return mMinMode == LINES ? mMinimum : -1;
	}

	public void setMaxLines(int maxLines) {
		mMaximum = maxLines;
		mMaxMode = LINES;
		limitsChanged();
	}

	public int getMaxLines() {
		return mMaxMode == LINES ? mMaximum : -1;
	}

	public void setLines(int lines) {
		mMaximum = mMinimum = lines;
		mMaxMode = mMinMode = LINES;
		limitsChanged();
	}

	public void setMinHeight(int minPixels) {
		mMinimum = minPixels;
		mMinMode = PIXELS;
		limitsChanged();
	}

	public int getMinHeight() {
		return mMinMode == PIXELS ? mMinimum : -1;
	}

	public void setMaxHeight(int maxPixels) {
		mMaximum = maxPixels;
		mMaxMode = PIXELS;
		limitsChanged();
	}

	public int getMaxHeight() {
		return mMaxMode == PIXELS ? mMaximum : -1;
	}

	public void setHeight(int pixels) {
		mMaximum = mMinimum = pixels;
		mMaxMode = mMinMode = PIXELS;
		limitsChanged();
	}

	public void setMinWidth(int minPixels) {
		mTextMinWidth = minPixels;
		requestLayout();
		invalidate();
	}

	public int getMinWidth() {
		return mTextMinWidth;
	}

	public void setMaxWidth(int maxPixels) {
		mTextMaxWidth = maxPixels;
		requestLayout();
		invalidate();
	}

	public int getMaxWidth() {
		return mTextMaxWidth;
	}

	public void setWidth(int pixels) {
		mTextMaxWidth = mTextMinWidth = pixels;
		requestLayout();
		invalidate();
	}

	void applySingleLine(boolean singleLine) {
		single_line = singleLine;
		if (singleLine)
			setLines(1);
		else
			setMaxLines(Integer.MAX_VALUE);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void setSingleLine() {
		setSingleLine(true);
	}

	public void setSingleLine(boolean singleLine) {
		applySingleLine(singleLine);
	}

	public void setHorizontallyScrolling(boolean whether) {
		mHorizontallyScrolling = whether;
	}

	public boolean getHorizontallyScrolling() {
		return mHorizontallyScrolling;
	}

	public void setEllipsize(TextUtils.TruncateAt where) {
		mEllipsize = where;
		int ellipsize = ELLIPSIZE_NONE;
		if (where == TextUtils.TruncateAt.START)
			ellipsize = ELLIPSIZE_START;
		else if (where == TextUtils.TruncateAt.MIDDLE)
			ellipsize = ELLIPSIZE_MIDDLE;
		else if (where != null && where != TextUtils.TruncateAt.MARQUEE)
			ellipsize = ELLIPSIZE_END;
		native_setEllipsize(ellipsize);
		relayout();
	}

	public TextUtils.TruncateAt getEllipsize() {
		return mEllipsize;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	@Override
	public void setGravity(int gravity) {
		if ((gravity & Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK) == 0)
			gravity |= Gravity.START;
		if ((gravity & Gravity.VERTICAL_GRAVITY_MASK) == 0)
			gravity |= Gravity.TOP;
		mGravity = gravity;
	}

	public int getGravity() {
		return mGravity;
	}

	/* The node lays the shown text out; this is the framework's own layout of it, for the apps that
	 * ask where its lines and characters are. */
	public final Layout getLayout() {
		int width = getWidth() > 0 ? getWidth() : getMeasuredWidth();
		width = Math.max(0, width - getCompoundPaddingLeft() - getCompoundPaddingRight());
		Layout.Alignment alignment = Layout.Alignment.ALIGN_NORMAL;
		if (getTextAlignment() == TEXT_ALIGNMENT_CENTER)
			alignment = Layout.Alignment.ALIGN_CENTER;
		else if (getTextAlignment() == TEXT_ALIGNMENT_TEXT_END || getTextAlignment() == TEXT_ALIGNMENT_VIEW_END)
			alignment = Layout.Alignment.ALIGN_OPPOSITE;
		// an inherited alignment resolves without a callback, so compare it here
		if (mLayout == null || mLayout.getWidth() != width || mLayout.getAlignment() != alignment) {
			CharSequence shown = isAllCaps() ? mTransformed.toString().toUpperCase(Locale.getDefault()) : mTransformed;
			mLayout = new StaticLayout(shown, mTextPaint, width, alignment, mSpacingMult, mSpacingAdd, mIncludePad);
		}
		return mLayout;
	}

	public void nullLayouts() {
		mLayout = null;
	}

	public int getLineCount() {
		if (getWidth() == 0 && getMeasuredWidth() == 0)
			return 0;
		return getLayout().getLineCount();
	}

	public int getLineHeight() {
		Paint.FontMetricsInt metrics = mTextPaint.getFontMetricsInt();
		return Math.round((metrics.descent - metrics.ascent + metrics.leading) * mSpacingMult + mSpacingAdd);
	}

	public void setLineSpacing(float add, float mult) {
		if (mSpacingAdd == add && mSpacingMult == mult)
			return;
		mSpacingAdd = add;
		mSpacingMult = mult;
		remeasure();
	}

	public float getLineSpacingExtra() {
		return mSpacingAdd;
	}

	public float getLineSpacingMultiplier() {
		return mSpacingMult;
	}

	public void setIncludeFontPadding(boolean includePad) {
		if (mIncludePad == includePad)
			return;
		mIncludePad = includePad;
		remeasure();
	}

	public boolean getIncludeFontPadding() {
		return mIncludePad;
	}

	public TextDirectionHeuristic getTextDirectionHeuristic() {
		return TextDirectionHeuristics.FIRSTSTRONG_LTR;
	}

	public int getBreakStrategy() {
		return mBreakStrategy;
	}

	public void setBreakStrategy(int breakStrategy) {
		mBreakStrategy = breakStrategy;
	}

	public int getHyphenationFrequency() {
		return mHyphenationFrequency;
	}

	public void setHyphenationFrequency(int hyphenationFrequency) {
		mHyphenationFrequency = hyphenationFrequency;
	}

	public int getJustificationMode() {
		return 0; // none
	}

	// no auto size
	public int getAutoSizeStepGranularity() {
		return -1;
	}

	public void setAutoSizeTextTypeUniformWithPresetSizes(int[] presetSizes, int unit) {}

	// no marquee
	public void setMarqueeRepeatLimit(int marqueeLimit) {}

	public int getSelectionStart() {
		return Selection.getSelectionStart(mText);
	}

	public int getSelectionEnd() {
		return Selection.getSelectionEnd(mText);
	}

	public boolean hasSelection() {
		int start = getSelectionStart();
		return start >= 0 && start != getSelectionEnd();
	}

	public void setSelection(int index) {
		if (mText instanceof Spannable)
			Selection.setSelection((Spannable)mText, index);
	}

	public void setSelection(int start, int stop) {
		if (mText instanceof Spannable)
			Selection.setSelection((Spannable)mText, start, stop);
	}

	protected void onSelectionChanged(int selStart, int selEnd) {}

	public void setSelectAllOnFocus(boolean selectAllOnFocus) {
		mSelectAllOnFocus = selectAllOnFocus;
	}

	@Override
	protected void onFocusChanged(boolean gainFocus, int direction, Rect previouslyFocusedRect) {
		super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
		if (gainFocus && mSelectAllOnFocus && mText instanceof Spannable)
			Selection.selectAll((Spannable)mText);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void setTextIsSelectable(boolean selectable) {
		if (mTextSelectable == selectable)
			return;
		mTextSelectable = selectable;
		setFocusableInTouchMode(selectable);
		setClickable(selectable);
		setLongClickable(selectable);
		setText(mText, selectable ? BufferType.SPANNABLE : BufferType.NORMAL);
		native_setSelectable(selectable);
	}

	public boolean isTextSelectable() {
		return mTextSelectable;
	}

	// the cursor and the action modes are the toolkit's
	public void setCursorVisible(boolean visible) {}

	public void setCustomSelectionActionModeCallback(ActionMode.Callback actionModeCallback) {}

	public void setCustomInsertionActionModeCallback(ActionMode.Callback actionModeCallback) {}

	public void setFreezesText(boolean freezesText) {}

	public final void setAutoLinkMask(int mask) {
		mAutoLinkMask = mask;
	}

	public final int getAutoLinkMask() {
		return mAutoLinkMask;
	}

	public final void setLinksClickable(boolean whether) {
		mLinksClickable = whether;
	}

	public final boolean getLinksClickable() {
		return mLinksClickable;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public URLSpan[] getUrls() {
		return mText instanceof Spanned ? ((Spanned)mText).getSpans(0, mText.length(), URLSpan.class) : new URLSpan[0];
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public final void setMovementMethod(MovementMethod movement) {
		if (mMovement == movement)
			return;
		mMovement = movement;
		if (movement != null && !(mText instanceof Spannable))
			setText(mText);
		makeInteractive();
	}

	public final MovementMethod getMovementMethod() {
		return mMovement;
	}

	// a view that takes input or moves through its text is clickable
	private void makeInteractive() {
		// EditText keeps its key listener to itself
		if (mMovement != null || mKeyListener != null || onCheckIsTextEditor()) {
			setFocusable(FOCUSABLE);
			setClickable(true);
			setLongClickable(true);
		} else {
			setFocusable(FOCUSABLE_AUTO);
			setClickable(false);
			setLongClickable(false);
		}
	}

	@Override
	public boolean onTouchEvent(MotionEvent event) {
		boolean handled = super.onTouchEvent(event);
		if (mMovement != null && isEnabled() && mText instanceof Spannable)
			handled |= mMovement.onTouchEvent(this, (Spannable)mText, event);
		return handled;
	}

	public void setKeyListener(KeyListener input) {
		mKeyListener = input;
		if (input != null && !(mText instanceof Editable))
			setText(mText);
		makeInteractive();
	}

	public KeyListener getKeyListener() {
		return mKeyListener;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void setInputType(int type) {
		boolean wasPassword = isPasswordInputType(mInputType);
		mInputType = type;
		if (isPasswordInputType(type))
			setTransformationMethod(PasswordTransformationMethod.getInstance());
		else if (wasPassword && mTransformation == PasswordTransformationMethod.getInstance())
			setTransformationMethod(null);
		boolean singleLine = !isMultilineInputType(type);
		if (type != EditorInfo.TYPE_NULL && singleLine != single_line)
			applySingleLine(singleLine);
	}

	public int getInputType() {
		return mInputType;
	}

	public void setRawInputType(int type) {
		mInputType = type;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static boolean isMultilineInputType(int type) {
		return (type & (EditorInfo.TYPE_MASK_CLASS | EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE))
		       == (EditorInfo.TYPE_CLASS_TEXT | EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static boolean isPasswordInputType(int type) {
		int variation = type & (EditorInfo.TYPE_MASK_CLASS | EditorInfo.TYPE_MASK_VARIATION);
		return variation == (EditorInfo.TYPE_CLASS_TEXT | EditorInfo.TYPE_TEXT_VARIATION_PASSWORD)
		       || variation == (EditorInfo.TYPE_CLASS_TEXT | EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD)
		       || variation == (EditorInfo.TYPE_CLASS_NUMBER | EditorInfo.TYPE_NUMBER_VARIATION_PASSWORD);
	}

	public void setImeOptions(int imeOptions) {
		mImeOptions = imeOptions;
	}

	public int getImeOptions() {
		return mImeOptions;
	}

	// no IME action of the app's own
	public void setImeActionLabel(CharSequence label, int actionId) {}

	public Bundle getInputExtras(boolean create) {
		if (mInputExtras == null && create)
			mInputExtras = new Bundle();
		return mInputExtras;
	}

	public void setShowSoftInputOnFocus(boolean show) {}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void clearComposingText() {
		if (mText instanceof Spannable)
			BaseInputConnection.removeComposingSpans((Spannable)mText);
	}

	public void setOnEditorActionListener(OnEditorActionListener listener) {
		editorActionListener = listener;
		inputContentType = true;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void onEditorAction(int actionCode) {
		if (inputContentType) {
			if (editorActionListener != null && editorActionListener.onEditorAction(this, actionCode, null))
				return;
			if (actionCode == EditorInfo.IME_ACTION_NEXT || actionCode == EditorInfo.IME_ACTION_PREVIOUS) {
				int direction = actionCode == EditorInfo.IME_ACTION_NEXT ? FOCUS_FORWARD : FOCUS_BACKWARD;
				View next = focusSearch(direction);
				if (next != null && !next.requestFocus(direction))
					throw new IllegalStateException("focus search returned a view that wasn't able to take focus!");
				return;
			}
			if (actionCode == EditorInfo.IME_ACTION_DONE) {
				InputMethodManager imm = InputMethodManager.atlOf(getContext());
				if (imm.isActive(this))
					imm.hideSoftInputFromWindow(getWindowToken(), 0);
				return;
			}
		}
		long down = SystemClock.uptimeMillis();
		for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
			ATLInput.dispatchKeyFromIme(this, new KeyEvent(down, SystemClock.uptimeMillis(), action, KeyEvent.KEYCODE_ENTER, 0, 0,
			    KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
			    KeyEvent.FLAG_SOFT_KEYBOARD | KeyEvent.FLAG_KEEP_TOUCH_MODE | KeyEvent.FLAG_EDITOR_ACTION));
		}
	}

	/* errors: kept for getError, not shown */

	public void setError(CharSequence error) {
		setError(error, null);
	}

	public void setError(CharSequence error, Drawable icon) {
		mError = error != null ? TextUtils.stringOrSpannedString(error) : null;
		mErrorWasChanged = true;
	}

	public CharSequence getError() {
		return mError;
	}
}
