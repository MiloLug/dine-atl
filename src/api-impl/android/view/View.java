/*
 * Copyright (C) 2006 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/*
 * AOSP's View.java from android-security-10.0.0_r75, without its documentation, accessibility,
 * autofill, display lists, scroll bars and ViewRootImpl, and with isShowingLayoutBounds,
 * setWindowInsetsAnimationCallback and the view translation callbacks from android-13.0.0_r84;
 * modified for ATL: each view has a toolkit node (widget) that the natives below drive.
 */

package android.view;

import android.animation.AnimatorInflater;
import android.animation.StateListAnimator;
import android.atl.ATLCanvas;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcelable;
import android.os.SystemClock;
import android.os.SystemVibrator;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.util.FloatProperty;
import android.util.LayoutDirection;
import android.util.Log;
import android.util.Property;
import android.util.SparseArray;
import android.util.StateSet;
import android.util.TypedValue;
import android.view.ContextMenu.ContextMenuInfo;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import android.view.animation.Animation;
import android.view.animation.AnimationUtils;
import android.view.animation.Transformation;
import android.view.autofill.AutofillId;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.translation.ViewTranslationCallback;
import android.widget.FrameLayout;

import com.android.internal.R;

import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

public class View implements Drawable.Callback, KeyEvent.Callback {
	private static final boolean DBG = false;

	protected static final String VIEW_LOG_TAG = "View";

	public static boolean sDebugViewAttributes = false;

	public static final int NO_ID = -1;

	// AOSP sets these per app from its targetSdkVersion; one VM runs every app here, so they hold
	// API 29's answers. No default focus highlight: the toolkits show focus.
	private static final boolean sUseBrokenMakeMeasureSpec = false;

	static final boolean sUseZeroUnspecifiedMeasureSpec = false;

	private static final boolean sAlwaysRemeasureExactly = false;

	static final boolean sTextureViewIgnoresDrawableSetters = false;

	protected static final boolean sPreserveMarginParamsInLayoutParamConversion = true;

	static final boolean sCascadedDragDrop = false;

	static final boolean sHasFocusableExcludeAutoFocusable = false;

	private static final boolean sAutoFocusableOffUIThreadWontNotifyParents = false;

	private static final boolean sThrowOnInvalidFloatProperties = true;

	private static final boolean sAcceptZeroSizeDragShadow = false;

	static final boolean sBrokenInsetsDispatch = true;

	protected static final boolean sBrokenWindowBackground = false;

	public @interface Focusable {}

	public static final int NOT_FOCUSABLE = 0x00000000;

	public static final int FOCUSABLE = 0x00000001;

	public static final int FOCUSABLE_AUTO = 0x00000010;

	private static final int FOCUSABLE_MASK = 0x00000011;

	private static final int FITS_SYSTEM_WINDOWS = 0x00000002;

	public @interface Visibility {}

	public static final int VISIBLE = 0x00000000;

	public static final int INVISIBLE = 0x00000004;

	public static final int GONE = 0x00000008;

	static final int VISIBILITY_MASK = 0x0000000C;

	private static final int[] VISIBILITY_FLAGS = {VISIBLE, INVISIBLE, GONE};

	private String[] mAutofillHints;

	private AutofillId mAutofillId;

	public static final int AUTOFILL_TYPE_NONE = 0;

	public static final int AUTOFILL_TYPE_TEXT = 1;

	public static final int AUTOFILL_TYPE_TOGGLE = 2;

	public static final int AUTOFILL_TYPE_LIST = 3;

	public static final int AUTOFILL_TYPE_DATE = 4;

	public static final int IMPORTANT_FOR_AUTOFILL_AUTO = 0x0;

	public static final int IMPORTANT_FOR_AUTOFILL_YES = 0x1;

	public static final int IMPORTANT_FOR_AUTOFILL_NO = 0x2;

	public static final int IMPORTANT_FOR_AUTOFILL_YES_EXCLUDE_DESCENDANTS = 0x4;

	public static final int IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS = 0x8;

	public static final int AUTOFILL_FLAG_INCLUDE_NOT_IMPORTANT_VIEWS = 0x1;

	static final int ENABLED = 0x00000000;

	static final int DISABLED = 0x00000020;

	static final int ENABLED_MASK = 0x00000020;

	static final int WILL_NOT_DRAW = 0x00000080;

	static final int DRAW_MASK = 0x00000080;

	static final int SCROLLBARS_NONE = 0x00000000;

	static final int SCROLLBARS_HORIZONTAL = 0x00000100;

	static final int SCROLLBARS_VERTICAL = 0x00000200;

	static final int SCROLLBARS_MASK = 0x00000300;

	static final int FILTER_TOUCHES_WHEN_OBSCURED = 0x00000400;

	static final int FADING_EDGE_NONE = 0x00000000;

	static final int FADING_EDGE_HORIZONTAL = 0x00001000;

	static final int FADING_EDGE_VERTICAL = 0x00002000;

	static final int FADING_EDGE_MASK = 0x00003000;

	static final int CLICKABLE = 0x00004000;

	static final int DRAWING_CACHE_ENABLED = 0x00008000;

	static final int SAVE_DISABLED = 0x000010000;

	static final int SAVE_DISABLED_MASK = 0x000010000;

	static final int WILL_NOT_CACHE_DRAWING = 0x000020000;

	static final int FOCUSABLE_IN_TOUCH_MODE = 0x00040000;

	@Deprecated
	public static final int DRAWING_CACHE_QUALITY_LOW = 0x00080000;

	@Deprecated
	public static final int DRAWING_CACHE_QUALITY_HIGH = 0x00100000;

	@Deprecated
	public static final int DRAWING_CACHE_QUALITY_AUTO = 0x00000000;

	private static final int[] DRAWING_CACHE_QUALITY_FLAGS = {
			DRAWING_CACHE_QUALITY_AUTO, DRAWING_CACHE_QUALITY_LOW, DRAWING_CACHE_QUALITY_HIGH
	};

	static final int DRAWING_CACHE_QUALITY_MASK = 0x00180000;

	static final int LONG_CLICKABLE = 0x00200000;

	static final int DUPLICATE_PARENT_STATE = 0x00400000;

	static final int CONTEXT_CLICKABLE = 0x00800000;

	public static final int SCROLLBARS_INSIDE_OVERLAY = 0;

	public static final int SCROLLBARS_INSIDE_INSET = 0x01000000;

	public static final int SCROLLBARS_OUTSIDE_OVERLAY = 0x02000000;

	public static final int SCROLLBARS_OUTSIDE_INSET = 0x03000000;

	static final int SCROLLBARS_INSET_MASK = 0x01000000;

	static final int SCROLLBARS_STYLE_MASK = 0x03000000;

	public static final int KEEP_SCREEN_ON = 0x04000000;

	public static final int SOUND_EFFECTS_ENABLED = 0x08000000;

	public static final int HAPTIC_FEEDBACK_ENABLED = 0x10000000;

	static final int PARENT_SAVE_DISABLED = 0x20000000;

	static final int PARENT_SAVE_DISABLED_MASK = 0x20000000;

	private static Paint sDebugPaint;

	static final int TOOLTIP = 0x40000000;

	public @interface FocusableMode {}

	public static final int FOCUSABLES_ALL = 0x00000000;

	public static final int FOCUSABLES_TOUCH_MODE = 0x00000001;

	public @interface FocusDirection {}

	public @interface FocusRealDirection {}

	public static final int FOCUS_BACKWARD = 0x00000001;

	public static final int FOCUS_FORWARD = 0x00000002;

	public static final int FOCUS_LEFT = 0x00000011;

	public static final int FOCUS_UP = 0x00000021;

	public static final int FOCUS_RIGHT = 0x00000042;

	public static final int FOCUS_DOWN = 0x00000082;

	public static final int MEASURED_SIZE_MASK = 0x00ffffff;

	public static final int MEASURED_STATE_MASK = 0xff000000;

	public static final int MEASURED_HEIGHT_STATE_SHIFT = 16;

	public static final int MEASURED_STATE_TOO_SMALL = 0x01000000;

	protected static final int[] EMPTY_STATE_SET;

	protected static final int[] ENABLED_STATE_SET;

	protected static final int[] FOCUSED_STATE_SET;

	protected static final int[] SELECTED_STATE_SET;

	protected static final int[] PRESSED_STATE_SET;

	protected static final int[] WINDOW_FOCUSED_STATE_SET;

	protected static final int[] ENABLED_FOCUSED_STATE_SET;

	protected static final int[] ENABLED_SELECTED_STATE_SET;

	protected static final int[] ENABLED_WINDOW_FOCUSED_STATE_SET;

	protected static final int[] FOCUSED_SELECTED_STATE_SET;

	protected static final int[] FOCUSED_WINDOW_FOCUSED_STATE_SET;

	protected static final int[] SELECTED_WINDOW_FOCUSED_STATE_SET;

	protected static final int[] ENABLED_FOCUSED_SELECTED_STATE_SET;

	protected static final int[] ENABLED_FOCUSED_WINDOW_FOCUSED_STATE_SET;

	protected static final int[] ENABLED_SELECTED_WINDOW_FOCUSED_STATE_SET;

	protected static final int[] FOCUSED_SELECTED_WINDOW_FOCUSED_STATE_SET;

	protected static final int[] ENABLED_FOCUSED_SELECTED_WINDOW_FOCUSED_STATE_SET;

	protected static final int[] PRESSED_WINDOW_FOCUSED_STATE_SET;

	protected static final int[] PRESSED_SELECTED_STATE_SET;

	protected static final int[] PRESSED_SELECTED_WINDOW_FOCUSED_STATE_SET;

	protected static final int[] PRESSED_FOCUSED_STATE_SET;

	protected static final int[] PRESSED_FOCUSED_WINDOW_FOCUSED_STATE_SET;

	protected static final int[] PRESSED_FOCUSED_SELECTED_STATE_SET;

	protected static final int[] PRESSED_FOCUSED_SELECTED_WINDOW_FOCUSED_STATE_SET;

	protected static final int[] PRESSED_ENABLED_STATE_SET;

	protected static final int[] PRESSED_ENABLED_WINDOW_FOCUSED_STATE_SET;

	protected static final int[] PRESSED_ENABLED_SELECTED_STATE_SET;

	protected static final int[] PRESSED_ENABLED_SELECTED_WINDOW_FOCUSED_STATE_SET;

	protected static final int[] PRESSED_ENABLED_FOCUSED_STATE_SET;

	protected static final int[] PRESSED_ENABLED_FOCUSED_WINDOW_FOCUSED_STATE_SET;

	protected static final int[] PRESSED_ENABLED_FOCUSED_SELECTED_STATE_SET;

	protected static final int[] PRESSED_ENABLED_FOCUSED_SELECTED_WINDOW_FOCUSED_STATE_SET;

	static {
		EMPTY_STATE_SET = StateSet.get(0);

		WINDOW_FOCUSED_STATE_SET = StateSet.get(StateSet.VIEW_STATE_WINDOW_FOCUSED);

		SELECTED_STATE_SET = StateSet.get(StateSet.VIEW_STATE_SELECTED);
		SELECTED_WINDOW_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_WINDOW_FOCUSED | StateSet.VIEW_STATE_SELECTED);

		FOCUSED_STATE_SET = StateSet.get(StateSet.VIEW_STATE_FOCUSED);
		FOCUSED_WINDOW_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_WINDOW_FOCUSED | StateSet.VIEW_STATE_FOCUSED);
		FOCUSED_SELECTED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_SELECTED | StateSet.VIEW_STATE_FOCUSED);
		FOCUSED_SELECTED_WINDOW_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_WINDOW_FOCUSED | StateSet.VIEW_STATE_SELECTED
						| StateSet.VIEW_STATE_FOCUSED);

		ENABLED_STATE_SET = StateSet.get(StateSet.VIEW_STATE_ENABLED);
		ENABLED_WINDOW_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_WINDOW_FOCUSED | StateSet.VIEW_STATE_ENABLED);
		ENABLED_SELECTED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_SELECTED | StateSet.VIEW_STATE_ENABLED);
		ENABLED_SELECTED_WINDOW_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_WINDOW_FOCUSED | StateSet.VIEW_STATE_SELECTED
						| StateSet.VIEW_STATE_ENABLED);
		ENABLED_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_FOCUSED | StateSet.VIEW_STATE_ENABLED);
		ENABLED_FOCUSED_WINDOW_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_WINDOW_FOCUSED | StateSet.VIEW_STATE_FOCUSED
						| StateSet.VIEW_STATE_ENABLED);
		ENABLED_FOCUSED_SELECTED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_SELECTED | StateSet.VIEW_STATE_FOCUSED
						| StateSet.VIEW_STATE_ENABLED);
		ENABLED_FOCUSED_SELECTED_WINDOW_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_WINDOW_FOCUSED | StateSet.VIEW_STATE_SELECTED
						| StateSet.VIEW_STATE_FOCUSED| StateSet.VIEW_STATE_ENABLED);

		PRESSED_STATE_SET = StateSet.get(StateSet.VIEW_STATE_PRESSED);
		PRESSED_WINDOW_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_WINDOW_FOCUSED | StateSet.VIEW_STATE_PRESSED);
		PRESSED_SELECTED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_SELECTED | StateSet.VIEW_STATE_PRESSED);
		PRESSED_SELECTED_WINDOW_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_WINDOW_FOCUSED | StateSet.VIEW_STATE_SELECTED
						| StateSet.VIEW_STATE_PRESSED);
		PRESSED_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_FOCUSED | StateSet.VIEW_STATE_PRESSED);
		PRESSED_FOCUSED_WINDOW_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_WINDOW_FOCUSED | StateSet.VIEW_STATE_FOCUSED
						| StateSet.VIEW_STATE_PRESSED);
		PRESSED_FOCUSED_SELECTED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_SELECTED | StateSet.VIEW_STATE_FOCUSED
						| StateSet.VIEW_STATE_PRESSED);
		PRESSED_FOCUSED_SELECTED_WINDOW_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_WINDOW_FOCUSED | StateSet.VIEW_STATE_SELECTED
						| StateSet.VIEW_STATE_FOCUSED | StateSet.VIEW_STATE_PRESSED);
		PRESSED_ENABLED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_ENABLED | StateSet.VIEW_STATE_PRESSED);
		PRESSED_ENABLED_WINDOW_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_WINDOW_FOCUSED | StateSet.VIEW_STATE_ENABLED
						| StateSet.VIEW_STATE_PRESSED);
		PRESSED_ENABLED_SELECTED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_SELECTED | StateSet.VIEW_STATE_ENABLED
						| StateSet.VIEW_STATE_PRESSED);
		PRESSED_ENABLED_SELECTED_WINDOW_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_WINDOW_FOCUSED | StateSet.VIEW_STATE_SELECTED
						| StateSet.VIEW_STATE_ENABLED | StateSet.VIEW_STATE_PRESSED);
		PRESSED_ENABLED_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_FOCUSED | StateSet.VIEW_STATE_ENABLED
						| StateSet.VIEW_STATE_PRESSED);
		PRESSED_ENABLED_FOCUSED_WINDOW_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_WINDOW_FOCUSED | StateSet.VIEW_STATE_FOCUSED
						| StateSet.VIEW_STATE_ENABLED | StateSet.VIEW_STATE_PRESSED);
		PRESSED_ENABLED_FOCUSED_SELECTED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_SELECTED | StateSet.VIEW_STATE_FOCUSED
						| StateSet.VIEW_STATE_ENABLED | StateSet.VIEW_STATE_PRESSED);
		PRESSED_ENABLED_FOCUSED_SELECTED_WINDOW_FOCUSED_STATE_SET = StateSet.get(
				StateSet.VIEW_STATE_WINDOW_FOCUSED | StateSet.VIEW_STATE_SELECTED
						| StateSet.VIEW_STATE_FOCUSED| StateSet.VIEW_STATE_ENABLED
						| StateSet.VIEW_STATE_PRESSED);
	}

	static final int DEBUG_CORNERS_COLOR = Color.rgb(63, 127, 255);

	static final int DEBUG_CORNERS_SIZE_DIP = 8;

	static final ThreadLocal<Rect> sThreadLocal = new ThreadLocal<Rect>();

	private SparseArray<Object> mKeyedTags;

	int mMeasuredWidth;

	int mMeasuredHeight;

	protected Object mTag = null;

	static final int PFLAG_WANTS_FOCUS                 = 0x00000001;

	static final int PFLAG_FOCUSED                     = 0x00000002;

	static final int PFLAG_SELECTED                    = 0x00000004;

	static final int PFLAG_IS_ROOT_NAMESPACE           = 0x00000008;

	static final int PFLAG_HAS_BOUNDS                  = 0x00000010;

	static final int PFLAG_DRAWN                       = 0x00000020;

	static final int PFLAG_SKIP_DRAW                   = 0x00000080;

	static final int PFLAG_REQUEST_TRANSPARENT_REGIONS = 0x00000200;

	static final int PFLAG_DRAWABLE_STATE_DIRTY        = 0x00000400;

	static final int PFLAG_MEASURED_DIMENSION_SET      = 0x00000800;

	static final int PFLAG_FORCE_LAYOUT                = 0x00001000;

	static final int PFLAG_LAYOUT_REQUIRED             = 0x00002000;

	private static final int PFLAG_PRESSED             = 0x00004000;

	static final int PFLAG_DRAWING_CACHE_VALID         = 0x00008000;

	static final int PFLAG_SCROLL_CONTAINER            = 0x00080000;

	static final int PFLAG_SCROLL_CONTAINER_ADDED      = 0x00100000;

	static final int PFLAG_DIRTY                       = 0x00200000;

	static final int PFLAG_DIRTY_MASK                  = 0x00200000;

	static final int PFLAG_OPAQUE_BACKGROUND           = 0x00800000;

	static final int PFLAG_OPAQUE_SCROLLBARS           = 0x01000000;

	private static final int PFLAG_PREPRESSED          = 0x02000000;

	static final int PFLAG_CANCEL_NEXT_UP_EVENT        = 0x04000000;

	private static final int PFLAG_HOVERED             = 0x10000000;

	static final int PFLAG_ACTIVATED                   = 0x40000000;

	static final int PFLAG_INVALIDATED                 = 0x80000000;

	static final int PFLAG2_DRAG_CAN_ACCEPT            = 0x00000001;

	static final int PFLAG2_DRAG_HOVERED               = 0x00000002;

	public @interface LayoutDir {}

	public @interface ResolvedLayoutDir {}

	public static final int LAYOUT_DIRECTION_LTR = LayoutDirection.LTR;

	public static final int LAYOUT_DIRECTION_RTL = LayoutDirection.RTL;

	public static final int LAYOUT_DIRECTION_INHERIT = LayoutDirection.INHERIT;

	public static final int LAYOUT_DIRECTION_LOCALE = LayoutDirection.LOCALE;

	static final int PFLAG2_LAYOUT_DIRECTION_MASK_SHIFT = 2;

	static final int PFLAG2_LAYOUT_DIRECTION_MASK = 0x00000003 << PFLAG2_LAYOUT_DIRECTION_MASK_SHIFT;

	static final int PFLAG2_LAYOUT_DIRECTION_RESOLVED_RTL = 4 << PFLAG2_LAYOUT_DIRECTION_MASK_SHIFT;

	static final int PFLAG2_LAYOUT_DIRECTION_RESOLVED = 8 << PFLAG2_LAYOUT_DIRECTION_MASK_SHIFT;

	static final int PFLAG2_LAYOUT_DIRECTION_RESOLVED_MASK = 0x0000000C
			<< PFLAG2_LAYOUT_DIRECTION_MASK_SHIFT;

	private static final int[] LAYOUT_DIRECTION_FLAGS = {
			LAYOUT_DIRECTION_LTR,
			LAYOUT_DIRECTION_RTL,
			LAYOUT_DIRECTION_INHERIT,
			LAYOUT_DIRECTION_LOCALE
	};

	private static final int LAYOUT_DIRECTION_DEFAULT = LAYOUT_DIRECTION_INHERIT;

	static final int LAYOUT_DIRECTION_RESOLVED_DEFAULT = LAYOUT_DIRECTION_LTR;

	public static final int TEXT_DIRECTION_INHERIT = 0;

	public static final int TEXT_DIRECTION_FIRST_STRONG = 1;

	public static final int TEXT_DIRECTION_ANY_RTL = 2;

	public static final int TEXT_DIRECTION_LTR = 3;

	public static final int TEXT_DIRECTION_RTL = 4;

	public static final int TEXT_DIRECTION_LOCALE = 5;

	public static final int TEXT_DIRECTION_FIRST_STRONG_LTR = 6;

	public static final int TEXT_DIRECTION_FIRST_STRONG_RTL = 7;

	private static final int TEXT_DIRECTION_DEFAULT = TEXT_DIRECTION_INHERIT;

	static final int TEXT_DIRECTION_RESOLVED_DEFAULT = TEXT_DIRECTION_FIRST_STRONG;

	static final int PFLAG2_TEXT_DIRECTION_MASK_SHIFT = 6;

	static final int PFLAG2_TEXT_DIRECTION_MASK = 0x00000007
			<< PFLAG2_TEXT_DIRECTION_MASK_SHIFT;

	private static final int[] PFLAG2_TEXT_DIRECTION_FLAGS = {
			TEXT_DIRECTION_INHERIT << PFLAG2_TEXT_DIRECTION_MASK_SHIFT,
			TEXT_DIRECTION_FIRST_STRONG << PFLAG2_TEXT_DIRECTION_MASK_SHIFT,
			TEXT_DIRECTION_ANY_RTL << PFLAG2_TEXT_DIRECTION_MASK_SHIFT,
			TEXT_DIRECTION_LTR << PFLAG2_TEXT_DIRECTION_MASK_SHIFT,
			TEXT_DIRECTION_RTL << PFLAG2_TEXT_DIRECTION_MASK_SHIFT,
			TEXT_DIRECTION_LOCALE << PFLAG2_TEXT_DIRECTION_MASK_SHIFT,
			TEXT_DIRECTION_FIRST_STRONG_LTR << PFLAG2_TEXT_DIRECTION_MASK_SHIFT,
			TEXT_DIRECTION_FIRST_STRONG_RTL << PFLAG2_TEXT_DIRECTION_MASK_SHIFT
	};

	static final int PFLAG2_TEXT_DIRECTION_RESOLVED = 0x00000008
			<< PFLAG2_TEXT_DIRECTION_MASK_SHIFT;

	static final int PFLAG2_TEXT_DIRECTION_RESOLVED_MASK_SHIFT = 10;

	static final int PFLAG2_TEXT_DIRECTION_RESOLVED_MASK = 0x00000007
			<< PFLAG2_TEXT_DIRECTION_RESOLVED_MASK_SHIFT;

	static final int PFLAG2_TEXT_DIRECTION_RESOLVED_DEFAULT =
			TEXT_DIRECTION_RESOLVED_DEFAULT << PFLAG2_TEXT_DIRECTION_RESOLVED_MASK_SHIFT;

	public @interface TextAlignment {}

	public static final int TEXT_ALIGNMENT_INHERIT = 0;

	public static final int TEXT_ALIGNMENT_GRAVITY = 1;

	public static final int TEXT_ALIGNMENT_TEXT_START = 2;

	public static final int TEXT_ALIGNMENT_TEXT_END = 3;

	public static final int TEXT_ALIGNMENT_CENTER = 4;

	public static final int TEXT_ALIGNMENT_VIEW_START = 5;

	public static final int TEXT_ALIGNMENT_VIEW_END = 6;

	private static final int TEXT_ALIGNMENT_DEFAULT = TEXT_ALIGNMENT_GRAVITY;

	static final int TEXT_ALIGNMENT_RESOLVED_DEFAULT = TEXT_ALIGNMENT_GRAVITY;

	static final int PFLAG2_TEXT_ALIGNMENT_MASK_SHIFT = 13;

	static final int PFLAG2_TEXT_ALIGNMENT_MASK = 0x00000007 << PFLAG2_TEXT_ALIGNMENT_MASK_SHIFT;

	private static final int[] PFLAG2_TEXT_ALIGNMENT_FLAGS = {
			TEXT_ALIGNMENT_INHERIT << PFLAG2_TEXT_ALIGNMENT_MASK_SHIFT,
			TEXT_ALIGNMENT_GRAVITY << PFLAG2_TEXT_ALIGNMENT_MASK_SHIFT,
			TEXT_ALIGNMENT_TEXT_START << PFLAG2_TEXT_ALIGNMENT_MASK_SHIFT,
			TEXT_ALIGNMENT_TEXT_END << PFLAG2_TEXT_ALIGNMENT_MASK_SHIFT,
			TEXT_ALIGNMENT_CENTER << PFLAG2_TEXT_ALIGNMENT_MASK_SHIFT,
			TEXT_ALIGNMENT_VIEW_START << PFLAG2_TEXT_ALIGNMENT_MASK_SHIFT,
			TEXT_ALIGNMENT_VIEW_END << PFLAG2_TEXT_ALIGNMENT_MASK_SHIFT
	};

	static final int PFLAG2_TEXT_ALIGNMENT_RESOLVED = 0x00000008 << PFLAG2_TEXT_ALIGNMENT_MASK_SHIFT;

	static final int PFLAG2_TEXT_ALIGNMENT_RESOLVED_MASK_SHIFT = 17;

	static final int PFLAG2_TEXT_ALIGNMENT_RESOLVED_MASK = 0x00000007
			<< PFLAG2_TEXT_ALIGNMENT_RESOLVED_MASK_SHIFT;

	private static final int PFLAG2_TEXT_ALIGNMENT_RESOLVED_DEFAULT =
			TEXT_ALIGNMENT_RESOLVED_DEFAULT << PFLAG2_TEXT_ALIGNMENT_RESOLVED_MASK_SHIFT;

	static final int PFLAG2_IMPORTANT_FOR_ACCESSIBILITY_SHIFT = 20;

	public static final int IMPORTANT_FOR_ACCESSIBILITY_AUTO = 0x00000000;

	public static final int IMPORTANT_FOR_ACCESSIBILITY_YES = 0x00000001;

	static final int IMPORTANT_FOR_ACCESSIBILITY_DEFAULT = IMPORTANT_FOR_ACCESSIBILITY_AUTO;

	public static final int ACCESSIBILITY_LIVE_REGION_NONE = 0x00000000;

	static final int ACCESSIBILITY_LIVE_REGION_DEFAULT = ACCESSIBILITY_LIVE_REGION_NONE;

	static final int PFLAG2_VIEW_QUICK_REJECTED = 0x10000000;

	static final int PFLAG2_PADDING_RESOLVED = 0x20000000;

	static final int PFLAG2_DRAWABLE_RESOLVED = 0x40000000;

	static final int PFLAG2_HAS_TRANSIENT_STATE = 0x80000000;

	static final int ALL_RTL_PROPERTIES_RESOLVED = PFLAG2_LAYOUT_DIRECTION_RESOLVED |
			PFLAG2_TEXT_DIRECTION_RESOLVED |
			PFLAG2_TEXT_ALIGNMENT_RESOLVED |
			PFLAG2_PADDING_RESOLVED |
			PFLAG2_DRAWABLE_RESOLVED;

	static final int PFLAG3_IS_LAID_OUT = 0x4;

	static final int PFLAG3_MEASURE_NEEDED_BEFORE_LAYOUT = 0x8;

	static final int PFLAG3_APPLYING_INSETS = 0x20;

	static final int PFLAG3_FITTING_SYSTEM_WINDOWS = 0x40;

	static final int PFLAG3_NESTED_SCROLLING_ENABLED = 0x80;

	static final int PFLAG3_SCROLL_INDICATOR_TOP = 0x0100;

	static final int PFLAG3_SCROLL_INDICATOR_BOTTOM = 0x0200;

	static final int PFLAG3_SCROLL_INDICATOR_LEFT = 0x0400;

	static final int PFLAG3_SCROLL_INDICATOR_RIGHT = 0x0800;

	static final int PFLAG3_SCROLL_INDICATOR_START = 0x1000;

	static final int PFLAG3_SCROLL_INDICATOR_END = 0x2000;

	static final int SCROLL_INDICATORS_PFLAG3_MASK = PFLAG3_SCROLL_INDICATOR_TOP
			| PFLAG3_SCROLL_INDICATOR_BOTTOM | PFLAG3_SCROLL_INDICATOR_LEFT
			| PFLAG3_SCROLL_INDICATOR_RIGHT | PFLAG3_SCROLL_INDICATOR_START
			| PFLAG3_SCROLL_INDICATOR_END;

	static final int SCROLL_INDICATORS_TO_PFLAGS3_LSHIFT = 8;

	public static final int SCROLL_INDICATOR_TOP =
			PFLAG3_SCROLL_INDICATOR_TOP >> SCROLL_INDICATORS_TO_PFLAGS3_LSHIFT;

	public static final int SCROLL_INDICATOR_BOTTOM =
			PFLAG3_SCROLL_INDICATOR_BOTTOM >> SCROLL_INDICATORS_TO_PFLAGS3_LSHIFT;

	public static final int SCROLL_INDICATOR_LEFT =
			PFLAG3_SCROLL_INDICATOR_LEFT >> SCROLL_INDICATORS_TO_PFLAGS3_LSHIFT;

	public static final int SCROLL_INDICATOR_RIGHT =
			PFLAG3_SCROLL_INDICATOR_RIGHT >> SCROLL_INDICATORS_TO_PFLAGS3_LSHIFT;

	public static final int SCROLL_INDICATOR_START =
			PFLAG3_SCROLL_INDICATOR_START >> SCROLL_INDICATORS_TO_PFLAGS3_LSHIFT;

	public static final int SCROLL_INDICATOR_END =
			PFLAG3_SCROLL_INDICATOR_END >> SCROLL_INDICATORS_TO_PFLAGS3_LSHIFT;

	private static final int PFLAG3_CLUSTER = 0x8000;

	private static final int PFLAG3_FINGER_DOWN = 0x20000;

	private static final int PFLAG3_FOCUSED_BY_DEFAULT = 0x40000;

	private static final int PFLAG3_OVERLAPPING_RENDERING_FORCED_VALUE = 0x800000;

	private static final int PFLAG3_HAS_OVERLAPPING_RENDERING_FORCED = 0x1000000;

	static final int PFLAG3_TEMPORARY_DETACH = 0x2000000;

	static final int PFLAG3_NOTIFY_AUTOFILL_ENTER_ON_LAYOUT = 0x8000000;

	private static final int PFLAG3_SCREEN_READER_FOCUSABLE = 0x10000000;

	protected static final int VIEW_STRUCTURE_FOR_ASSIST = 0;

	protected  static final int VIEW_STRUCTURE_FOR_AUTOFILL = 1;

	protected  static final int VIEW_STRUCTURE_FOR_CONTENT_CAPTURE = 2;

	public static final int OVER_SCROLL_ALWAYS = 0;

	public static final int OVER_SCROLL_IF_CONTENT_SCROLLS = 1;

	public static final int OVER_SCROLL_NEVER = 2;

	public static final int PUBLIC_STATUS_BAR_VISIBILITY_MASK = 0x00003FF7;

	public static final int FIND_VIEWS_WITH_TEXT = 0x00000001;

	public static final int FIND_VIEWS_WITH_CONTENT_DESCRIPTION = 0x00000002;

	private int mOverScrollMode;

	AttachInfo mAttachInfo;

	public int mPrivateFlags;

	int mPrivateFlags2;

	int mPrivateFlags3;

	int mSystemUiVisibility;

	int mTransientStateCount = 0;

	int mWindowAttachCount;

	int mViewFlags;

	protected int mLeft;

	protected int mRight;

	protected int mTop;

	protected int mBottom;

	protected int mScrollX;

	protected int mScrollY;

	private Insets mLayoutInsets;

	private CharSequence mContentDescription;

	private CharSequence mAccessibilityPaneTitle;

	private int mLabelForId = View.NO_ID;

	private int mAccessibilityTraversalAfterId = NO_ID;

	private MatchIdPredicate mMatchIdPredicate;

	protected int mUserPaddingRight;

	protected int mUserPaddingBottom;

	protected int mUserPaddingLeft;

	int mUserPaddingStart;

	int mUserPaddingEnd;

	int mUserPaddingLeftInitial;

	int mUserPaddingRightInitial;

	private static final int UNDEFINED_PADDING = Integer.MIN_VALUE;

	private boolean mLeftPaddingDefined = false;

	private boolean mRightPaddingDefined = false;

	// -1 until the first measure: AndroidLayout.c measures with these when GTK gives no size
	private int oldWidthMeasureSpec = -1;

	private int oldHeightMeasureSpec = -1;

	private Drawable mBackground;

	private TintInfo mBackgroundTint;

	private ForegroundInfo mForegroundInfo;

	private Drawable mScrollIndicatorDrawable;

	private int mBackgroundResource;

	private boolean mBackgroundSizeChanged;

	private Drawable mDefaultFocusHighlight;

	private Drawable mDefaultFocusHighlightCache;

	private boolean mDefaultFocusHighlightSizeChanged;

	private static final boolean sUseDefaultFocusHighlight = false;

	private String mTransitionName;

	static class TintInfo {
		ColorStateList mTintList;
		BlendMode mBlendMode;
		boolean mHasTintMode;
		boolean mHasTintList;
	}

	private static class ForegroundInfo {
		private Drawable mDrawable;
		private TintInfo mTintInfo;
		private int mGravity = Gravity.FILL;
		private boolean mInsidePadding = true;
		private boolean mBoundsChanged = true;
		private final Rect mSelfBounds = new Rect();
		private final Rect mOverlayBounds = new Rect();
	}

	static class ListenerInfo {
		protected OnFocusChangeListener mOnFocusChangeListener;

		private ArrayList<OnLayoutChangeListener> mOnLayoutChangeListeners;

		protected OnScrollChangeListener mOnScrollChangeListener;

		private CopyOnWriteArrayList<OnAttachStateChangeListener> mOnAttachStateChangeListeners;

		public OnClickListener mOnClickListener;

		protected OnLongClickListener mOnLongClickListener;

		protected OnContextClickListener mOnContextClickListener;

		protected OnCreateContextMenuListener mOnCreateContextMenuListener;

		private OnKeyListener mOnKeyListener;

		private OnTouchListener mOnTouchListener;

		private OnHoverListener mOnHoverListener;

		private OnGenericMotionListener mOnGenericMotionListener;

		private OnDragListener mOnDragListener;

		private OnSystemUiVisibilityChangeListener mOnSystemUiVisibilityChangeListener;

		OnApplyWindowInsetsListener mOnApplyWindowInsetsListener;

		OnCapturedPointerListener mOnCapturedPointerListener;

		private ArrayList<OnUnhandledKeyEventListener> mUnhandledKeyListeners;

		private List<Rect> mSystemGestureExclusionRects;
	}

	ListenerInfo mListenerInfo;

	private float mLongClickX = Float.NaN;

	private float mLongClickY = Float.NaN;

	protected Context mContext;

	private final Resources mResources;

	private ScrollabilityCache mScrollCache;

	private int[] mDrawableState = null;

	ViewOutlineProvider mOutlineProvider = ViewOutlineProvider.BACKGROUND;

	private StateListAnimator mStateListAnimator;

	private int mNextFocusLeftId = View.NO_ID;

	private int mNextFocusRightId = View.NO_ID;

	private int mNextFocusUpId = View.NO_ID;

	private int mNextFocusDownId = View.NO_ID;

	int mNextFocusForwardId = View.NO_ID;

	int mNextClusterForwardId = View.NO_ID;

	boolean mDefaultFocusHighlightEnabled = true;

	private CheckForLongPress mPendingCheckForLongPress;

	private CheckForTap mPendingCheckForTap = null;

	private PerformClick mPerformClick;

	private UnsetPressedState mUnsetPressedState;

	private boolean mHasPerformedLongPress;

	private boolean mInContextButtonPress;

	private boolean mIgnoreNextUpEvent;

	private int mMinHeight;

	private int mMinWidth;

	private TouchDelegate mTouchDelegate = null;

	private int mTouchSlop;

	private int mVerticalScrollbarPosition;

	public static final int SCROLLBAR_POSITION_DEFAULT = 0;

	public static final int SCROLLBAR_POSITION_LEFT = 1;

	public static final int SCROLLBAR_POSITION_RIGHT = 2;

	public static final int LAYER_TYPE_NONE = 0;

	public static final int LAYER_TYPE_SOFTWARE = 1;

	public static final int LAYER_TYPE_HARDWARE = 2;

	ViewOverlay mOverlay;

	private ViewParent mNestedScrollingParent;

	private static final AtomicInteger sNextGeneratedId = new AtomicInteger(1);

	private int[] mTempNestedScrollConsumed;

	private int mSourceLayoutId = ID_NULL;

	private int mExplicitStyle;

	public View(Context context) {
		this((AttributeSet) null, context);
	}

	private View(AttributeSet attrs, Context context) {
		mContext = context;
		this.attrs = attrs;
		mResources = context != null ? context.getResources() : null;
		mViewFlags = SOUND_EFFECTS_ENABLED | HAPTIC_FEEDBACK_ENABLED | FOCUSABLE_AUTO;

		mPrivateFlags2 =
				(LAYOUT_DIRECTION_DEFAULT << PFLAG2_LAYOUT_DIRECTION_MASK_SHIFT) |
				(TEXT_DIRECTION_DEFAULT << PFLAG2_TEXT_DIRECTION_MASK_SHIFT) |
				(PFLAG2_TEXT_DIRECTION_RESOLVED_DEFAULT) |
				(TEXT_ALIGNMENT_DEFAULT << PFLAG2_TEXT_ALIGNMENT_MASK_SHIFT) |
				(PFLAG2_TEXT_ALIGNMENT_RESOLVED_DEFAULT) |
				(IMPORTANT_FOR_ACCESSIBILITY_DEFAULT << PFLAG2_IMPORTANT_FOR_ACCESSIBILITY_SHIFT);
		mTouchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
		setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
		mUserPaddingStart = UNDEFINED_PADDING;
		mUserPaddingEnd = UNDEFINED_PADDING;
		widget = native_constructor(context, attrs);
		native_setPadding(widget, paddingLeft, paddingTop, paddingRight, paddingBottom);
	}

	public View(Context context, AttributeSet attrs) {
		this(context, attrs, 0);
	}

	public View(Context context, AttributeSet attrs, int defStyleAttr) {
		this(context, attrs, defStyleAttr, 0);
	}

	public View(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		this(attrs, context);

		final TypedArray a = context.obtainStyledAttributes(
				attrs, com.android.internal.R.styleable.View, defStyleAttr, defStyleRes);

		retrieveExplicitStyle(context.getTheme(), attrs);
		saveAttributeDataForStyleable(context, com.android.internal.R.styleable.View, attrs, a,
				defStyleAttr, defStyleRes);

		Drawable background = null;

		int leftPadding = -1;
		int topPadding = -1;
		int rightPadding = -1;
		int bottomPadding = -1;
		int startPadding = UNDEFINED_PADDING;
		int endPadding = UNDEFINED_PADDING;

		int padding = -1;
		int paddingHorizontal = -1;
		int paddingVertical = -1;

		int viewFlagValues = 0;
		int viewFlagMasks = 0;

		boolean setScrollContainer = false;

		int x = 0;
		int y = 0;

		float tx = 0;
		float ty = 0;
		float tz = 0;
		float elevation = 0;
		float rotation = 0;
		float rotationX = 0;
		float rotationY = 0;
		float sx = 1f;
		float sy = 1f;
		boolean transformSet = false;

		int scrollbarStyle = SCROLLBARS_INSIDE_OVERLAY;
		int overScrollMode = mOverScrollMode;
		boolean initializeScrollbars = false;
		boolean initializeScrollIndicators = false;

		boolean startPaddingDefined = false;
		boolean endPaddingDefined = false;
		boolean leftPaddingDefined = false;
		boolean rightPaddingDefined = false;

		final int targetSdkVersion = context.getApplicationInfo().targetSdkVersion;

		viewFlagValues |= FOCUSABLE_AUTO;
		viewFlagMasks |= FOCUSABLE_AUTO;

		final int N = a.getIndexCount();
		for (int i = 0; i < N; i++) {
			int attr = a.getIndex(i);
			switch (attr) {
				case com.android.internal.R.styleable.View_background:
					background = a.getDrawable(attr);
					break;
				case com.android.internal.R.styleable.View_padding:
					padding = a.getDimensionPixelSize(attr, -1);
					mUserPaddingLeftInitial = padding;
					mUserPaddingRightInitial = padding;
					leftPaddingDefined = true;
					rightPaddingDefined = true;
					break;
				case com.android.internal.R.styleable.View_paddingHorizontal:
					paddingHorizontal = a.getDimensionPixelSize(attr, -1);
					mUserPaddingLeftInitial = paddingHorizontal;
					mUserPaddingRightInitial = paddingHorizontal;
					leftPaddingDefined = true;
					rightPaddingDefined = true;
					break;
				case com.android.internal.R.styleable.View_paddingVertical:
					paddingVertical = a.getDimensionPixelSize(attr, -1);
					break;
				case com.android.internal.R.styleable.View_paddingLeft:
					leftPadding = a.getDimensionPixelSize(attr, -1);
					mUserPaddingLeftInitial = leftPadding;
					leftPaddingDefined = true;
					break;
				case com.android.internal.R.styleable.View_paddingTop:
					topPadding = a.getDimensionPixelSize(attr, -1);
					break;
				case com.android.internal.R.styleable.View_paddingRight:
					rightPadding = a.getDimensionPixelSize(attr, -1);
					mUserPaddingRightInitial = rightPadding;
					rightPaddingDefined = true;
					break;
				case com.android.internal.R.styleable.View_paddingBottom:
					bottomPadding = a.getDimensionPixelSize(attr, -1);
					break;
				case com.android.internal.R.styleable.View_paddingStart:
					startPadding = a.getDimensionPixelSize(attr, UNDEFINED_PADDING);
					startPaddingDefined = (startPadding != UNDEFINED_PADDING);
					break;
				case com.android.internal.R.styleable.View_paddingEnd:
					endPadding = a.getDimensionPixelSize(attr, UNDEFINED_PADDING);
					endPaddingDefined = (endPadding != UNDEFINED_PADDING);
					break;
				case com.android.internal.R.styleable.View_scrollX:
					x = a.getDimensionPixelOffset(attr, 0);
					break;
				case com.android.internal.R.styleable.View_scrollY:
					y = a.getDimensionPixelOffset(attr, 0);
					break;
				case com.android.internal.R.styleable.View_alpha:
					setAlpha(a.getFloat(attr, 1f));
					break;
				case com.android.internal.R.styleable.View_transformPivotX:
					setPivotX(a.getDimension(attr, 0));
					break;
				case com.android.internal.R.styleable.View_transformPivotY:
					setPivotY(a.getDimension(attr, 0));
					break;
				case com.android.internal.R.styleable.View_translationX:
					tx = a.getDimension(attr, 0);
					transformSet = true;
					break;
				case com.android.internal.R.styleable.View_translationY:
					ty = a.getDimension(attr, 0);
					transformSet = true;
					break;
				case com.android.internal.R.styleable.View_translationZ:
					tz = a.getDimension(attr, 0);
					transformSet = true;
					break;
				case com.android.internal.R.styleable.View_elevation:
					elevation = a.getDimension(attr, 0);
					transformSet = true;
					break;
				case com.android.internal.R.styleable.View_rotation:
					rotation = a.getFloat(attr, 0);
					transformSet = true;
					break;
				case com.android.internal.R.styleable.View_rotationX:
					rotationX = a.getFloat(attr, 0);
					transformSet = true;
					break;
				case com.android.internal.R.styleable.View_rotationY:
					rotationY = a.getFloat(attr, 0);
					transformSet = true;
					break;
				case com.android.internal.R.styleable.View_scaleX:
					sx = a.getFloat(attr, 1f);
					transformSet = true;
					break;
				case com.android.internal.R.styleable.View_scaleY:
					sy = a.getFloat(attr, 1f);
					transformSet = true;
					break;
				case com.android.internal.R.styleable.View_id:
					id = a.getResourceId(attr, NO_ID);
					break;
				case com.android.internal.R.styleable.View_tag:
					mTag = a.getText(attr);
					break;
				case com.android.internal.R.styleable.View_fitsSystemWindows:
					if (a.getBoolean(attr, false)) {
						viewFlagValues |= FITS_SYSTEM_WINDOWS;
						viewFlagMasks |= FITS_SYSTEM_WINDOWS;
					}
					break;
				case com.android.internal.R.styleable.View_focusable:
					viewFlagValues = (viewFlagValues & ~FOCUSABLE_MASK) | getFocusableAttribute(a);
					if ((viewFlagValues & FOCUSABLE_AUTO) == 0) {
						viewFlagMasks |= FOCUSABLE_MASK;
					}
					break;
				case com.android.internal.R.styleable.View_focusableInTouchMode:
					if (a.getBoolean(attr, false)) {
						viewFlagValues &= ~FOCUSABLE_AUTO;
						viewFlagValues |= FOCUSABLE_IN_TOUCH_MODE | FOCUSABLE;
						viewFlagMasks |= FOCUSABLE_IN_TOUCH_MODE | FOCUSABLE_MASK;
					}
					break;
				case com.android.internal.R.styleable.View_clickable:
					if (a.getBoolean(attr, false)) {
						viewFlagValues |= CLICKABLE;
						viewFlagMasks |= CLICKABLE;
					}
					break;
				case com.android.internal.R.styleable.View_longClickable:
					if (a.getBoolean(attr, false)) {
						viewFlagValues |= LONG_CLICKABLE;
						viewFlagMasks |= LONG_CLICKABLE;
					}
					break;
				case com.android.internal.R.styleable.View_contextClickable:
					if (a.getBoolean(attr, false)) {
						viewFlagValues |= CONTEXT_CLICKABLE;
						viewFlagMasks |= CONTEXT_CLICKABLE;
					}
					break;
				case com.android.internal.R.styleable.View_saveEnabled:
					if (!a.getBoolean(attr, true)) {
						viewFlagValues |= SAVE_DISABLED;
						viewFlagMasks |= SAVE_DISABLED_MASK;
					}
					break;
				case com.android.internal.R.styleable.View_duplicateParentState:
					if (a.getBoolean(attr, false)) {
						viewFlagValues |= DUPLICATE_PARENT_STATE;
						viewFlagMasks |= DUPLICATE_PARENT_STATE;
					}
					break;
				case com.android.internal.R.styleable.View_visibility:
					final int visibility = a.getInt(attr, 0);
					if (visibility != 0) {
						viewFlagValues |= VISIBILITY_FLAGS[visibility];
						viewFlagMasks |= VISIBILITY_MASK;
					}
					break;
				case com.android.internal.R.styleable.View_layoutDirection:

					mPrivateFlags2 &=
							~(PFLAG2_LAYOUT_DIRECTION_MASK | PFLAG2_LAYOUT_DIRECTION_RESOLVED_MASK);

					final int layoutDirection = a.getInt(attr, -1);
					final int value = (layoutDirection != -1) ?
							LAYOUT_DIRECTION_FLAGS[layoutDirection] : LAYOUT_DIRECTION_DEFAULT;
					mPrivateFlags2 |= (value << PFLAG2_LAYOUT_DIRECTION_MASK_SHIFT);
					break;
				case com.android.internal.R.styleable.View_drawingCacheQuality:
					final int cacheQuality = a.getInt(attr, 0);
					if (cacheQuality != 0) {
						viewFlagValues |= DRAWING_CACHE_QUALITY_FLAGS[cacheQuality];
						viewFlagMasks |= DRAWING_CACHE_QUALITY_MASK;
					}
					break;
				case com.android.internal.R.styleable.View_contentDescription:
					setContentDescription(a.getString(attr));
					break;
				case com.android.internal.R.styleable.View_accessibilityTraversalBefore:
					setAccessibilityTraversalBefore(a.getResourceId(attr, NO_ID));
					break;
				case com.android.internal.R.styleable.View_accessibilityTraversalAfter:
					setAccessibilityTraversalAfter(a.getResourceId(attr, NO_ID));
					break;
				case com.android.internal.R.styleable.View_labelFor:
					setLabelFor(a.getResourceId(attr, NO_ID));
					break;
				case com.android.internal.R.styleable.View_soundEffectsEnabled:
					if (!a.getBoolean(attr, true)) {
						viewFlagValues &= ~SOUND_EFFECTS_ENABLED;
						viewFlagMasks |= SOUND_EFFECTS_ENABLED;
					}
					break;
				case com.android.internal.R.styleable.View_hapticFeedbackEnabled:
					if (!a.getBoolean(attr, true)) {
						viewFlagValues &= ~HAPTIC_FEEDBACK_ENABLED;
						viewFlagMasks |= HAPTIC_FEEDBACK_ENABLED;
					}
					break;
				case R.styleable.View_scrollbars:
					final int scrollbars = a.getInt(attr, SCROLLBARS_NONE);
					if (scrollbars != SCROLLBARS_NONE) {
						viewFlagValues |= scrollbars;
						viewFlagMasks |= SCROLLBARS_MASK;
						initializeScrollbars = true;
					}
					break;

				case R.styleable.View_fadingEdge:
					if (targetSdkVersion >= Build.VERSION_CODES.ICE_CREAM_SANDWICH) {
						break;
					}

				case R.styleable.View_requiresFadingEdge:
					final int fadingEdge = a.getInt(attr, FADING_EDGE_NONE);
					if (fadingEdge != FADING_EDGE_NONE) {
						viewFlagValues |= fadingEdge;
						viewFlagMasks |= FADING_EDGE_MASK;
						initializeFadingEdgeInternal(a);
					}
					break;
				case R.styleable.View_scrollbarStyle:
					scrollbarStyle = a.getInt(attr, SCROLLBARS_INSIDE_OVERLAY);
					if (scrollbarStyle != SCROLLBARS_INSIDE_OVERLAY) {
						viewFlagValues |= scrollbarStyle & SCROLLBARS_STYLE_MASK;
						viewFlagMasks |= SCROLLBARS_STYLE_MASK;
					}
					break;
				case R.styleable.View_isScrollContainer:
					setScrollContainer = true;
					if (a.getBoolean(attr, false)) {
						setScrollContainer(true);
					}
					break;
				case com.android.internal.R.styleable.View_keepScreenOn:
					if (a.getBoolean(attr, false)) {
						viewFlagValues |= KEEP_SCREEN_ON;
						viewFlagMasks |= KEEP_SCREEN_ON;
					}
					break;
				case R.styleable.View_filterTouchesWhenObscured:
					if (a.getBoolean(attr, false)) {
						viewFlagValues |= FILTER_TOUCHES_WHEN_OBSCURED;
						viewFlagMasks |= FILTER_TOUCHES_WHEN_OBSCURED;
					}
					break;
				case R.styleable.View_nextFocusLeft:
					mNextFocusLeftId = a.getResourceId(attr, View.NO_ID);
					break;
				case R.styleable.View_nextFocusRight:
					mNextFocusRightId = a.getResourceId(attr, View.NO_ID);
					break;
				case R.styleable.View_nextFocusUp:
					mNextFocusUpId = a.getResourceId(attr, View.NO_ID);
					break;
				case R.styleable.View_nextFocusDown:
					mNextFocusDownId = a.getResourceId(attr, View.NO_ID);
					break;
				case R.styleable.View_nextFocusForward:
					mNextFocusForwardId = a.getResourceId(attr, View.NO_ID);
					break;
				case R.styleable.View_nextClusterForward:
					mNextClusterForwardId = a.getResourceId(attr, View.NO_ID);
					break;
				case R.styleable.View_minWidth:
					mMinWidth = a.getDimensionPixelSize(attr, 0);
					break;
				case R.styleable.View_minHeight:
					mMinHeight = a.getDimensionPixelSize(attr, 0);
					break;
				case R.styleable.View_onClick:
					if (context.isRestricted()) {
						throw new IllegalStateException("The android:onClick attribute cannot "
								+ "be used within a restricted context");
					}

					final String handlerName = a.getString(attr);
					if (handlerName != null) {
						setOnClickListener(new DeclaredOnClickListener(this, handlerName));
					}
					break;
				case R.styleable.View_overScrollMode:
					overScrollMode = a.getInt(attr, OVER_SCROLL_IF_CONTENT_SCROLLS);
					break;
				case R.styleable.View_verticalScrollbarPosition:
					mVerticalScrollbarPosition = a.getInt(attr, SCROLLBAR_POSITION_DEFAULT);
					break;
				case R.styleable.View_layerType:
					setLayerType(a.getInt(attr, LAYER_TYPE_NONE), null);
					break;
				case R.styleable.View_textDirection:

					mPrivateFlags2 &= ~PFLAG2_TEXT_DIRECTION_MASK;

					final int textDirection = a.getInt(attr, -1);
					if (textDirection != -1) {
						mPrivateFlags2 |= PFLAG2_TEXT_DIRECTION_FLAGS[textDirection];
					}
					break;
				case R.styleable.View_textAlignment:

					mPrivateFlags2 &= ~PFLAG2_TEXT_ALIGNMENT_MASK;

					final int textAlignment = a.getInt(attr, TEXT_ALIGNMENT_DEFAULT);
					mPrivateFlags2 |= PFLAG2_TEXT_ALIGNMENT_FLAGS[textAlignment];
					break;
				case R.styleable.View_importantForAccessibility:
					setImportantForAccessibility(a.getInt(attr,
							IMPORTANT_FOR_ACCESSIBILITY_DEFAULT));
					break;
				case R.styleable.View_accessibilityLiveRegion:
					setAccessibilityLiveRegion(a.getInt(attr, ACCESSIBILITY_LIVE_REGION_DEFAULT));
					break;
				case R.styleable.View_transitionName:
					setTransitionName(a.getString(attr));
					break;
				case R.styleable.View_nestedScrollingEnabled:
					setNestedScrollingEnabled(a.getBoolean(attr, false));
					break;
				case R.styleable.View_stateListAnimator:
					setStateListAnimator(AnimatorInflater.loadStateListAnimator(context,
							a.getResourceId(attr, 0)));
					break;
				case R.styleable.View_backgroundTint:

					if (mBackgroundTint == null) {
						mBackgroundTint = new TintInfo();
					}
					mBackgroundTint.mTintList = a.getColorStateList(
							R.styleable.View_backgroundTint);
					mBackgroundTint.mHasTintList = true;
					break;
				case R.styleable.View_backgroundTintMode:

					if (mBackgroundTint == null) {
						mBackgroundTint = new TintInfo();
					}
					mBackgroundTint.mBlendMode = Drawable.parseBlendMode(a.getInt(
							R.styleable.View_backgroundTintMode, -1), null);
					mBackgroundTint.mHasTintMode = true;
					break;
				case R.styleable.View_foreground:
					if (targetSdkVersion >= Build.VERSION_CODES.M || this instanceof FrameLayout) {
						setForeground(a.getDrawable(attr));
					}
					break;
				case R.styleable.View_foregroundGravity:
					if (targetSdkVersion >= Build.VERSION_CODES.M || this instanceof FrameLayout) {
						setForegroundGravity(a.getInt(attr, Gravity.NO_GRAVITY));
					}
					break;
				case R.styleable.View_foregroundTintMode:
					if (targetSdkVersion >= Build.VERSION_CODES.M || this instanceof FrameLayout) {
						setForegroundTintBlendMode(
								Drawable.parseBlendMode(a.getInt(attr, -1),
										null));
					}
					break;
				case R.styleable.View_foregroundTint:
					if (targetSdkVersion >= Build.VERSION_CODES.M || this instanceof FrameLayout) {
						setForegroundTintList(a.getColorStateList(attr));
					}
					break;
				case R.styleable.View_foregroundInsidePadding:
					if (targetSdkVersion >= Build.VERSION_CODES.M || this instanceof FrameLayout) {
						if (mForegroundInfo == null) {
							mForegroundInfo = new ForegroundInfo();
						}
						mForegroundInfo.mInsidePadding = a.getBoolean(attr,
								mForegroundInfo.mInsidePadding);
					}
					break;
				case R.styleable.View_scrollIndicators:
					final int scrollIndicators =
							(a.getInt(attr, 0) << SCROLL_INDICATORS_TO_PFLAGS3_LSHIFT)
									& SCROLL_INDICATORS_PFLAG3_MASK;
					if (scrollIndicators != 0) {
						mPrivateFlags3 |= scrollIndicators;
						initializeScrollIndicators = true;
					}
					break;
				case R.styleable.View_forceHasOverlappingRendering:
					if (a.peekValue(attr) != null) {
						forceHasOverlappingRendering(a.getBoolean(attr, true));
					}
					break;
				case R.styleable.View_tooltipText:
					setTooltipText(a.getText(attr));
					break;
				case R.styleable.View_keyboardNavigationCluster:
					if (a.peekValue(attr) != null) {
						setKeyboardNavigationCluster(a.getBoolean(attr, true));
					}
					break;
				case R.styleable.View_focusedByDefault:
					if (a.peekValue(attr) != null) {
						setFocusedByDefault(a.getBoolean(attr, true));
					}
					break;
				case R.styleable.View_autofillHints:
					if (a.peekValue(attr) != null) {
						CharSequence[] rawHints = null;
						String rawString = null;

						if (a.getType(attr) == TypedValue.TYPE_REFERENCE) {
							int resId = a.getResourceId(attr, 0);

							try {
								rawHints = a.getTextArray(attr);
							} catch (Resources.NotFoundException e) {
								rawString = getResources().getString(resId);
							}
						} else {
							rawString = a.getString(attr);
						}

						if (rawHints == null) {
							if (rawString == null) {
								throw new IllegalArgumentException(
										"Could not resolve autofillHints");
							} else {
								rawHints = rawString.split(",");
							}
						}

						String[] hints = new String[rawHints.length];

						int numHints = rawHints.length;
						for (int rawHintNum = 0; rawHintNum < numHints; rawHintNum++) {
							hints[rawHintNum] = rawHints[rawHintNum].toString().trim();
						}
						setAutofillHints(hints);
					}
					break;
				case R.styleable.View_importantForAutofill:
					if (a.peekValue(attr) != null) {
						setImportantForAutofill(a.getInt(attr, IMPORTANT_FOR_AUTOFILL_AUTO));
					}
					break;
				case R.styleable.View_defaultFocusHighlightEnabled:
					if (a.peekValue(attr) != null) {
						setDefaultFocusHighlightEnabled(a.getBoolean(attr, true));
					}
					break;
				case R.styleable.View_screenReaderFocusable:
					if (a.peekValue(attr) != null) {
						setScreenReaderFocusable(a.getBoolean(attr, false));
					}
					break;
				case R.styleable.View_accessibilityPaneTitle:
					if (a.peekValue(attr) != null) {
						setAccessibilityPaneTitle(a.getString(attr));
					}
					break;
				case com.android.internal.R.styleable.View_accessibilityHeading:
					setAccessibilityHeading(a.getBoolean(attr, false));
					break;
			}
		}

		setOverScrollMode(overScrollMode);

		mUserPaddingStart = startPadding;
		mUserPaddingEnd = endPadding;

		if (background != null) {
			setBackground(background);
		}

		mLeftPaddingDefined = leftPaddingDefined;
		mRightPaddingDefined = rightPaddingDefined;

		if (padding >= 0) {
			leftPadding = padding;
			topPadding = padding;
			rightPadding = padding;
			bottomPadding = padding;
			mUserPaddingLeftInitial = padding;
			mUserPaddingRightInitial = padding;
		} else {
			if (paddingHorizontal >= 0) {
				leftPadding = paddingHorizontal;
				rightPadding = paddingHorizontal;
				mUserPaddingLeftInitial = paddingHorizontal;
				mUserPaddingRightInitial = paddingHorizontal;
			}
			if (paddingVertical >= 0) {
				topPadding = paddingVertical;
				bottomPadding = paddingVertical;
			}
		}

		if (isRtlCompatibilityMode()) {
			if (!mLeftPaddingDefined && startPaddingDefined) {
				leftPadding = startPadding;
			}
			mUserPaddingLeftInitial = (leftPadding >= 0) ? leftPadding : mUserPaddingLeftInitial;
			if (!mRightPaddingDefined && endPaddingDefined) {
				rightPadding = endPadding;
			}
			mUserPaddingRightInitial = (rightPadding >= 0) ? rightPadding : mUserPaddingRightInitial;
		} else {
			final boolean hasRelativePadding = startPaddingDefined || endPaddingDefined;

			if (mLeftPaddingDefined && !hasRelativePadding) {
				mUserPaddingLeftInitial = leftPadding;
			}
			if (mRightPaddingDefined && !hasRelativePadding) {
				mUserPaddingRightInitial = rightPadding;
			}
		}

		internalSetPadding(
				mUserPaddingLeftInitial,
				topPadding >= 0 ? topPadding : paddingTop,
				mUserPaddingRightInitial,
				bottomPadding >= 0 ? bottomPadding : paddingBottom);

		if (viewFlagMasks != 0) {
			setFlags(viewFlagValues, viewFlagMasks);
		}

		if (initializeScrollbars) {
			initializeScrollbarsInternal(a);
		}

		if (initializeScrollIndicators) {
			initializeScrollIndicatorsInternal();
		}

		a.recycle();

		if (scrollbarStyle != SCROLLBARS_INSIDE_OVERLAY) {
			recomputePadding();
		}

		if (x != 0 || y != 0) {
			scrollTo(x, y);
		}

		if (transformSet) {
			setTranslationX(tx);
			setTranslationY(ty);
			setTranslationZ(tz);
			setElevation(elevation);
			setRotation(rotation);
			setRotationX(rotationX);
			setRotationY(rotationY);
			setScaleX(sx);
			setScaleY(sy);
		}

		if (!setScrollContainer && (viewFlagValues&SCROLLBARS_VERTICAL) != 0) {
			setScrollContainer(true);
		}

		computeOpaqueFlags();
	}

	public int getExplicitStyle() {
		if (!sDebugViewAttributes) {
			return ID_NULL;
		}
		return mExplicitStyle;
	}

	private static class DeclaredOnClickListener implements OnClickListener {
		private final View mHostView;
		private final String mMethodName;

		private Method mResolvedMethod;
		private Context mResolvedContext;

		public DeclaredOnClickListener(View hostView, String methodName) {
			mHostView = hostView;
			mMethodName = methodName;
		}

		@Override
		public void onClick(View v) {
			if (mResolvedMethod == null) {
				resolveMethod(mHostView.getContext(), mMethodName);
			}

			try {
				mResolvedMethod.invoke(mResolvedContext, v);
			} catch (IllegalAccessException e) {
				throw new IllegalStateException(
						"Could not execute non-public method for android:onClick", e);
			} catch (InvocationTargetException e) {
				throw new IllegalStateException(
						"Could not execute method for android:onClick", e);
			}
		}

		private void resolveMethod(Context context, String name) {
			while (context != null) {
				try {
					if (!context.isRestricted()) {
						final Method method = context.getClass().getMethod(mMethodName, View.class);
						if (method != null) {
							mResolvedMethod = method;
							mResolvedContext = context;
							return;
						}
					}
				} catch (NoSuchMethodException e) {
				}

				if (context instanceof ContextWrapper) {
					context = ((ContextWrapper) context).getBaseContext();
				} else {
					context = null;
				}
			}

			final int id = mHostView.getId();
			final String idText = id == NO_ID ? "" : " with id '"
					+ mHostView.getContext().getResources().getResourceEntryName(id) + "'";
			throw new IllegalStateException("Could not find method " + mMethodName
					+ "(View) in a parent or ancestor Context for android:onClick "
					+ "attribute defined on view " + mHostView.getClass() + idText);
		}
	}

	private void retrieveExplicitStyle(Resources.Theme theme,
			AttributeSet attrs) {
		if (!sDebugViewAttributes) {
			return;
		}
	}

	@Override
	public String toString() {
		StringBuilder out = new StringBuilder(128);
		out.append(getClass().getName());
		out.append('{');
		out.append(Integer.toHexString(System.identityHashCode(this)));
		out.append(' ');
		switch (mViewFlags&VISIBILITY_MASK) {
			case VISIBLE: out.append('V'); break;
			case INVISIBLE: out.append('I'); break;
			case GONE: out.append('G'); break;
			default: out.append('.'); break;
		}
		out.append((mViewFlags & FOCUSABLE) == FOCUSABLE ? 'F' : '.');
		out.append((mViewFlags&ENABLED_MASK) == ENABLED ? 'E' : '.');
		out.append((mViewFlags&DRAW_MASK) == WILL_NOT_DRAW ? '.' : 'D');
		out.append((mViewFlags&SCROLLBARS_HORIZONTAL) != 0 ? 'H' : '.');
		out.append((mViewFlags&SCROLLBARS_VERTICAL) != 0 ? 'V' : '.');
		out.append((mViewFlags&CLICKABLE) != 0 ? 'C' : '.');
		out.append((mViewFlags&LONG_CLICKABLE) != 0 ? 'L' : '.');
		out.append((mViewFlags&CONTEXT_CLICKABLE) != 0 ? 'X' : '.');
		out.append(' ');
		out.append((mPrivateFlags&PFLAG_IS_ROOT_NAMESPACE) != 0 ? 'R' : '.');
		out.append((mPrivateFlags&PFLAG_FOCUSED) != 0 ? 'F' : '.');
		out.append((mPrivateFlags&PFLAG_SELECTED) != 0 ? 'S' : '.');
		if ((mPrivateFlags&PFLAG_PREPRESSED) != 0) {
			out.append('p');
		} else {
			out.append((mPrivateFlags&PFLAG_PRESSED) != 0 ? 'P' : '.');
		}
		out.append((mPrivateFlags&PFLAG_HOVERED) != 0 ? 'H' : '.');
		out.append((mPrivateFlags&PFLAG_ACTIVATED) != 0 ? 'A' : '.');
		out.append((mPrivateFlags&PFLAG_INVALIDATED) != 0 ? 'I' : '.');
		out.append((mPrivateFlags&PFLAG_DIRTY_MASK) != 0 ? 'D' : '.');
		out.append(' ');
		out.append(mLeft);
		out.append(',');
		out.append(mTop);
		out.append('-');
		out.append(mRight);
		out.append(',');
		out.append(mBottom);
		final int id = getId();
		if (id != NO_ID) {
			out.append(" #");
			out.append(Integer.toHexString(id));
			final Resources r = mResources;
			if (id > 0 && Resources.resourceHasPackage(id) && r != null) {
				try {
					String pkgname;
					switch (id&0xff000000) {
						case 0x7f000000:
							pkgname="app";
							break;
						case 0x01000000:
							pkgname="android";
							break;
						default:
							pkgname = r.getResourcePackageName(id);
							break;
					}
					String typename = r.getResourceTypeName(id);
					String entryname = r.getResourceEntryName(id);
					out.append(" ");
					out.append(pkgname);
					out.append(":");
					out.append(typename);
					out.append("/");
					out.append(entryname);
				} catch (Resources.NotFoundException e) {
				}
			}
		}
		if (mAutofillId != null) {
			out.append(" aid="); out.append(mAutofillId);
		}
		out.append("}");
		return out.toString();
	}

	protected void initializeFadingEdgeInternal(TypedArray a) {
		initScrollCache();

		mScrollCache.fadingEdgeLength = a.getDimensionPixelSize(
				R.styleable.View_fadingEdgeLength,
				ViewConfiguration.get(mContext).getScaledFadingEdgeLength());
	}

	private void initializeScrollIndicatorsInternal() {
		if (mScrollIndicatorDrawable == null) {
			mScrollIndicatorDrawable = new ColorDrawable(Color.TRANSPARENT);
		}
	}

	ListenerInfo getListenerInfo() {
		if (mListenerInfo != null) {
			return mListenerInfo;
		}
		mListenerInfo = new ListenerInfo();
		return mListenerInfo;
	}

	public void setOnScrollChangeListener(OnScrollChangeListener l) {
		getListenerInfo().mOnScrollChangeListener = l;
	}

	public void setOnFocusChangeListener(OnFocusChangeListener l) {
		getListenerInfo().mOnFocusChangeListener = l;
	}

	public void addOnLayoutChangeListener(OnLayoutChangeListener listener) {
		ListenerInfo li = getListenerInfo();
		if (li.mOnLayoutChangeListeners == null) {
			li.mOnLayoutChangeListeners = new ArrayList<OnLayoutChangeListener>();
		}
		if (!li.mOnLayoutChangeListeners.contains(listener)) {
			li.mOnLayoutChangeListeners.add(listener);
		}
	}

	public void removeOnLayoutChangeListener(OnLayoutChangeListener listener) {
		ListenerInfo li = mListenerInfo;
		if (li == null || li.mOnLayoutChangeListeners == null) {
			return;
		}
		li.mOnLayoutChangeListeners.remove(listener);
	}

	public void addOnAttachStateChangeListener(OnAttachStateChangeListener listener) {
		ListenerInfo li = getListenerInfo();
		if (li.mOnAttachStateChangeListeners == null) {
			li.mOnAttachStateChangeListeners
					= new CopyOnWriteArrayList<OnAttachStateChangeListener>();
		}
		li.mOnAttachStateChangeListeners.add(listener);
	}

	public void removeOnAttachStateChangeListener(OnAttachStateChangeListener listener) {
		ListenerInfo li = mListenerInfo;
		if (li == null || li.mOnAttachStateChangeListeners == null) {
			return;
		}
		li.mOnAttachStateChangeListeners.remove(listener);
	}

	public OnFocusChangeListener getOnFocusChangeListener() {
		ListenerInfo li = mListenerInfo;
		return li != null ? li.mOnFocusChangeListener : null;
	}

	public void setOnClickListener(OnClickListener l) {
		if (!isClickable()) {
			setClickable(true);
		}
		getListenerInfo().mOnClickListener = l;
	}

	public boolean hasOnClickListeners() {
		ListenerInfo li = mListenerInfo;
		return (li != null && li.mOnClickListener != null);
	}

	public void setOnLongClickListener(OnLongClickListener l) {
		if (!isLongClickable()) {
			setLongClickable(true);
		}
		getListenerInfo().mOnLongClickListener = l;
	}

	public void setOnCreateContextMenuListener(OnCreateContextMenuListener l) {
		if (!isLongClickable()) {
			setLongClickable(true);
		}
		getListenerInfo().mOnCreateContextMenuListener = l;
	}

	private boolean performClickInternal() {
		return performClick();
	}

	public boolean performClick() {
		final boolean result;
		final ListenerInfo li = mListenerInfo;
		if (li != null && li.mOnClickListener != null) {
			playSoundEffect(SoundEffectConstants.CLICK);
			li.mOnClickListener.onClick(this);
			result = true;
		} else {
			result = false;
		}

		return result;
	}

	public boolean callOnClick() {
		ListenerInfo li = mListenerInfo;
		if (li != null && li.mOnClickListener != null) {
			li.mOnClickListener.onClick(this);
			return true;
		}
		return false;
	}

	public boolean performLongClick() {
		return performLongClickInternal(mLongClickX, mLongClickY);
	}

	public boolean performLongClick(float x, float y) {
		mLongClickX = x;
		mLongClickY = y;
		final boolean handled = performLongClick();
		mLongClickX = Float.NaN;
		mLongClickY = Float.NaN;
		return handled;
	}

	private boolean performLongClickInternal(float x, float y) {
		boolean handled = false;
		final ListenerInfo li = mListenerInfo;
		if (li != null && li.mOnLongClickListener != null) {
			handled = li.mOnLongClickListener.onLongClick(View.this);
		}
		if (!handled) {
			final boolean isAnchored = !Float.isNaN(x) && !Float.isNaN(y);
			handled = isAnchored ? showContextMenu(x, y) : showContextMenu();
		}
		if (handled) {
			performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
		}
		return handled;
	}

	public boolean performContextClick(float x, float y) {
		return performContextClick();
	}

	public boolean performContextClick() {
		boolean handled = false;
		ListenerInfo li = mListenerInfo;
		if (li != null && li.mOnContextClickListener != null) {
			handled = li.mOnContextClickListener.onContextClick(View.this);
		}
		if (handled) {
			performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
		}
		return handled;
	}

	protected boolean performButtonActionOnTouchDown(MotionEvent event) {
		if (event.isFromSource(SOURCE_MOUSE) &&
			(event.getButtonState() & MotionEvent.BUTTON_SECONDARY) != 0) {
			showContextMenu(event.getX(), event.getY());
			mPrivateFlags |= PFLAG_CANCEL_NEXT_UP_EVENT;
			return true;
		}
		return false;
	}

	public boolean showContextMenu() {
		return false;
	}

	public boolean showContextMenu(float x, float y) {
		return false;
	}

	public void setOnKeyListener(OnKeyListener l) {
		getListenerInfo().mOnKeyListener = l;
	}

	public void setOnTouchListener(OnTouchListener l) {
		getListenerInfo().mOnTouchListener = l;
	}

	public void setOnGenericMotionListener(OnGenericMotionListener l) {
		getListenerInfo().mOnGenericMotionListener = l;
	}

	public void setOnHoverListener(OnHoverListener l) {
		getListenerInfo().mOnHoverListener = l;
	}

	public void setOnDragListener(OnDragListener l) {
		getListenerInfo().mOnDragListener = l;
	}

	void handleFocusGainInternal(int direction, Rect previouslyFocusedRect) {
		if (DBG) {
			System.out.println(this + " requestFocus()");
		}

		if ((mPrivateFlags & PFLAG_FOCUSED) == 0) {
			mPrivateFlags |= PFLAG_FOCUSED;

			View oldFocus = (mAttachInfo != null) ? getRootView().findFocus() : null;

			if (parent != null) {
				parent.requestChildFocus(this, this);
				updateFocusedInCluster(oldFocus, direction);
			}

			if (mAttachInfo != null) {
				mAttachInfo.mTreeObserver.dispatchOnGlobalFocusChange(oldFocus, this);
			}

			onFocusChanged(true, direction, previouslyFocusedRect);
			refreshDrawableState();
			native_setFocused(widget, true);
			Window window = atlWindow();
			if (window != null) {
				window.atlFocusMoved();
			}
		}
	}

	public boolean requestRectangleOnScreen(Rect rectangle) {
		return requestRectangleOnScreen(rectangle, false);
	}

	public boolean requestRectangleOnScreen(Rect rectangle, boolean immediate) {
		if (this.parent == null) {
			return false;
		}

		View child = this;

		RectF position = (mAttachInfo != null) ? mAttachInfo.mTmpTransformRect : new RectF();
		position.set(rectangle);

		ViewParent parent = this.parent;
		boolean scrolled = false;
		while (parent != null) {
			rectangle.set((int) position.left, (int) position.top,
					(int) position.right, (int) position.bottom);

			scrolled |= parent.requestChildRectangleOnScreen(child, rectangle, immediate);

			if (!(parent instanceof View)) {
				break;
			}

			position.offset(child.mLeft - child.getScrollX(), child.mTop -child.getScrollY());

			child = (View) parent;
			parent = child.getParent();
		}

		return scrolled;
	}

	public void clearFocus() {
		if (DBG) {
			System.out.println(this + " clearFocus()");
		}

		final boolean refocus = targetsBeforeP() || !isInTouchMode();
		clearFocusInternal(null, true, refocus);
	}

	void clearFocusInternal(View focused, boolean propagate, boolean refocus) {
		if ((mPrivateFlags & PFLAG_FOCUSED) != 0) {
			mPrivateFlags &= ~PFLAG_FOCUSED;
			clearParentsWantFocus();

			if (propagate && parent != null) {
				parent.clearChildFocus(this);
			}

			onFocusChanged(false, 0, null);
			refreshDrawableState();
			native_setFocused(widget, false);

			if (propagate && (!refocus || !rootViewRequestFocus())) {
				notifyGlobalFocusCleared(this);
			}
		}
	}

	void notifyGlobalFocusCleared(View oldFocus) {
		if (oldFocus != null && mAttachInfo != null) {
			mAttachInfo.mTreeObserver.dispatchOnGlobalFocusChange(oldFocus, null);
		}
	}

	boolean rootViewRequestFocus() {
		final View root = getRootView();
		return root != null && root.requestFocus();
	}

	void unFocus(View focused) {
		if (DBG) {
			System.out.println(this + " unFocus()");
		}

		clearFocusInternal(focused, false, false);
	}

	public boolean hasFocus() {
		return (mPrivateFlags & PFLAG_FOCUSED) != 0;
	}

	public boolean hasFocusable() {
		return hasFocusable(!sHasFocusableExcludeAutoFocusable, false);
	}

	public boolean hasExplicitFocusable() {
		return hasFocusable(false, true);
	}

	boolean hasFocusable(boolean allowAutoFocus, boolean dispatchExplicit) {
		if (!isFocusableInTouchMode()) {
			for (ViewParent p = parent; p instanceof ViewGroup; p = p.getParent()) {
				final ViewGroup g = (ViewGroup) p;
				if (g.shouldBlockFocusForTouchscreen()) {
					return false;
				}
			}
		}

		if ((mViewFlags & VISIBILITY_MASK) != VISIBLE
				|| (mViewFlags & ENABLED_MASK) != ENABLED) {
			return false;
		}

		if ((allowAutoFocus || getFocusable() != FOCUSABLE_AUTO) && isFocusable()) {
			return true;
		}

		return false;
	}

	protected void onFocusChanged(boolean gainFocus, int direction,
			Rect previouslyFocusedRect) {
		switchDefaultFocusHighlight();

		if (!gainFocus) {
			if (isPressed()) {
				setPressed(false);
			}
			onFocusLost();
		}

		invalidate(true);
		ListenerInfo li = mListenerInfo;
		if (li != null && li.mOnFocusChangeListener != null) {
			li.mOnFocusChangeListener.onFocusChange(this, gainFocus);
		}

		if (mAttachInfo != null) {
			mAttachInfo.mKeyDispatchState.reset(this);
		}
	}

	public CharSequence getContentDescription() {
		return mContentDescription;
	}

	public void setContentDescription(CharSequence contentDescription) {
		if (mContentDescription == null) {
			if (contentDescription == null) {
				return;
			}
		} else if (mContentDescription.equals(contentDescription)) {
			return;
		}
		mContentDescription = contentDescription;
		final boolean nonEmptyDesc = contentDescription != null && contentDescription.length() > 0;
		if (nonEmptyDesc && getImportantForAccessibility() == IMPORTANT_FOR_ACCESSIBILITY_AUTO) {
			setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
		} else {
		}
	}

	public void setAccessibilityTraversalAfter(int afterId) {
		if (mAccessibilityTraversalAfterId == afterId) {
			return;
		}
		mAccessibilityTraversalAfterId = afterId;
	}

	protected void onFocusLost() {
		resetPressedState();
	}

	private void resetPressedState() {
		if ((mViewFlags & ENABLED_MASK) == DISABLED) {
			return;
		}

		if (isPressed()) {
			setPressed(false);

			if (!mHasPerformedLongPress) {
				removeLongPressCallback();
			}
		}
	}

	public boolean isFocused() {
		return (mPrivateFlags & PFLAG_FOCUSED) != 0;
	}

	public View findFocus() {
		return (mPrivateFlags & PFLAG_FOCUSED) != 0 ? this : null;
	}

	// AOSP answers whether a window's scroll-container list holds it; ATL keeps no such list
	public boolean isScrollContainer() {
		return (mPrivateFlags & PFLAG_SCROLL_CONTAINER) != 0;
	}

	public void setScrollContainer(boolean isScrollContainer) {
		if (isScrollContainer) {
			if (mAttachInfo != null && (mPrivateFlags&PFLAG_SCROLL_CONTAINER_ADDED) == 0) {
				mAttachInfo.mScrollContainers.add(this);
				mPrivateFlags |= PFLAG_SCROLL_CONTAINER_ADDED;
			}
			mPrivateFlags |= PFLAG_SCROLL_CONTAINER;
		} else {
			if ((mPrivateFlags&PFLAG_SCROLL_CONTAINER_ADDED) != 0) {
				mAttachInfo.mScrollContainers.remove(this);
			}
			mPrivateFlags &= ~(PFLAG_SCROLL_CONTAINER|PFLAG_SCROLL_CONTAINER_ADDED);
		}
	}

	public int getNextFocusLeftId() {
		return mNextFocusLeftId;
	}

	public void setNextFocusLeftId(int nextFocusLeftId) {
		mNextFocusLeftId = nextFocusLeftId;
	}

	public int getNextFocusRightId() {
		return mNextFocusRightId;
	}

	public void setNextFocusRightId(int nextFocusRightId) {
		mNextFocusRightId = nextFocusRightId;
	}

	public int getNextFocusUpId() {
		return mNextFocusUpId;
	}

	public void setNextFocusUpId(int nextFocusUpId) {
		mNextFocusUpId = nextFocusUpId;
	}

	public int getNextFocusDownId() {
		return mNextFocusDownId;
	}

	public void setNextFocusDownId(int nextFocusDownId) {
		mNextFocusDownId = nextFocusDownId;
	}

	public int getNextFocusForwardId() {
		return mNextFocusForwardId;
	}

	public void setNextFocusForwardId(int nextFocusForwardId) {
		mNextFocusForwardId = nextFocusForwardId;
	}

	public int getNextClusterForwardId() {
		return mNextClusterForwardId;
	}

	public void setNextClusterForwardId(int nextClusterForwardId) {
		mNextClusterForwardId = nextClusterForwardId;
	}

	public boolean isShown() {
		View current = this;

		do {
			if ((current.mViewFlags & VISIBILITY_MASK) != VISIBLE) {
				return false;
			}
			ViewParent parent = current.parent;
			if (parent == null) {
				return false;
			}
			if (!(parent instanceof View)) {
				return true;
			}
			current = (View) parent;
		} while (current != null);

		return false;
	}

	public void setOnApplyWindowInsetsListener(OnApplyWindowInsetsListener listener) {
		getListenerInfo().mOnApplyWindowInsetsListener = listener;
	}

	public void setFitsSystemWindows(boolean fitSystemWindows) {
		setFlags(fitSystemWindows ? FITS_SYSTEM_WINDOWS : 0, FITS_SYSTEM_WINDOWS);
	}

	public boolean getFitsSystemWindows() {
		return (mViewFlags & FITS_SYSTEM_WINDOWS) == FITS_SYSTEM_WINDOWS;
	}

	public int getVisibility() {
		return mViewFlags & VISIBILITY_MASK;
	}

	public void setVisibility(int visibility) {
		setFlags(visibility, VISIBILITY_MASK);
	}

	public boolean isEnabled() {
		return (mViewFlags & ENABLED_MASK) == ENABLED;
	}

	public void setEnabled(boolean enabled) {
		if (enabled == isEnabled()) return;

		setFlags(enabled ? ENABLED : DISABLED, ENABLED_MASK);

		refreshDrawableState();

		invalidate(true);

		if (!enabled) {
			cancelPendingInputEvents();
		}
	}

	public void setFocusable(boolean focusable) {
		setFocusable(focusable ? FOCUSABLE : NOT_FOCUSABLE);
	}

	public void setFocusable(int focusable) {
		if ((focusable & (FOCUSABLE_AUTO | FOCUSABLE)) == 0) {
			setFlags(0, FOCUSABLE_IN_TOUCH_MODE);
		}
		setFlags(focusable, FOCUSABLE_MASK);
	}

	public void setFocusableInTouchMode(boolean focusableInTouchMode) {
		setFlags(focusableInTouchMode ? FOCUSABLE_IN_TOUCH_MODE : 0, FOCUSABLE_IN_TOUCH_MODE);

		if (focusableInTouchMode) {
			setFlags(FOCUSABLE, FOCUSABLE_MASK);
		}
	}

	public void setAutofillHints(String... autofillHints) {
		if (autofillHints == null || autofillHints.length == 0) {
			mAutofillHints = null;
		} else {
			mAutofillHints = autofillHints;
		}
	}

	public void setHapticFeedbackEnabled(boolean hapticFeedbackEnabled) {
		setFlags(hapticFeedbackEnabled ? HAPTIC_FEEDBACK_ENABLED: 0, HAPTIC_FEEDBACK_ENABLED);
	}

	public boolean isHapticFeedbackEnabled() {
		return HAPTIC_FEEDBACK_ENABLED == (mViewFlags & HAPTIC_FEEDBACK_ENABLED);
	}

	public int getRawLayoutDirection() {
		return (mPrivateFlags2 & PFLAG2_LAYOUT_DIRECTION_MASK) >> PFLAG2_LAYOUT_DIRECTION_MASK_SHIFT;
	}

	public void setLayoutDirection(int layoutDirection) {
		if (getRawLayoutDirection() != layoutDirection) {
			mPrivateFlags2 &= ~PFLAG2_LAYOUT_DIRECTION_MASK;
			resetRtlProperties();

			mPrivateFlags2 |=
					((layoutDirection << PFLAG2_LAYOUT_DIRECTION_MASK_SHIFT) & PFLAG2_LAYOUT_DIRECTION_MASK);

			resolveRtlPropertiesIfNeeded();
			requestLayout();
			invalidate(true);
		}
	}

	public int getLayoutDirection() {
		final int targetSdkVersion = getContext().getApplicationInfo().targetSdkVersion;
		if (targetSdkVersion < Build.VERSION_CODES.JELLY_BEAN_MR1) {
			mPrivateFlags2 |= PFLAG2_LAYOUT_DIRECTION_RESOLVED;
			return LAYOUT_DIRECTION_RESOLVED_DEFAULT;
		}
		return ((mPrivateFlags2 & PFLAG2_LAYOUT_DIRECTION_RESOLVED_RTL) ==
				PFLAG2_LAYOUT_DIRECTION_RESOLVED_RTL) ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR;
	}

	public boolean isLayoutRtl() {
		return (getLayoutDirection() == LAYOUT_DIRECTION_RTL);
	}

	public boolean hasTransientState() {
		return (mPrivateFlags2 & PFLAG2_HAS_TRANSIENT_STATE) == PFLAG2_HAS_TRANSIENT_STATE;
	}

	public void setHasTransientState(boolean hasTransientState) {
		final boolean oldHasTransientState = hasTransientState();
		mTransientStateCount = hasTransientState ? mTransientStateCount + 1 :
				mTransientStateCount - 1;
		if (mTransientStateCount < 0) {
			mTransientStateCount = 0;
			Log.e(VIEW_LOG_TAG, "hasTransientState decremented below 0: " +
					"unmatched pair of setHasTransientState calls");
		} else if ((hasTransientState && mTransientStateCount == 1) ||
				(!hasTransientState && mTransientStateCount == 0)) {
			mPrivateFlags2 = (mPrivateFlags2 & ~PFLAG2_HAS_TRANSIENT_STATE) |
					(hasTransientState ? PFLAG2_HAS_TRANSIENT_STATE : 0);
			final boolean newHasTransientState = hasTransientState();
			if (parent instanceof ViewGroup && newHasTransientState != oldHasTransientState) {
				try {
					((ViewGroup) parent).childHasTransientStateChanged(this, newHasTransientState);
				} catch (AbstractMethodError e) {
					Log.e(VIEW_LOG_TAG, parent.getClass().getSimpleName() +
							" does not fully implement ViewParent", e);
				}
			}
		}
	}

	public boolean isAttachedToWindow() {
		return mAttachInfo != null;
	}

	public boolean isLaidOut() {
		return (mPrivateFlags3 & PFLAG3_IS_LAID_OUT) == PFLAG3_IS_LAID_OUT;
	}

	boolean isLayoutValid() {
		return isLaidOut() && ((mPrivateFlags & PFLAG_FORCE_LAYOUT) == 0);
	}

	public void setWillNotDraw(boolean willNotDraw) {
		setFlags(willNotDraw ? WILL_NOT_DRAW : 0, DRAW_MASK);
	}

	public boolean willNotDraw() {
		return (mViewFlags & DRAW_MASK) == WILL_NOT_DRAW;
	}

	public boolean isClickable() {
		return (mViewFlags & CLICKABLE) == CLICKABLE;
	}

	public void setClickable(boolean clickable) {
		setFlags(clickable ? CLICKABLE : 0, CLICKABLE);
	}

	public boolean isLongClickable() {
		return (mViewFlags & LONG_CLICKABLE) == LONG_CLICKABLE;
	}

	public void setLongClickable(boolean longClickable) {
		setFlags(longClickable ? LONG_CLICKABLE : 0, LONG_CLICKABLE);
	}

	public boolean isContextClickable() {
		return (mViewFlags & CONTEXT_CLICKABLE) == CONTEXT_CLICKABLE;
	}

	private void setPressed(boolean pressed, float x, float y) {
		if (pressed) {
			drawableHotspotChanged(x, y);
		}

		setPressed(pressed);
	}

	public void setPressed(boolean pressed) {
		final boolean needsRefresh = pressed != ((mPrivateFlags & PFLAG_PRESSED) == PFLAG_PRESSED);

		if (pressed) {
			mPrivateFlags |= PFLAG_PRESSED;
		} else {
			mPrivateFlags &= ~PFLAG_PRESSED;
		}

		if (needsRefresh) {
			refreshDrawableState();
		}
		dispatchSetPressed(pressed);
	}

	protected void dispatchSetPressed(boolean pressed) {
	}

	public boolean isPressed() {
		return (mPrivateFlags & PFLAG_PRESSED) == PFLAG_PRESSED;
	}

	public void setSaveEnabled(boolean enabled) {
		setFlags(enabled ? 0 : SAVE_DISABLED, SAVE_DISABLED_MASK);
	}

	public void setSaveFromParentEnabled(boolean enabled) {
		setFlags(enabled ? 0 : PARENT_SAVE_DISABLED, PARENT_SAVE_DISABLED_MASK);
	}

	public final boolean isFocusable() {
		return FOCUSABLE == (mViewFlags & FOCUSABLE);
	}

	public int getFocusable() {
		return (mViewFlags & FOCUSABLE_AUTO) > 0 ? FOCUSABLE_AUTO : mViewFlags & FOCUSABLE;
	}

	public final boolean isFocusableInTouchMode() {
		return FOCUSABLE_IN_TOUCH_MODE == (mViewFlags & FOCUSABLE_IN_TOUCH_MODE);
	}

	public void setScreenReaderFocusable(boolean screenReaderFocusable) {
		updatePflags3AndNotifyA11yIfChanged(PFLAG3_SCREEN_READER_FOCUSABLE, screenReaderFocusable);
	}

	private void updatePflags3AndNotifyA11yIfChanged(int mask, boolean newValue) {
		int pflags3 = mPrivateFlags3;
		if (newValue) {
			pflags3 |= mask;
		} else {
			pflags3 &= ~mask;
		}

		if (pflags3 != mPrivateFlags3) {
			mPrivateFlags3 = pflags3;
		}
	}

	public View focusSearch(int direction) {
		if (parent != null) {
			return parent.focusSearch(this, direction);
		} else {
			return null;
		}
	}

	public final boolean isKeyboardNavigationCluster() {
		return (mPrivateFlags3 & PFLAG3_CLUSTER) != 0;
	}

	View findKeyboardNavigationCluster() {
		if (parent instanceof View) {
			View cluster = ((View) parent).findKeyboardNavigationCluster();
			if (cluster != null) {
				return cluster;
			} else if (isKeyboardNavigationCluster()) {
				return this;
			}
		}
		return null;
	}

	public void setKeyboardNavigationCluster(boolean isCluster) {
		if (isCluster) {
			mPrivateFlags3 |= PFLAG3_CLUSTER;
		} else {
			mPrivateFlags3 &= ~PFLAG3_CLUSTER;
		}
	}

	public final void setFocusedInCluster() {
		setFocusedInCluster(findKeyboardNavigationCluster());
	}

	private void setFocusedInCluster(View cluster) {
		if (this instanceof ViewGroup) {
			((ViewGroup) this).mFocusedInCluster = null;
		}
		if (cluster == this) {
			return;
		}
		ViewParent parent = this.parent;
		View child = this;
		while (parent instanceof ViewGroup) {
			((ViewGroup) parent).mFocusedInCluster = child;
			if (parent == cluster) {
				break;
			}
			child = (View) parent;
			parent = parent.getParent();
		}
	}

	private void updateFocusedInCluster(View oldFocus, int direction) {
		if (oldFocus != null) {
			View oldCluster = oldFocus.findKeyboardNavigationCluster();
			View cluster = findKeyboardNavigationCluster();
			if (oldCluster != cluster) {
				oldFocus.setFocusedInCluster(oldCluster);
				if (!(oldFocus.parent instanceof ViewGroup)) {
					return;
				}
				if (direction == FOCUS_FORWARD || direction == FOCUS_BACKWARD) {
					((ViewGroup) oldFocus.parent).clearFocusedInCluster(oldFocus);
				} else if (oldFocus instanceof ViewGroup
						&& ((ViewGroup) oldFocus).getDescendantFocusability()
								== ViewGroup.FOCUS_AFTER_DESCENDANTS
						&& isDescendantOf(oldFocus)) {
					((ViewGroup) oldFocus.parent).clearFocusedInCluster(oldFocus);
				}
			}
		}
	}

	public final boolean isFocusedByDefault() {
		return (mPrivateFlags3 & PFLAG3_FOCUSED_BY_DEFAULT) != 0;
	}

	public void setFocusedByDefault(boolean isFocusedByDefault) {
		if (isFocusedByDefault == ((mPrivateFlags3 & PFLAG3_FOCUSED_BY_DEFAULT) != 0)) {
			return;
		}

		if (isFocusedByDefault) {
			mPrivateFlags3 |= PFLAG3_FOCUSED_BY_DEFAULT;
		} else {
			mPrivateFlags3 &= ~PFLAG3_FOCUSED_BY_DEFAULT;
		}

		if (parent instanceof ViewGroup) {
			if (isFocusedByDefault) {
				((ViewGroup) parent).setDefaultFocus(this);
			} else {
				((ViewGroup) parent).clearDefaultFocus(this);
			}
		}
	}

	boolean hasDefaultFocus() {
		return isFocusedByDefault();
	}

	public final boolean getDefaultFocusHighlightEnabled() {
		return mDefaultFocusHighlightEnabled;
	}

	View findUserSetNextFocus(View root, int direction) {
		switch (direction) {
			case FOCUS_LEFT:
				if (mNextFocusLeftId == View.NO_ID) return null;
				return findViewInsideOutShouldExist(root, mNextFocusLeftId);
			case FOCUS_RIGHT:
				if (mNextFocusRightId == View.NO_ID) return null;
				return findViewInsideOutShouldExist(root, mNextFocusRightId);
			case FOCUS_UP:
				if (mNextFocusUpId == View.NO_ID) return null;
				return findViewInsideOutShouldExist(root, mNextFocusUpId);
			case FOCUS_DOWN:
				if (mNextFocusDownId == View.NO_ID) return null;
				return findViewInsideOutShouldExist(root, mNextFocusDownId);
			case FOCUS_FORWARD:
				if (mNextFocusForwardId == View.NO_ID) return null;
				return findViewInsideOutShouldExist(root, mNextFocusForwardId);
			case FOCUS_BACKWARD: {
				if (this.id == View.NO_ID) return null;
				final int id = this.id;
				return root.findViewByPredicateInsideOut(this, new Predicate<View>() {
					@Override
					public boolean test(View t) {
						return t.mNextFocusForwardId == id;
					}
				});
			}
		}
		return null;
	}

	View findUserSetNextKeyboardNavigationCluster(View root, int direction) {
		switch (direction) {
			case FOCUS_FORWARD:
				if (mNextClusterForwardId == View.NO_ID) return null;
				return findViewInsideOutShouldExist(root, mNextClusterForwardId);
			case FOCUS_BACKWARD: {
				if (this.id == View.NO_ID) return null;
				final int id = this.id;
				return root.findViewByPredicateInsideOut(this,
						(Predicate<View>) t -> t.mNextClusterForwardId == id);
			}
		}
		return null;
	}

	private View findViewInsideOutShouldExist(View root, int id) {
		if (mMatchIdPredicate == null) {
			mMatchIdPredicate = new MatchIdPredicate();
		}
		mMatchIdPredicate.mId = id;
		View result = root.findViewByPredicateInsideOut(this, mMatchIdPredicate);
		if (result == null) {
			Log.w(VIEW_LOG_TAG, "couldn't find view with id " + id);
		}
		return result;
	}

	public ArrayList<View> getFocusables(int direction) {
		ArrayList<View> result = new ArrayList<View>(24);
		addFocusables(result, direction);
		return result;
	}

	public void addFocusables(ArrayList<View> views, int direction) {
		addFocusables(views, direction, isInTouchMode() ? FOCUSABLES_TOUCH_MODE : FOCUSABLES_ALL);
	}

	public void addFocusables(ArrayList<View> views, int direction,
			int focusableMode) {
		if (views == null) {
			return;
		}
		if (!canTakeFocus()) {
			return;
		}
		if ((focusableMode & FOCUSABLES_TOUCH_MODE) == FOCUSABLES_TOUCH_MODE
				&& !isFocusableInTouchMode()) {
			return;
		}
		views.add(this);
	}

	public void addKeyboardNavigationClusters(
			Collection<View> views,
			int direction) {
		if (!isKeyboardNavigationCluster()) {
			return;
		}
		if (!hasFocusable()) {
			return;
		}
		views.add(this);
	}

	public ArrayList<View> getTouchables() {
		ArrayList<View> result = new ArrayList<View>();
		addTouchables(result);
		return result;
	}

	public void addTouchables(ArrayList<View> views) {
		final int viewFlags = mViewFlags;

		if (((viewFlags & CLICKABLE) == CLICKABLE || (viewFlags & LONG_CLICKABLE) == LONG_CLICKABLE
				|| (viewFlags & CONTEXT_CLICKABLE) == CONTEXT_CLICKABLE)
				&& (viewFlags & ENABLED_MASK) == ENABLED) {
			views.add(this);
		}
	}

	public final boolean requestFocus() {
		return requestFocus(View.FOCUS_DOWN);
	}

	public boolean restoreDefaultFocus() {
		return requestFocus(View.FOCUS_DOWN);
	}

	public final boolean requestFocus(int direction) {
		return requestFocus(direction, null);
	}

	public boolean requestFocus(int direction, Rect previouslyFocusedRect) {
		return requestFocusNoSearch(direction, previouslyFocusedRect);
	}

	private boolean requestFocusNoSearch(int direction, Rect previouslyFocusedRect) {
		if (!canTakeFocus()) {
			return false;
		}

		if (isInTouchMode() &&
			(FOCUSABLE_IN_TOUCH_MODE != (mViewFlags & FOCUSABLE_IN_TOUCH_MODE))) {
			   return false;
		}

		if (hasAncestorThatBlocksDescendantFocus()) {
			return false;
		}

		if (!isLayoutValid()) {
			mPrivateFlags |= PFLAG_WANTS_FOCUS;
		} else {
			clearParentsWantFocus();
		}

		handleFocusGainInternal(direction, previouslyFocusedRect);
		return true;
	}

	void clearParentsWantFocus() {
		if (parent instanceof View) {
			((View) parent).mPrivateFlags &= ~PFLAG_WANTS_FOCUS;
			((View) parent).clearParentsWantFocus();
		}
	}

	private boolean hasAncestorThatBlocksDescendantFocus() {
		final boolean focusableInTouchMode = isFocusableInTouchMode();
		ViewParent ancestor = parent;
		while (ancestor instanceof ViewGroup) {
			final ViewGroup vgAncestor = (ViewGroup) ancestor;
			if (vgAncestor.getDescendantFocusability() == ViewGroup.FOCUS_BLOCK_DESCENDANTS
					|| (!focusableInTouchMode && vgAncestor.shouldBlockFocusForTouchscreen())) {
				return true;
			} else {
				ancestor = vgAncestor.getParent();
			}
		}
		return false;
	}

	public boolean dispatchKeyEventPreIme(KeyEvent event) {
		return onKeyPreIme(event.getKeyCode(), event);
	}

	public boolean dispatchKeyEvent(KeyEvent event) {
		ListenerInfo li = mListenerInfo;
		if (li != null && li.mOnKeyListener != null && (mViewFlags & ENABLED_MASK) == ENABLED
				&& li.mOnKeyListener.onKey(this, event.getKeyCode(), event)) {
			return true;
		}

		if (event.dispatch(this, mAttachInfo != null
				? mAttachInfo.mKeyDispatchState : null, this)) {
			return true;
		}

		return false;
	}

	public boolean dispatchTouchEvent(MotionEvent event) {
		boolean result = false;

		final int actionMasked = event.getActionMasked();
		if (actionMasked == MotionEvent.ACTION_DOWN) {
			stopNestedScroll();
		}

		if (onFilterTouchEventForSecurity(event)) {
			ListenerInfo li = mListenerInfo;
			if (li != null && li.mOnTouchListener != null
					&& (mViewFlags & ENABLED_MASK) == ENABLED
					&& li.mOnTouchListener.onTouch(this, event)) {
				result = true;
			}

			if (!result && onTouchEvent(event)) {
				result = true;
			}
		}

		if (actionMasked == MotionEvent.ACTION_UP ||
				actionMasked == MotionEvent.ACTION_CANCEL ||
				(actionMasked == MotionEvent.ACTION_DOWN && !result)) {
			stopNestedScroll();
		}

		return result;
	}

	protected boolean canReceivePointerEvents() {
		return (mViewFlags & VISIBILITY_MASK) == VISIBLE || getAnimation() != null;
	}

	public boolean onFilterTouchEventForSecurity(MotionEvent event) {
		if ((mViewFlags & FILTER_TOUCHES_WHEN_OBSCURED) != 0
				&& (event.getFlags() & MotionEvent.FLAG_WINDOW_IS_OBSCURED) != 0) {
			return false;
		}
		return true;
	}

	public boolean dispatchGenericMotionEvent(MotionEvent event) {
		final int source = event.getSource();
		if ((source & InputDevice.SOURCE_CLASS_POINTER) != 0) {
			final int action = event.getAction();
			if (action == MotionEvent.ACTION_HOVER_ENTER
					|| action == MotionEvent.ACTION_HOVER_MOVE
					|| action == MotionEvent.ACTION_HOVER_EXIT) {
				if (dispatchHoverEvent(event)) {
					return true;
				}
			} else if (dispatchGenericPointerEvent(event)) {
				return true;
			}
		} else if (dispatchGenericFocusedEvent(event)) {
			return true;
		}

		if (dispatchGenericMotionEventInternal(event)) {
			return true;
		}

		return false;
	}

	private boolean dispatchGenericMotionEventInternal(MotionEvent event) {
		ListenerInfo li = mListenerInfo;
		if (li != null && li.mOnGenericMotionListener != null
				&& (mViewFlags & ENABLED_MASK) == ENABLED
				&& li.mOnGenericMotionListener.onGenericMotion(this, event)) {
			return true;
		}

		if (onGenericMotionEvent(event)) {
			return true;
		}

		return false;
	}

	protected boolean dispatchHoverEvent(MotionEvent event) {
		ListenerInfo li = mListenerInfo;

		if (li != null && li.mOnHoverListener != null
				&& (mViewFlags & ENABLED_MASK) == ENABLED
				&& li.mOnHoverListener.onHover(this, event)) {
			return true;
		}

		return onHoverEvent(event);
	}

	protected boolean hasHoveredChild() {
		return false;
	}

	protected boolean dispatchGenericPointerEvent(MotionEvent event) {
		return false;
	}

	protected boolean dispatchGenericFocusedEvent(MotionEvent event) {
		return false;
	}

	public void onWindowFocusChanged(boolean hasWindowFocus) {
		if (!hasWindowFocus) {
			if (isPressed()) {
				setPressed(false);
			}
			mPrivateFlags3 &= ~PFLAG3_FINGER_DOWN;
			removeLongPressCallback();
			removeTapCallback();
			onFocusLost();
		}

		refreshDrawableState();
	}

	protected void dispatchVisibilityChanged(View changedView,
			int visibility) {
		onVisibilityChanged(changedView, visibility);
	}

	protected void onVisibilityChanged(View changedView, int visibility) {
	}

	public void dispatchWindowVisibilityChanged(int visibility) {
		if (mAttachInfo != null && mAttachInfo.mRootView == this) {
			mAttachInfo.mWindowVisibility = visibility;
		}
		onWindowVisibilityChanged(visibility);
	}

	protected void onWindowVisibilityChanged(int visibility) {
		if (visibility == VISIBLE) {
			initialAwakenScrollBars();
		}
	}

	boolean dispatchVisibilityAggregated(boolean isVisible) {
		final boolean thisVisible = getVisibility() == VISIBLE;

		if (thisVisible || !isVisible) {
			onVisibilityAggregated(isVisible);
		}
		return thisVisible && isVisible;
	}

	public void dispatchConfigurationChanged(Configuration newConfig) {
		onConfigurationChanged(newConfig);
	}

	protected void onConfigurationChanged(Configuration newConfig) {
	}

	public final Context getContext() {
		return mContext;
	}

	public boolean onKeyPreIme(int keyCode, KeyEvent event) {
		return false;
	}

	public boolean onKeyDown(int keyCode, KeyEvent event) {
		if (KeyEvent.isConfirmKey(keyCode)) {
			if ((mViewFlags & ENABLED_MASK) == DISABLED) {
				return true;
			}

			if (event.getRepeatCount() == 0) {
				final boolean clickable = (mViewFlags & CLICKABLE) == CLICKABLE
						|| (mViewFlags & LONG_CLICKABLE) == LONG_CLICKABLE;
				if (clickable || (mViewFlags & TOOLTIP) == TOOLTIP) {
					final float x = getWidth() / 2f;
					final float y = getHeight() / 2f;
					if (clickable) {
						setPressed(true, x, y);
					}
					checkForLongClick(
							ViewConfiguration.getLongPressTimeout(),
							x,
							y);
					return true;
				}
			}
		}

		return false;
	}

	public boolean onKeyLongPress(int keyCode, KeyEvent event) {
		return false;
	}

	public boolean onKeyUp(int keyCode, KeyEvent event) {
		if (KeyEvent.isConfirmKey(keyCode)) {
			if ((mViewFlags & ENABLED_MASK) == DISABLED) {
				return true;
			}
			if ((mViewFlags & CLICKABLE) == CLICKABLE && isPressed()) {
				setPressed(false);

				if (!mHasPerformedLongPress) {
					removeLongPressCallback();
					if (!event.isCanceled()) {
						return performClickInternal();
					}
				}
			}
		}
		return false;
	}

	public boolean onKeyMultiple(int keyCode, int repeatCount, KeyEvent event) {
		return false;
	}

	public boolean onCheckIsTextEditor() {
		return false;
	}

	public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
		return null;
	}

	protected void onCreateContextMenu(ContextMenu menu) {
	}

	public boolean onGenericMotionEvent(MotionEvent event) {
		return false;
	}

	public boolean onHoverEvent(MotionEvent event) {
		final int action = event.getActionMasked();

		if (isHoverable() || isHovered()) {
			switch (action) {
				case MotionEvent.ACTION_HOVER_ENTER:
					setHovered(true);
					break;
				case MotionEvent.ACTION_HOVER_EXIT:
					setHovered(false);
					break;
			}

			dispatchGenericMotionEventInternal(event);

			return true;
		}

		return false;
	}

	private boolean isHoverable() {
		final int viewFlags = mViewFlags;
		if ((viewFlags & ENABLED_MASK) == DISABLED) {
			return false;
		}

		return (viewFlags & CLICKABLE) == CLICKABLE
				|| (viewFlags & LONG_CLICKABLE) == LONG_CLICKABLE
				|| (viewFlags & CONTEXT_CLICKABLE) == CONTEXT_CLICKABLE;
	}

	public boolean isHovered() {
		return (mPrivateFlags & PFLAG_HOVERED) != 0;
	}

	public void setHovered(boolean hovered) {
		if (hovered) {
			if ((mPrivateFlags & PFLAG_HOVERED) == 0) {
				mPrivateFlags |= PFLAG_HOVERED;
				refreshDrawableState();
				onHoverChanged(true);
			}
		} else {
			if ((mPrivateFlags & PFLAG_HOVERED) != 0) {
				mPrivateFlags &= ~PFLAG_HOVERED;
				refreshDrawableState();
				onHoverChanged(false);
			}
		}
	}

	public void onHoverChanged(boolean hovered) {
	}

	public boolean onTouchEvent(MotionEvent event) {
		final float x = event.getX();
		final float y = event.getY();
		final int viewFlags = mViewFlags;
		final int action = event.getAction();

		final boolean clickable = ((viewFlags & CLICKABLE) == CLICKABLE
				|| (viewFlags & LONG_CLICKABLE) == LONG_CLICKABLE)
				|| (viewFlags & CONTEXT_CLICKABLE) == CONTEXT_CLICKABLE;

		if ((viewFlags & ENABLED_MASK) == DISABLED) {
			if (action == MotionEvent.ACTION_UP && (mPrivateFlags & PFLAG_PRESSED) != 0) {
				setPressed(false);
			}
			mPrivateFlags3 &= ~PFLAG3_FINGER_DOWN;

			return clickable;
		}

		if (clickable || (viewFlags & TOOLTIP) == TOOLTIP) {
			switch (action) {
				case MotionEvent.ACTION_UP:
					mPrivateFlags3 &= ~PFLAG3_FINGER_DOWN;
					if (!clickable) {
						removeTapCallback();
						removeLongPressCallback();
						mInContextButtonPress = false;
						mHasPerformedLongPress = false;
						mIgnoreNextUpEvent = false;
						break;
					}
					boolean prepressed = (mPrivateFlags & PFLAG_PREPRESSED) != 0;
					if ((mPrivateFlags & PFLAG_PRESSED) != 0 || prepressed) {
						boolean focusTaken = false;
						if (isFocusable() && isFocusableInTouchMode() && !isFocused()) {
							focusTaken = requestFocus();
						}

						if (prepressed) {
							setPressed(true, x, y);
						}

						if (!mHasPerformedLongPress && !mIgnoreNextUpEvent) {
							removeLongPressCallback();

							if (!focusTaken) {
								if (mPerformClick == null) {
									mPerformClick = new PerformClick();
								}
								if (!post(mPerformClick)) {
									performClickInternal();
								}
							}
						}

						if (mUnsetPressedState == null) {
							mUnsetPressedState = new UnsetPressedState();
						}

						if (prepressed) {
							postDelayed(mUnsetPressedState,
									ViewConfiguration.getPressedStateDuration());
						} else if (!post(mUnsetPressedState)) {
							mUnsetPressedState.run();
						}

						removeTapCallback();
					}
					mIgnoreNextUpEvent = false;
					break;

				case MotionEvent.ACTION_DOWN:
					if (event.getSource() == InputDevice.SOURCE_TOUCHSCREEN) {
						mPrivateFlags3 |= PFLAG3_FINGER_DOWN;
					}
					mHasPerformedLongPress = false;

					if (!clickable) {
						checkForLongClick(
								ViewConfiguration.getLongPressTimeout(),
								x,
								y);
						break;
					}

					if (performButtonActionOnTouchDown(event)) {
						break;
					}

					boolean isInScrollingContainer = isInScrollingContainer();

					if (isInScrollingContainer) {
						mPrivateFlags |= PFLAG_PREPRESSED;
						if (mPendingCheckForTap == null) {
							mPendingCheckForTap = new CheckForTap();
						}
						mPendingCheckForTap.x = event.getX();
						mPendingCheckForTap.y = event.getY();
						postDelayed(mPendingCheckForTap, ViewConfiguration.getTapTimeout());
					} else {
						setPressed(true, x, y);
						checkForLongClick(
								ViewConfiguration.getLongPressTimeout(),
								x,
								y);
					}
					break;

				case MotionEvent.ACTION_CANCEL:
					if (clickable) {
						setPressed(false);
					}
					removeTapCallback();
					removeLongPressCallback();
					mInContextButtonPress = false;
					mHasPerformedLongPress = false;
					mIgnoreNextUpEvent = false;
					mPrivateFlags3 &= ~PFLAG3_FINGER_DOWN;
					break;

				case MotionEvent.ACTION_MOVE:
					if (clickable) {
						drawableHotspotChanged(x, y);
					}

					final boolean ambiguousGesture = false;
					int touchSlop = mTouchSlop;
					if (ambiguousGesture && hasPendingLongPressCallback()) {
						final float ambiguousMultiplier =
								ViewConfiguration.getAmbiguousGestureMultiplier();
						if (!pointInView(x, y, touchSlop)) {
							removeLongPressCallback();
							long delay = (long) (ViewConfiguration.getLongPressTimeout()
									* ambiguousMultiplier);

							delay -= event.getEventTime() - event.getDownTime();
							checkForLongClick(
									delay,
									x,
									y);
						}
						touchSlop *= ambiguousMultiplier;
					}

					if (!pointInView(x, y, touchSlop)) {
						removeTapCallback();
						removeLongPressCallback();
						if ((mPrivateFlags & PFLAG_PRESSED) != 0) {
							setPressed(false);
						}
						mPrivateFlags3 &= ~PFLAG3_FINGER_DOWN;
					}

					final boolean deepPress = false;
					if (deepPress && hasPendingLongPressCallback()) {
						removeLongPressCallback();
						checkForLongClick(
								0 ,
								x,
								y);
					}

					break;
			}

			return true;
		}

		return false;
	}

	public boolean isInScrollingContainer() {
		ViewParent p = getParent();
		while (p != null && p instanceof ViewGroup) {
			if (((ViewGroup) p).shouldDelayChildPressedState()) {
				return true;
			}
			p = p.getParent();
		}
		return false;
	}

	private void removeLongPressCallback() {
		if (mPendingCheckForLongPress != null) {
			removeCallbacks(mPendingCheckForLongPress);
		}
	}

	private boolean hasPendingLongPressCallback() {
		if (mPendingCheckForLongPress == null) {
			return false;
		}
		final AttachInfo attachInfo = mAttachInfo;
		if (attachInfo == null) {
			return false;
		}
		return attachInfo.mHandler.hasCallbacks(mPendingCheckForLongPress);
	}

	private void removePerformClickCallback() {
		if (mPerformClick != null) {
			removeCallbacks(mPerformClick);
		}
	}

	private void removeUnsetPressCallback() {
		if ((mPrivateFlags & PFLAG_PRESSED) != 0 && mUnsetPressedState != null) {
			setPressed(false);
			removeCallbacks(mUnsetPressedState);
		}
	}

	private void removeTapCallback() {
		if (mPendingCheckForTap != null) {
			mPrivateFlags &= ~PFLAG_PREPRESSED;
			removeCallbacks(mPendingCheckForTap);
		}
	}

	public void cancelLongPress() {
		removeLongPressCallback();

		removeTapCallback();
	}

	public void setTouchDelegate(TouchDelegate delegate) {
		mTouchDelegate = delegate;
	}

	public TouchDelegate getTouchDelegate() {
		return mTouchDelegate;
	}

	private boolean hasSize() {
		return (mBottom > mTop) && (mRight > mLeft);
	}

	private boolean canTakeFocus() {
		return ((mViewFlags & VISIBILITY_MASK) == VISIBLE)
				&& ((mViewFlags & FOCUSABLE) == FOCUSABLE)
				&& ((mViewFlags & ENABLED_MASK) == ENABLED)
				&& (targetsBeforeP() || !isLayoutValid() || hasSize());
	}

	void setFlags(int flags, int mask) {
		int old = mViewFlags;
		mViewFlags = (mViewFlags & ~mask) | (flags & mask);

		int changed = mViewFlags ^ old;
		if (changed == 0) {
			return;
		}
		int privateFlags = mPrivateFlags;
		boolean shouldNotifyFocusableAvailable = false;

		int focusableChangedByAuto = 0;
		if (((mViewFlags & FOCUSABLE_AUTO) != 0)
				&& (changed & (FOCUSABLE_MASK | CLICKABLE)) != 0) {
			final int newFocus;
			if ((mViewFlags & CLICKABLE) != 0) {
				newFocus = FOCUSABLE;
			} else {
				newFocus = NOT_FOCUSABLE;
			}
			mViewFlags = (mViewFlags & ~FOCUSABLE) | newFocus;
			focusableChangedByAuto = (old & FOCUSABLE) ^ (newFocus & FOCUSABLE);
			changed = (changed & ~FOCUSABLE) | focusableChangedByAuto;
		}

		if (((changed & FOCUSABLE) != 0) && ((privateFlags & PFLAG_HAS_BOUNDS) != 0)) {
			if (((old & FOCUSABLE) == FOCUSABLE)
					&& ((privateFlags & PFLAG_FOCUSED) != 0)) {
				clearFocus();
				if (this.parent instanceof ViewGroup) {
					((ViewGroup) this.parent).clearFocusedInCluster();
				}
			} else if (((old & FOCUSABLE) == NOT_FOCUSABLE)
					&& ((privateFlags & PFLAG_FOCUSED) == 0)) {
				if (this.parent != null) {
					shouldNotifyFocusableAvailable = canTakeFocus();
				}
			}
		}

		final int newVisibility = flags & VISIBILITY_MASK;
		if (newVisibility == VISIBLE) {
			if ((changed & VISIBILITY_MASK) != 0) {
				mPrivateFlags |= PFLAG_DRAWN;
				invalidate(true);

				shouldNotifyFocusableAvailable = hasSize();
			}
		}

		if ((changed & ENABLED_MASK) != 0) {
			if ((mViewFlags & ENABLED_MASK) == ENABLED) {
				shouldNotifyFocusableAvailable = canTakeFocus();
			} else {
				if (isFocused()) clearFocus();
			}
		}

		if (shouldNotifyFocusableAvailable && this.parent != null) {
			this.parent.focusableViewAvailable(this);
		}

		if ((changed & GONE) != 0) {
			requestLayout();

			if (((mViewFlags & VISIBILITY_MASK) == GONE)) {
				if (hasFocus()) {
					clearFocus();
					if (this.parent instanceof ViewGroup) {
						((ViewGroup) this.parent).clearFocusedInCluster();
					}
				}
				destroyDrawingCache();
				if (this.parent instanceof View) {
					((View) this.parent).invalidate(true);
				}

				mPrivateFlags |= PFLAG_DRAWN;
			}
			if (mAttachInfo != null) {
				mAttachInfo.mViewVisibilityChanged = true;
			}
		}

		if ((changed & INVISIBLE) != 0) {
			mPrivateFlags |= PFLAG_DRAWN;

			if (((mViewFlags & VISIBILITY_MASK) == INVISIBLE)) {
				if (getRootView() != this) {
					if (hasFocus()) {
						clearFocus();
						if (this.parent instanceof ViewGroup) {
							((ViewGroup) this.parent).clearFocusedInCluster();
						}
					}
				}
			}
			if (mAttachInfo != null) {
				mAttachInfo.mViewVisibilityChanged = true;
			}
		}

		if ((changed & VISIBILITY_MASK) != 0) {
			if (this.parent instanceof ViewGroup) {
				ViewGroup parent = (ViewGroup) this.parent;
				parent.onChildVisibilityChanged(this, (changed & VISIBILITY_MASK),
						newVisibility);
				parent.invalidate(true);
			}

			if (mAttachInfo != null) {
				dispatchVisibilityChanged(this, newVisibility);

				if (this.parent != null && getWindowVisibility() == VISIBLE &&
						((!(this.parent instanceof ViewGroup)) || ((ViewGroup) this.parent).isShown())) {
					dispatchVisibilityAggregated(newVisibility == VISIBLE);
				}
			}
		}

		if ((changed & WILL_NOT_CACHE_DRAWING) != 0) {
			destroyDrawingCache();
		}

		if ((changed & DRAWING_CACHE_ENABLED) != 0) {
			destroyDrawingCache();
			mPrivateFlags &= ~PFLAG_DRAWING_CACHE_VALID;
			invalidateParentCaches();
		}

		if ((changed & DRAWING_CACHE_QUALITY_MASK) != 0) {
			destroyDrawingCache();
			mPrivateFlags &= ~PFLAG_DRAWING_CACHE_VALID;
		}

		if ((changed & DRAW_MASK) != 0) {
			if ((mViewFlags & WILL_NOT_DRAW) != 0) {
				if (mBackground != null
						|| mDefaultFocusHighlight != null
						|| (mForegroundInfo != null && mForegroundInfo.mDrawable != null)) {
					mPrivateFlags &= ~PFLAG_SKIP_DRAW;
				} else {
					mPrivateFlags |= PFLAG_SKIP_DRAW;
				}
			} else {
				mPrivateFlags &= ~PFLAG_SKIP_DRAW;
			}
			requestLayout();
			invalidate(true);
		}

		if ((changed & KEEP_SCREEN_ON) != 0 && mAttachInfo != null && mAttachInfo.mWindow != null) {
			mAttachInfo.mWindow.viewKeepsScreenOn((mViewFlags & KEEP_SCREEN_ON) != 0);
		}

		if ((changed & (VISIBILITY_MASK | ENABLED_MASK)) != 0) {
			visibilityChanged();
		}
	}

	public void bringToFront() {
		if (parent instanceof ViewGroup) {
			((ViewGroup) parent).bringChildToFront(this);
		}
	}

	protected void onScrollChanged(int l, int t, int oldl, int oldt) {
		mBackgroundSizeChanged = true;
		mDefaultFocusHighlightSizeChanged = true;
		if (mForegroundInfo != null) {
			mForegroundInfo.mBoundsChanged = true;
		}

		if (mListenerInfo != null && mListenerInfo.mOnScrollChangeListener != null) {
			mListenerInfo.mOnScrollChangeListener.onScrollChange(this, l, t, oldl, oldt);
		}
	}

	public interface OnScrollChangeListener {
		void onScrollChange(View v, int scrollX, int scrollY, int oldScrollX, int oldScrollY);
	}

	public interface OnLayoutChangeListener {
		void onLayoutChange(View v, int left, int top, int right, int bottom,
			int oldLeft, int oldTop, int oldRight, int oldBottom);
	}

	protected void onSizeChanged(int w, int h, int oldw, int oldh) {
	}

	protected void dispatchDraw(Canvas canvas) {
		if (!(canvas instanceof ATLCanvas)) {
			drawChildren(canvas);
		} else if (canvas.atlHandle() != 0) {
			native_drawChildren(widget, canvas.atlHandle());
		}
	}

	// a ViewGroup's: Java draws the children into a canvas no toolkit backs
	void drawChildren(Canvas canvas) {}

	public final ViewParent getParent() {
		return parent;
	}

	public void setScrollX(int value) {
		scrollTo(value, mScrollY);
	}

	public void setScrollY(int value) {
		scrollTo(mScrollX, value);
	}

	public final int getScrollX() {
		return mScrollX;
	}

	public final int getScrollY() {
		return mScrollY;
	}

	public final int getWidth() {
		return mRight - mLeft;
	}

	public final int getHeight() {
		return mBottom - mTop;
	}

	public void getDrawingRect(Rect outRect) {
		outRect.left = mScrollX;
		outRect.top = mScrollY;
		outRect.right = mScrollX + (mRight - mLeft);
		outRect.bottom = mScrollY + (mBottom - mTop);
	}

	public final int getMeasuredWidth() {
		return mMeasuredWidth & MEASURED_SIZE_MASK;
	}

	public final int getMeasuredWidthAndState() {
		return mMeasuredWidth;
	}

	public final int getMeasuredHeight() {
		return mMeasuredHeight & MEASURED_SIZE_MASK;
	}

	public final int getMeasuredState() {
		return (mMeasuredWidth&MEASURED_STATE_MASK)
				| ((mMeasuredHeight>>MEASURED_HEIGHT_STATE_SHIFT)
						& (MEASURED_STATE_MASK>>MEASURED_HEIGHT_STATE_SHIFT));
	}

	public void forceHasOverlappingRendering(boolean hasOverlappingRendering) {
		mPrivateFlags3 |= PFLAG3_HAS_OVERLAPPING_RENDERING_FORCED;
		if (hasOverlappingRendering) {
			mPrivateFlags3 |= PFLAG3_OVERLAPPING_RENDERING_FORCED_VALUE;
		} else {
			mPrivateFlags3 &= ~PFLAG3_OVERLAPPING_RENDERING_FORCED_VALUE;
		}
	}

	public boolean hasOverlappingRendering() {
		return true;
	}

	public final int getTop() {
		return mTop;
	}

	public final void setTop(int top) {
		if (top != mTop) {
			final boolean matrixIsIdentity = hasIdentityMatrix();
			if (matrixIsIdentity) {
				if (mAttachInfo != null) {
					int minTop;
					int yLoc;
					if (top < mTop) {
						minTop = top;
						yLoc = top - mTop;
					} else {
						minTop = mTop;
						yLoc = 0;
					}
					invalidate(0, yLoc, mRight - mLeft, mBottom - minTop);
				}
			} else {
				invalidate(true);
			}

			int width = mRight - mLeft;
			int oldHeight = mBottom - mTop;

			mTop = top;

			sizeChange(width, mBottom - mTop, width, oldHeight);

			if (!matrixIsIdentity) {
				mPrivateFlags |= PFLAG_DRAWN;
				invalidate(true);
			}
			mBackgroundSizeChanged = true;
			mDefaultFocusHighlightSizeChanged = true;
			if (mForegroundInfo != null) {
				mForegroundInfo.mBoundsChanged = true;
			}
			invalidateParentIfNeeded();
			if ((mPrivateFlags2 & PFLAG2_VIEW_QUICK_REJECTED) == PFLAG2_VIEW_QUICK_REJECTED) {
				invalidateParentIfNeeded();
			}
		}
	}

	public final int getBottom() {
		return mBottom;
	}

	public boolean isDirty() {
		return (mPrivateFlags & PFLAG_DIRTY_MASK) != 0;
	}

	public final void setBottom(int bottom) {
		if (bottom != mBottom) {
			final boolean matrixIsIdentity = hasIdentityMatrix();
			if (matrixIsIdentity) {
				if (mAttachInfo != null) {
					int maxBottom;
					if (bottom < mBottom) {
						maxBottom = mBottom;
					} else {
						maxBottom = bottom;
					}
					invalidate(0, 0, mRight - mLeft, maxBottom - mTop);
				}
			} else {
				invalidate(true);
			}

			int width = mRight - mLeft;
			int oldHeight = mBottom - mTop;

			mBottom = bottom;

			sizeChange(width, mBottom - mTop, width, oldHeight);

			if (!matrixIsIdentity) {
				mPrivateFlags |= PFLAG_DRAWN;
				invalidate(true);
			}
			mBackgroundSizeChanged = true;
			mDefaultFocusHighlightSizeChanged = true;
			if (mForegroundInfo != null) {
				mForegroundInfo.mBoundsChanged = true;
			}
			invalidateParentIfNeeded();
			if ((mPrivateFlags2 & PFLAG2_VIEW_QUICK_REJECTED) == PFLAG2_VIEW_QUICK_REJECTED) {
				invalidateParentIfNeeded();
			}
		}
	}

	public final int getLeft() {
		return mLeft;
	}

	public final void setLeft(int left) {
		if (left != mLeft) {
			final boolean matrixIsIdentity = hasIdentityMatrix();
			if (matrixIsIdentity) {
				if (mAttachInfo != null) {
					int minLeft;
					int xLoc;
					if (left < mLeft) {
						minLeft = left;
						xLoc = left - mLeft;
					} else {
						minLeft = mLeft;
						xLoc = 0;
					}
					invalidate(xLoc, 0, mRight - minLeft, mBottom - mTop);
				}
			} else {
				invalidate(true);
			}

			int oldWidth = mRight - mLeft;
			int height = mBottom - mTop;

			mLeft = left;

			sizeChange(mRight - mLeft, height, oldWidth, height);

			if (!matrixIsIdentity) {
				mPrivateFlags |= PFLAG_DRAWN;
				invalidate(true);
			}
			mBackgroundSizeChanged = true;
			mDefaultFocusHighlightSizeChanged = true;
			if (mForegroundInfo != null) {
				mForegroundInfo.mBoundsChanged = true;
			}
			invalidateParentIfNeeded();
			if ((mPrivateFlags2 & PFLAG2_VIEW_QUICK_REJECTED) == PFLAG2_VIEW_QUICK_REJECTED) {
				invalidateParentIfNeeded();
			}
		}
	}

	public final int getRight() {
		return mRight;
	}

	public final void setRight(int right) {
		if (right != mRight) {
			final boolean matrixIsIdentity = hasIdentityMatrix();
			if (matrixIsIdentity) {
				if (mAttachInfo != null) {
					int maxRight;
					if (right < mRight) {
						maxRight = mRight;
					} else {
						maxRight = right;
					}
					invalidate(0, 0, maxRight - mLeft, mBottom - mTop);
				}
			} else {
				invalidate(true);
			}

			int oldWidth = mRight - mLeft;
			int height = mBottom - mTop;

			mRight = right;

			sizeChange(mRight - mLeft, height, oldWidth, height);

			if (!matrixIsIdentity) {
				mPrivateFlags |= PFLAG_DRAWN;
				invalidate(true);
			}
			mBackgroundSizeChanged = true;
			mDefaultFocusHighlightSizeChanged = true;
			if (mForegroundInfo != null) {
				mForegroundInfo.mBoundsChanged = true;
			}
			invalidateParentIfNeeded();
			if ((mPrivateFlags2 & PFLAG2_VIEW_QUICK_REJECTED) == PFLAG2_VIEW_QUICK_REJECTED) {
				invalidateParentIfNeeded();
			}
		}
	}

	private static final int PROVIDER_BACKGROUND = 0;

	public void getHitRect(Rect outRect) {
		if (hasIdentityMatrix() || mAttachInfo == null) {
			outRect.set(mLeft, mTop, mRight, mBottom);
		} else {
			final RectF tmpRect = mAttachInfo.mTmpTransformRect;
			tmpRect.set(0, 0, getWidth(), getHeight());
			getMatrix().mapRect(tmpRect);
			outRect.set((int) tmpRect.left + mLeft, (int) tmpRect.top + mTop,
					(int) tmpRect.right + mLeft, (int) tmpRect.bottom + mTop);
		}
	}

	 final boolean pointInView(float localX, float localY) {
		return pointInView(localX, localY, 0);
	}

	public boolean pointInView(float localX, float localY, float slop) {
		return localX >= -slop && localY >= -slop && localX < ((mRight - mLeft) + slop) &&
				localY < ((mBottom - mTop) + slop);
	}

	public void getFocusedRect(Rect r) {
		getDrawingRect(r);
	}

	public final boolean getLocalVisibleRect(Rect r) {
		final Point offset = mAttachInfo != null ? mAttachInfo.mPoint : new Point();
		if (getGlobalVisibleRect(r, offset)) {
			r.offset(-offset.x, -offset.y);
			return true;
		}
		return false;
	}

	public void offsetTopAndBottom(int offset) {
		if (offset != 0) {
			mTop += offset;
			mBottom += offset;
			frameMoved();
		}
	}

	public void offsetLeftAndRight(int offset) {
		if (offset != 0) {
			mLeft += offset;
			mRight += offset;
			frameMoved();
		}
	}

	public void resolveLayoutParams() {
		if (layout_params != null) {
			layout_params.resolveLayoutDirection(getLayoutDirection());
		}
	}

	public void scrollTo(int x, int y) {
		if (mScrollX != x || mScrollY != y) {
			int oldX = mScrollX;
			int oldY = mScrollY;
			mScrollX = x;
			mScrollY = y;
			native_scrollTo(widget, x, y, false);
			scrollChanged(oldX, oldY);
		}
	}

	public void scrollBy(int x, int y) {
		scrollTo(mScrollX + x, mScrollY + y);
	}

	private boolean initialAwakenScrollBars() {
		return mScrollCache != null &&
				awakenScrollBars(mScrollCache.scrollBarDefaultDelayBeforeFade * 4, true);
	}

	protected void invalidateParentIfNeededAndWasQuickRejected() {
		if ((mPrivateFlags2 & PFLAG2_VIEW_QUICK_REJECTED) != 0) {
			invalidateParentIfNeeded();
		}
	}

	protected void computeOpaqueFlags() {
		if (mBackground != null && mBackground.getOpacity() == PixelFormat.OPAQUE) {
			mPrivateFlags |= PFLAG_OPAQUE_BACKGROUND;
		} else {
			mPrivateFlags &= ~PFLAG_OPAQUE_BACKGROUND;
		}

		final int flags = mViewFlags;
		if (((flags & SCROLLBARS_VERTICAL) == 0 && (flags & SCROLLBARS_HORIZONTAL) == 0) ||
				(flags & SCROLLBARS_STYLE_MASK) == SCROLLBARS_INSIDE_OVERLAY ||
				(flags & SCROLLBARS_STYLE_MASK) == SCROLLBARS_OUTSIDE_OVERLAY) {
			mPrivateFlags |= PFLAG_OPAQUE_SCROLLBARS;
		} else {
			mPrivateFlags &= ~PFLAG_OPAQUE_SCROLLBARS;
		}
	}

	public void computeScroll() {
	}

	protected void recomputePadding() {
		internalSetPadding(mUserPaddingLeft, paddingTop, mUserPaddingRight, mUserPaddingBottom);
	}

	protected int computeHorizontalScrollRange() {
		return getWidth();
	}

	protected int computeHorizontalScrollOffset() {
		return mScrollX;
	}

	protected int computeHorizontalScrollExtent() {
		return getWidth();
	}

	protected int computeVerticalScrollRange() {
		return getHeight();
	}

	protected int computeVerticalScrollOffset() {
		return mScrollY;
	}

	protected int computeVerticalScrollExtent() {
		return getHeight();
	}

	public boolean canScrollHorizontally(int direction) {
		final int offset = computeHorizontalScrollOffset();
		final int range = computeHorizontalScrollRange() - computeHorizontalScrollExtent();
		if (range == 0) return false;
		if (direction < 0) {
			return offset > 0;
		} else {
			return offset < range - 1;
		}
	}

	public boolean canScrollVertically(int direction) {
		final int offset = computeVerticalScrollOffset();
		final int range = computeVerticalScrollRange() - computeVerticalScrollExtent();
		if (range == 0) return false;
		if (direction < 0) {
			return offset > 0;
		} else {
			return offset < range - 1;
		}
	}

	protected void onDraw(Canvas canvas) {
		// a toolkit node's content, drawn here so a subclass can clip it, draw under it or leave it out
		final boolean toolkit = canvas instanceof ATLCanvas;
		if (!toolkit || !native_drawContent(widget, canvas.atlHandle()))
			atlDrawContent(canvas);
	}

	void assignParent(ViewParent parent) {
		if (this.parent == null) {
			this.parent = parent;
		} else if (parent == null) {
			this.parent = null;
		} else {
			throw new RuntimeException("view " + this + " being added, but"
					+ " it already has a parent");
		}
	}

	protected void onAttachedToWindow() {
		mPrivateFlags3 &= ~PFLAG3_IS_LAID_OUT;

		jumpDrawablesToCurrentState();

		rebuildOutline();
	}

	public boolean resolveRtlPropertiesIfNeeded() {
		if (!needRtlPropertiesResolution()) return false;

		if (!isLayoutDirectionResolved()) {
			resolveLayoutDirection();
			resolveLayoutParams();
		}

		if (!isTextDirectionResolved()) {
			resolveTextDirection();
		}
		if (!isTextAlignmentResolved()) {
			resolveTextAlignment();
		}

		if (!areDrawablesResolved()) {
			resolveDrawables();
		}
		if (!isPaddingResolved()) {
			resolvePadding();
		}
		onRtlPropertiesChanged(getLayoutDirection());
		return true;
	}

	public void resetRtlProperties() {
		resetResolvedLayoutDirection();
		resetResolvedTextDirection();
		resetResolvedTextAlignment();
		resetResolvedPadding();
		resetResolvedDrawables();
	}

	private boolean hasRtlSupport() {
		return mContext.getApplicationInfo().hasRtlSupport();
	}

	private boolean isRtlCompatibilityMode() {
		final int targetSdkVersion = getContext().getApplicationInfo().targetSdkVersion;
		return targetSdkVersion < Build.VERSION_CODES.JELLY_BEAN_MR1 || !hasRtlSupport();
	}

	private boolean needRtlPropertiesResolution() {
		return (mPrivateFlags2 & ALL_RTL_PROPERTIES_RESOLVED) != ALL_RTL_PROPERTIES_RESOLVED;
	}

	public void onRtlPropertiesChanged(int layoutDirection) {
	}

	public boolean resolveLayoutDirection() {
		mPrivateFlags2 &= ~PFLAG2_LAYOUT_DIRECTION_RESOLVED_MASK;

		if (hasRtlSupport()) {
			switch ((mPrivateFlags2 & PFLAG2_LAYOUT_DIRECTION_MASK) >>
					PFLAG2_LAYOUT_DIRECTION_MASK_SHIFT) {
				case LAYOUT_DIRECTION_INHERIT:

					if (!canResolveLayoutDirection()) return false;

					try {
						if (!(!(parent instanceof ViewGroup) || ((ViewGroup) parent).isLayoutDirectionResolved())) return false;

						if ((parent instanceof ViewGroup ? ((ViewGroup) parent).getLayoutDirection() : LAYOUT_DIRECTION_RESOLVED_DEFAULT) == LAYOUT_DIRECTION_RTL) {
							mPrivateFlags2 |= PFLAG2_LAYOUT_DIRECTION_RESOLVED_RTL;
						}
					} catch (AbstractMethodError e) {
						Log.e(VIEW_LOG_TAG, parent.getClass().getSimpleName() +
								" does not fully implement ViewParent", e);
					}
					break;
				case LAYOUT_DIRECTION_RTL:
					mPrivateFlags2 |= PFLAG2_LAYOUT_DIRECTION_RESOLVED_RTL;
					break;
				case LAYOUT_DIRECTION_LOCALE:
					if((LAYOUT_DIRECTION_RTL ==
							TextUtils.getLayoutDirectionFromLocale(Locale.getDefault()))) {
						mPrivateFlags2 |= PFLAG2_LAYOUT_DIRECTION_RESOLVED_RTL;
					}
					break;
				default:
			}
		}

		mPrivateFlags2 |= PFLAG2_LAYOUT_DIRECTION_RESOLVED;
		return true;
	}

	public boolean canResolveLayoutDirection() {
		switch (getRawLayoutDirection()) {
			case LAYOUT_DIRECTION_INHERIT:
				if (parent != null) {
					try {
						return (!(parent instanceof ViewGroup) || ((ViewGroup) parent).canResolveLayoutDirection());
					} catch (AbstractMethodError e) {
						Log.e(VIEW_LOG_TAG, parent.getClass().getSimpleName() +
								" does not fully implement ViewParent", e);
					}
				}
				return false;

			default:
				return true;
		}
	}

	public void resetResolvedLayoutDirection() {
		mPrivateFlags2 &= ~PFLAG2_LAYOUT_DIRECTION_RESOLVED_MASK;
	}

	public boolean isLayoutDirectionInherited() {
		return (getRawLayoutDirection() == LAYOUT_DIRECTION_INHERIT);
	}

	public boolean isLayoutDirectionResolved() {
		return (mPrivateFlags2 & PFLAG2_LAYOUT_DIRECTION_RESOLVED) == PFLAG2_LAYOUT_DIRECTION_RESOLVED;
	}

	boolean isPaddingResolved() {
		return (mPrivateFlags2 & PFLAG2_PADDING_RESOLVED) == PFLAG2_PADDING_RESOLVED;
	}

	public void resolvePadding() {
		final int resolvedLayoutDirection = getLayoutDirection();

		if (!isRtlCompatibilityMode()) {
			if (mBackground != null && (!mLeftPaddingDefined || !mRightPaddingDefined)) {
				Rect padding = sThreadLocal.get();
				if (padding == null) {
					padding = new Rect();
					sThreadLocal.set(padding);
				}
				mBackground.getPadding(padding);
				if (!mLeftPaddingDefined) {
					mUserPaddingLeftInitial = padding.left;
				}
				if (!mRightPaddingDefined) {
					mUserPaddingRightInitial = padding.right;
				}
			}
			switch (resolvedLayoutDirection) {
				case LAYOUT_DIRECTION_RTL:
					if (mUserPaddingStart != UNDEFINED_PADDING) {
						mUserPaddingRight = mUserPaddingStart;
					} else {
						mUserPaddingRight = mUserPaddingRightInitial;
					}
					if (mUserPaddingEnd != UNDEFINED_PADDING) {
						mUserPaddingLeft = mUserPaddingEnd;
					} else {
						mUserPaddingLeft = mUserPaddingLeftInitial;
					}
					break;
				case LAYOUT_DIRECTION_LTR:
				default:
					if (mUserPaddingStart != UNDEFINED_PADDING) {
						mUserPaddingLeft = mUserPaddingStart;
					} else {
						mUserPaddingLeft = mUserPaddingLeftInitial;
					}
					if (mUserPaddingEnd != UNDEFINED_PADDING) {
						mUserPaddingRight = mUserPaddingEnd;
					} else {
						mUserPaddingRight = mUserPaddingRightInitial;
					}
			}

			mUserPaddingBottom = (mUserPaddingBottom >= 0) ? mUserPaddingBottom : paddingBottom;
		}

		internalSetPadding(mUserPaddingLeft, paddingTop, mUserPaddingRight, mUserPaddingBottom);
		onRtlPropertiesChanged(resolvedLayoutDirection);

		mPrivateFlags2 |= PFLAG2_PADDING_RESOLVED;
	}

	public void resetResolvedPadding() {
		resetResolvedPaddingInternal();
	}

	void resetResolvedPaddingInternal() {
		mPrivateFlags2 &= ~PFLAG2_PADDING_RESOLVED;
	}

	protected void onDetachedFromWindow() {
	}

	void invalidateInheritedLayoutMode(int layoutModeOfRoot) {
	}

	public void setDuplicateParentStateEnabled(boolean enabled) {
		setFlags(enabled ? DUPLICATE_PARENT_STATE : 0, DUPLICATE_PARENT_STATE);
	}

	public boolean isDuplicateParentStateEnabled() {
		return (mViewFlags & DUPLICATE_PARENT_STATE) == DUPLICATE_PARENT_STATE;
	}

	public boolean isInEditMode() {
		return false;
	}

	static Paint getDebugPaint() {
		if (sDebugPaint == null) {
			sDebugPaint = new Paint();
			sDebugPaint.setAntiAlias(false);
		}
		return sDebugPaint;
	}

	final int dipsToPixels(int dips) {
		float scale = getContext().getResources().getDisplayMetrics().density;
		return (int) (dips * scale + 0.5f);
	}

	private static String printFlags(int flags) {
		String output = "";
		int numFlags = 0;
		if ((flags & FOCUSABLE) == FOCUSABLE) {
			output += "TAKES_FOCUS";
			numFlags++;
		}

		switch (flags & VISIBILITY_MASK) {
		case INVISIBLE:
			if (numFlags > 0) {
				output += " ";
			}
			output += "INVISIBLE";

			break;
		case GONE:
			if (numFlags > 0) {
				output += " ";
			}
			output += "GONE";

			break;
		default:
			break;
		}
		return output;
	}

	private static String printPrivateFlags(int privateFlags) {
		String output = "";
		int numFlags = 0;

		if ((privateFlags & PFLAG_WANTS_FOCUS) == PFLAG_WANTS_FOCUS) {
			output += "WANTS_FOCUS";
			numFlags++;
		}

		if ((privateFlags & PFLAG_FOCUSED) == PFLAG_FOCUSED) {
			if (numFlags > 0) {
				output += " ";
			}
			output += "FOCUSED";
			numFlags++;
		}

		if ((privateFlags & PFLAG_SELECTED) == PFLAG_SELECTED) {
			if (numFlags > 0) {
				output += " ";
			}
			output += "SELECTED";
			numFlags++;
		}

		if ((privateFlags & PFLAG_IS_ROOT_NAMESPACE) == PFLAG_IS_ROOT_NAMESPACE) {
			if (numFlags > 0) {
				output += " ";
			}
			output += "IS_ROOT_NAMESPACE";
			numFlags++;
		}

		if ((privateFlags & PFLAG_HAS_BOUNDS) == PFLAG_HAS_BOUNDS) {
			if (numFlags > 0) {
				output += " ";
			}
			output += "HAS_BOUNDS";
			numFlags++;
		}

		if ((privateFlags & PFLAG_DRAWN) == PFLAG_DRAWN) {
			if (numFlags > 0) {
				output += " ";
			}
			output += "DRAWN";
		}
		return output;
	}

	public boolean isLayoutRequested() {
		return (mPrivateFlags & PFLAG_FORCE_LAYOUT) == PFLAG_FORCE_LAYOUT;
	}

	public static boolean isLayoutModeOptical(Object o) {
		return o instanceof ViewGroup && ((ViewGroup) o).isLayoutModeOptical();
	}

	private boolean setOpticalFrame(int left, int top, int right, int bottom) {
		Insets parentInsets = parent instanceof View ?
				((View) parent).getOpticalInsets() : Insets.NONE;
		Insets childInsets = getOpticalInsets();
		return setFrame(
				left   + parentInsets.left - childInsets.left,
				top    + parentInsets.top  - childInsets.top,
				right  + parentInsets.left + childInsets.right,
				bottom + parentInsets.top  + childInsets.bottom);
	}

	public void layout(int l, int t, int r, int b) {
		if (inSetFrame) {
			setFrameInternal(l, t, r, b);
			return;
		}
		boolean relayout = layoutFrame(l, t, r, b);
		if (parent instanceof View) {
			native_layout(widget, mLeft, mTop, mRight, mBottom, relayout);
		}
	}

	// AOSP's layout(): true when onLayout ran, so the toolkit lays out the node's children again
	private boolean layoutFrame(int l, int t, int r, int b) {
		if ((mPrivateFlags3 & PFLAG3_MEASURE_NEEDED_BEFORE_LAYOUT) != 0) {
			onMeasure(oldWidthMeasureSpec, oldHeightMeasureSpec);
			mPrivateFlags3 &= ~PFLAG3_MEASURE_NEEDED_BEFORE_LAYOUT;
		}

		int oldL = mLeft;
		int oldT = mTop;
		int oldB = mBottom;
		int oldR = mRight;

		boolean changed;
		inSetFrame = true;
		try {
			changed = isLayoutModeOptical(parent) ? setOpticalFrame(l, t, r, b) : setFrame(l, t, r, b);
		} finally {
			inSetFrame = false;
		}

		final boolean relayout = changed || (mPrivateFlags & PFLAG_LAYOUT_REQUIRED) == PFLAG_LAYOUT_REQUIRED;
		if (relayout) {
			onLayout(changed, l, t, r, b);
			layoutPendingChildren();

			mPrivateFlags &= ~PFLAG_LAYOUT_REQUIRED;

			ListenerInfo li = mListenerInfo;
			if (li != null && li.mOnLayoutChangeListeners != null) {
				ArrayList<OnLayoutChangeListener> listenersCopy =
						(ArrayList<OnLayoutChangeListener>)li.mOnLayoutChangeListeners.clone();
				int numListeners = listenersCopy.size();
				for (int i = 0; i < numListeners; ++i) {
					listenersCopy.get(i).onLayoutChange(this, l, t, r, b, oldL, oldT, oldR, oldB);
				}
			}
		}

		final boolean wasLayoutValid = isLayoutValid();

		mPrivateFlags &= ~PFLAG_FORCE_LAYOUT;
		mPrivateFlags3 |= PFLAG3_IS_LAID_OUT;

		if (!wasLayoutValid && isFocused()) {
			mPrivateFlags &= ~PFLAG_WANTS_FOCUS;
			if (canTakeFocus()) {
				clearParentsWantFocus();
			} else if (!isInLayout()) {
				clearFocusInternal(null,  true,  false);
				clearParentsWantFocus();
			} else if (!hasParentWantsFocus()) {
				clearFocusInternal(null,  true,  false);
			}
		} else if ((mPrivateFlags & PFLAG_WANTS_FOCUS) != 0) {
			mPrivateFlags &= ~PFLAG_WANTS_FOCUS;
			View focused = findFocus();
			if (focused != null) {
				if (!restoreDefaultFocus() && !hasParentWantsFocus()) {
					focused.clearFocusInternal(null,  true,  false);
				}
			}
		}

		return relayout;
	}

	private boolean hasParentWantsFocus() {
		ViewParent parent = this.parent;
		while (parent instanceof ViewGroup) {
			ViewGroup pv = (ViewGroup) parent;
			if ((pv.mPrivateFlags & PFLAG_WANTS_FOCUS) != 0) {
				return true;
			}
			parent = pv.parent;
		}
		return false;
	}

	protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
	}

	protected boolean setFrame(int left, int top, int right, int bottom) {
		return setFrameInternal(left, top, right, bottom);
	}

	// AutoCompleteTextView's setFrame calls layout(), not super.setFrame: a layout from inside
	// setFrame only sets the frame
	private boolean inSetFrame;

	private boolean setFrameInternal(int left, int top, int right, int bottom) {
		boolean changed = false;

		if (DBG) {
			Log.d(VIEW_LOG_TAG, this + " View.setFrame(" + left + "," + top + ","
					+ right + "," + bottom + ")");
		}

		if (mLeft != left || mRight != right || mTop != top || mBottom != bottom) {
			changed = true;

			int drawn = mPrivateFlags & PFLAG_DRAWN;

			int oldWidth = mRight - mLeft;
			int oldHeight = mBottom - mTop;
			int newWidth = right - left;
			int newHeight = bottom - top;
			boolean sizeChanged = (newWidth != oldWidth) || (newHeight != oldHeight);

			invalidate(sizeChanged);

			mLeft = left;
			mTop = top;
			mRight = right;
			mBottom = bottom;

			mPrivateFlags |= PFLAG_HAS_BOUNDS;

			if (sizeChanged) {
				sizeChange(newWidth, newHeight, oldWidth, oldHeight);
			}

			if ((mViewFlags & VISIBILITY_MASK) == VISIBLE) {
				mPrivateFlags |= PFLAG_DRAWN;
				invalidate(sizeChanged);

				invalidateParentCaches();
			}

			mPrivateFlags |= drawn;

			mBackgroundSizeChanged = true;
			// sized here, not in the draw: the drawable's invalidate from setBounds would ask for a second draw
			if (mBackground != null) {
				mBackground.setBounds(0, 0, mRight - mLeft, mBottom - mTop);
				mBackgroundSizeChanged = false;
			}
			mDefaultFocusHighlightSizeChanged = true;
			if (mForegroundInfo != null) {
				mForegroundInfo.mBoundsChanged = true;
			}
		}
		return changed;
	}

	public final void setLeftTopRightBottom(int left, int top, int right, int bottom) {
		setFrame(left, top, right, bottom);
	}

	private void sizeChange(int newWidth, int newHeight, int oldWidth, int oldHeight) {
		onSizeChanged(newWidth, newHeight, oldWidth, oldHeight);

		if (!targetsBeforeP() && isLayoutValid()

				&& !(parent instanceof ViewGroup && ((ViewGroup) parent).isLayoutSuppressed())) {
			if (newWidth <= 0 || newHeight <= 0) {
				if (hasFocus()) {
					clearFocus();
					if (parent instanceof ViewGroup) {
						((ViewGroup) parent).clearFocusedInCluster();
					}
				}
			} else if (oldWidth <= 0 || oldHeight <= 0) {
				if (parent != null && canTakeFocus()) {
					parent.focusableViewAvailable(this);
				}
			}
		}
		rebuildOutline();
	}

	protected void onFinishInflate() {
	}

	public Resources getResources() {
		return mResources;
	}

	@Override
	public void invalidateDrawable(Drawable drawable) {
		if (verifyDrawable(drawable)) {
			final Rect dirty = drawable.getDirtyBounds();
			final int scrollX = mScrollX;
			final int scrollY = mScrollY;

			invalidate(dirty.left + scrollX, dirty.top + scrollY,
					dirty.right + scrollX, dirty.bottom + scrollY);
			if (drawable == mBackground && drawable instanceof ColorDrawable) {
				sendBackground();
			}
			rebuildOutline();
		}
	}

	protected void resolveDrawables() {
		if (!isLayoutDirectionResolved() &&
				getRawLayoutDirection() == View.LAYOUT_DIRECTION_INHERIT) {
			return;
		}

		final int layoutDirection = isLayoutDirectionResolved() ?
				getLayoutDirection() : getRawLayoutDirection();

		if (mBackground != null) {
			mBackground.setLayoutDirection(layoutDirection);
		}
		if (mForegroundInfo != null && mForegroundInfo.mDrawable != null) {
			mForegroundInfo.mDrawable.setLayoutDirection(layoutDirection);
		}
		if (mDefaultFocusHighlight != null) {
			mDefaultFocusHighlight.setLayoutDirection(layoutDirection);
		}
		mPrivateFlags2 |= PFLAG2_DRAWABLE_RESOLVED;
		onResolveDrawables(layoutDirection);
	}

	boolean areDrawablesResolved() {
		return (mPrivateFlags2 & PFLAG2_DRAWABLE_RESOLVED) == PFLAG2_DRAWABLE_RESOLVED;
	}

	public void onResolveDrawables(int layoutDirection) {
	}

	protected void resetResolvedDrawables() {
		resetResolvedDrawablesInternal();
	}

	void resetResolvedDrawablesInternal() {
		mPrivateFlags2 &= ~PFLAG2_DRAWABLE_RESOLVED;
	}

	protected boolean verifyDrawable(Drawable who) {
		return who == mBackground || (mForegroundInfo != null && mForegroundInfo.mDrawable == who)
				|| (mDefaultFocusHighlight == who);
	}

	protected void drawableStateChanged() {
		final int[] state = getDrawableState();
		boolean changed = false;

		final Drawable bg = mBackground;
		if (bg != null && bg.isStateful()) {
			changed |= bg.setState(state);
		}

		final Drawable hl = mDefaultFocusHighlight;
		if (hl != null && hl.isStateful()) {
			changed |= hl.setState(state);
		}

		final Drawable fg = mForegroundInfo != null ? mForegroundInfo.mDrawable : null;
		if (fg != null && fg.isStateful()) {
			changed |= fg.setState(state);
		}

		if (changed) {
			invalidate();
		}
	}

	public void drawableHotspotChanged(float x, float y) {
		if (mBackground != null) {
			mBackground.setHotspot(x, y);
		}
		if (mDefaultFocusHighlight != null) {
			mDefaultFocusHighlight.setHotspot(x, y);
		}
		if (mForegroundInfo != null && mForegroundInfo.mDrawable != null) {
			mForegroundInfo.mDrawable.setHotspot(x, y);
		}

		dispatchDrawableHotspotChanged(x, y);
	}

	public void dispatchDrawableHotspotChanged(float x, float y) {
	}

	public void refreshDrawableState() {
		mPrivateFlags |= PFLAG_DRAWABLE_STATE_DIRTY;
		drawableStateChanged();

		ViewParent parent = this.parent;
		if (parent instanceof ViewGroup) {
			((ViewGroup) parent).childDrawableStateChanged(this);
		}
	}

	private Drawable getDefaultFocusHighlightDrawable() {
		if (mDefaultFocusHighlightCache == null) {
			if (mContext != null) {
				final int[] attrs = new int[] { android.R.attr.selectableItemBackground };
				final TypedArray ta = mContext.obtainStyledAttributes(attrs);
				mDefaultFocusHighlightCache = ta.getDrawable(0);
				ta.recycle();
			}
		}
		return mDefaultFocusHighlightCache;
	}

	private void setDefaultFocusHighlight(Drawable highlight) {
		mDefaultFocusHighlight = highlight;
		mDefaultFocusHighlightSizeChanged = true;
		if (highlight != null) {
			if ((mPrivateFlags & PFLAG_SKIP_DRAW) != 0) {
				mPrivateFlags &= ~PFLAG_SKIP_DRAW;
			}
			highlight.setLayoutDirection(getLayoutDirection());
			if (highlight.isStateful()) {
				highlight.setState(getDrawableState());
			}
			if (isAttachedToWindow()) {
				highlight.setVisible(getWindowVisibility() == VISIBLE && isShown(), false);
			}

			highlight.setCallback(this);
		} else if ((mViewFlags & WILL_NOT_DRAW) != 0 && mBackground == null
				&& (mForegroundInfo == null || mForegroundInfo.mDrawable == null)) {
			mPrivateFlags |= PFLAG_SKIP_DRAW;
		}
		invalidate();
	}

	public boolean isDefaultFocusHighlightNeeded(Drawable background, Drawable foreground) {
		final boolean lackFocusState = (background == null || !background.isStateful()
				|| !background.hasFocusStateSpecified())
				&& (foreground == null || !foreground.isStateful()
				|| !foreground.hasFocusStateSpecified());
		return !isInTouchMode() && getDefaultFocusHighlightEnabled() && lackFocusState
				&& isAttachedToWindow() && sUseDefaultFocusHighlight;
	}

	private void switchDefaultFocusHighlight() {
		if (isFocused()) {
			final boolean needed = isDefaultFocusHighlightNeeded(mBackground,
					mForegroundInfo == null ? null : mForegroundInfo.mDrawable);
			final boolean active = mDefaultFocusHighlight != null;
			if (needed && !active) {
				setDefaultFocusHighlight(getDefaultFocusHighlightDrawable());
			} else if (!needed && active) {
				setDefaultFocusHighlight(null);
			}
		}
	}

	public final int[] getDrawableState() {
		if ((mDrawableState != null) && ((mPrivateFlags & PFLAG_DRAWABLE_STATE_DIRTY) == 0)) {
			return mDrawableState;
		} else {
			mDrawableState = onCreateDrawableState(0);
			mPrivateFlags &= ~PFLAG_DRAWABLE_STATE_DIRTY;
			return mDrawableState;
		}
	}

	protected int[] onCreateDrawableState(int extraSpace) {
		if ((mViewFlags & DUPLICATE_PARENT_STATE) == DUPLICATE_PARENT_STATE &&
				parent instanceof View) {
			return ((View) parent).onCreateDrawableState(extraSpace);
		}

		int[] drawableState;

		int privateFlags = mPrivateFlags;

		int viewStateIndex = 0;
		if ((privateFlags & PFLAG_PRESSED) != 0) viewStateIndex |= StateSet.VIEW_STATE_PRESSED;
		if ((mViewFlags & ENABLED_MASK) == ENABLED) viewStateIndex |= StateSet.VIEW_STATE_ENABLED;
		if (isFocused()) viewStateIndex |= StateSet.VIEW_STATE_FOCUSED;
		if ((privateFlags & PFLAG_SELECTED) != 0) viewStateIndex |= StateSet.VIEW_STATE_SELECTED;
		if (hasWindowFocus()) viewStateIndex |= StateSet.VIEW_STATE_WINDOW_FOCUSED;
		if ((privateFlags & PFLAG_ACTIVATED) != 0) viewStateIndex |= StateSet.VIEW_STATE_ACTIVATED;
		if ((privateFlags & PFLAG_HOVERED) != 0) viewStateIndex |= StateSet.VIEW_STATE_HOVERED;

		final int privateFlags2 = mPrivateFlags2;
		if ((privateFlags2 & PFLAG2_DRAG_CAN_ACCEPT) != 0) {
			viewStateIndex |= StateSet.VIEW_STATE_DRAG_CAN_ACCEPT;
		}
		if ((privateFlags2 & PFLAG2_DRAG_HOVERED) != 0) {
			viewStateIndex |= StateSet.VIEW_STATE_DRAG_HOVERED;
		}

		drawableState = StateSet.get(viewStateIndex);

		if (false) {
			Log.i("View", "drawableStateIndex=" + viewStateIndex);
			Log.i("View", toString()
					+ " pressed=" + ((privateFlags & PFLAG_PRESSED) != 0)
					+ " en=" + ((mViewFlags & ENABLED_MASK) == ENABLED)
					+ " fo=" + hasFocus()
					+ " sl=" + ((privateFlags & PFLAG_SELECTED) != 0)
					+ " wf=" + hasWindowFocus()
					+ ": " + Arrays.toString(drawableState));
		}

		if (extraSpace == 0) {
			return drawableState;
		}

		final int[] fullState;
		if (drawableState != null) {
			fullState = new int[drawableState.length + extraSpace];
			System.arraycopy(drawableState, 0, fullState, 0, drawableState.length);
		} else {
			fullState = new int[extraSpace];
		}

		return fullState;
	}

	protected static int[] mergeDrawableStates(int[] baseState, int[] additionalState) {
		final int N = baseState.length;
		int i = N - 1;
		while (i >= 0 && baseState[i] == 0) {
			i--;
		}
		System.arraycopy(additionalState, 0, baseState, i + 1, additionalState.length);
		return baseState;
	}

	public void jumpDrawablesToCurrentState() {
		if (mBackground != null) {
			mBackground.jumpToCurrentState();
		}
		if (mDefaultFocusHighlight != null) {
			mDefaultFocusHighlight.jumpToCurrentState();
		}
		if (mForegroundInfo != null && mForegroundInfo.mDrawable != null) {
			mForegroundInfo.mDrawable.jumpToCurrentState();
		}
	}

	public void setBackgroundColor(int color) {
		if (mBackground instanceof ColorDrawable) {
			((ColorDrawable) mBackground.mutate()).setColor(color);
			computeOpaqueFlags();
			mBackgroundResource = 0;
		} else {
			setBackground(new ColorDrawable(color));
		}
	}

	public void setBackgroundResource(int resid) {
		if (resid != 0 && resid == mBackgroundResource) {
			return;
		}

		Drawable d = null;
		if (resid != 0) {
			d = mContext.getDrawable(resid);
		}
		setBackground(d);

		mBackgroundResource = resid;
	}

	public void setBackground(Drawable background) {
		setBackgroundDrawable(background);
	}

	@Deprecated
	public void setBackgroundDrawable(Drawable background) {
		computeOpaqueFlags();

		if (background == mBackground) {
			return;
		}

		boolean requestLayout = false;

		mBackgroundResource = 0;

		if (mBackground != null) {
			if (isAttachedToWindow()) {
				mBackground.setVisible(false, false);
			}
			mBackground.setCallback(null);
			unscheduleDrawable(mBackground);
		}

		if (background != null) {
			Rect padding = sThreadLocal.get();
			if (padding == null) {
				padding = new Rect();
				sThreadLocal.set(padding);
			}
			resetResolvedDrawablesInternal();
			background.setLayoutDirection(getLayoutDirection());
			if (background.getPadding(padding)) {
				resetResolvedPaddingInternal();
				switch (background.getLayoutDirection()) {
					case LAYOUT_DIRECTION_RTL:
						mUserPaddingLeftInitial = padding.right;
						mUserPaddingRightInitial = padding.left;
						internalSetPadding(padding.right, padding.top, padding.left, padding.bottom);
						break;
					case LAYOUT_DIRECTION_LTR:
					default:
						mUserPaddingLeftInitial = padding.left;
						mUserPaddingRightInitial = padding.right;
						internalSetPadding(padding.left, padding.top, padding.right, padding.bottom);
				}
				mLeftPaddingDefined = false;
				mRightPaddingDefined = false;
			}

			if (mBackground == null
					|| mBackground.getMinimumHeight() != background.getMinimumHeight()
					|| mBackground.getMinimumWidth() != background.getMinimumWidth()) {
				requestLayout = true;
			}

			mBackground = background;
			if (background.isStateful()) {
				background.setState(getDrawableState());
			}
			if (isAttachedToWindow()) {
				background.setVisible(getWindowVisibility() == VISIBLE && isShown(), false);
			}

			applyBackgroundTint();

			background.setCallback(this);

			if ((mPrivateFlags & PFLAG_SKIP_DRAW) != 0) {
				mPrivateFlags &= ~PFLAG_SKIP_DRAW;
				requestLayout = true;
			}
		} else {
			mBackground = null;
			if ((mViewFlags & WILL_NOT_DRAW) != 0
					&& (mDefaultFocusHighlight == null)
					&& (mForegroundInfo == null || mForegroundInfo.mDrawable == null)) {
				mPrivateFlags |= PFLAG_SKIP_DRAW;
			}

			requestLayout = true;
		}

		computeOpaqueFlags();

		if (requestLayout) {
			requestLayout();
		}

		sendBackground();
		mBackgroundSizeChanged = true;
		invalidate(true);
		invalidateOutline();
	}

	private void sendBackground() {
		if (mBackground instanceof ColorDrawable) {
			native_setBackgroundColor(widget, ((ColorDrawable) mBackground).getColor());
		} else {
			native_setBackgroundDrawable(widget, mBackground != null ? mBackground.paintable : 0);
		}
	}

	public Drawable getBackground() {
		return mBackground;
	}

	public void setBackgroundTintList(ColorStateList tint) {
		if (mBackgroundTint == null) {
			mBackgroundTint = new TintInfo();
		}
		mBackgroundTint.mTintList = tint;
		mBackgroundTint.mHasTintList = true;

		applyBackgroundTint();
	}

	public ColorStateList getBackgroundTintList() {
		return mBackgroundTint != null ? mBackgroundTint.mTintList : null;
	}

	public void setBackgroundTintMode(PorterDuff.Mode tintMode) {
		BlendMode mode = null;
		if (tintMode != null) {
			mode = BlendMode.fromValue(tintMode.nativeInt);
		}

		setBackgroundTintBlendMode(mode);
	}

	public void setBackgroundTintBlendMode(BlendMode blendMode) {
		if (mBackgroundTint == null) {
			mBackgroundTint = new TintInfo();
		}

		mBackgroundTint.mBlendMode = blendMode;
		mBackgroundTint.mHasTintMode = true;

		applyBackgroundTint();
	}

	public PorterDuff.Mode getBackgroundTintMode() {
		PorterDuff.Mode porterDuffMode;
		if (mBackgroundTint != null && mBackgroundTint.mBlendMode != null) {
			porterDuffMode = BlendMode.blendModeToPorterDuffMode(mBackgroundTint.mBlendMode);
		} else {
			porterDuffMode = null;
		}
		return porterDuffMode;
	}

	public BlendMode getBackgroundTintBlendMode() {
		return mBackgroundTint != null ? mBackgroundTint.mBlendMode : null;
	}

	private void applyBackgroundTint() {
		if (mBackground != null && mBackgroundTint != null) {
			final TintInfo tintInfo = mBackgroundTint;
			if (tintInfo.mHasTintList || tintInfo.mHasTintMode) {
				mBackground = mBackground.mutate();

				if (tintInfo.mHasTintList) {
					mBackground.setTintList(tintInfo.mTintList);
				}

				if (tintInfo.mHasTintMode) {
					mBackground.setTintBlendMode(tintInfo.mBlendMode);
				}

				if (mBackground.isStateful()) {
					mBackground.setState(getDrawableState());
				}
			}
		}
	}

	public Drawable getForeground() {
		return mForegroundInfo != null ? mForegroundInfo.mDrawable : null;
	}

	public void setForeground(Drawable foreground) {
		if (mForegroundInfo == null) {
			if (foreground == null) {
				return;
			}
			mForegroundInfo = new ForegroundInfo();
		}

		if (foreground == mForegroundInfo.mDrawable) {
			return;
		}

		if (mForegroundInfo.mDrawable != null) {
			if (isAttachedToWindow()) {
				mForegroundInfo.mDrawable.setVisible(false, false);
			}
			mForegroundInfo.mDrawable.setCallback(null);
			unscheduleDrawable(mForegroundInfo.mDrawable);
		}

		mForegroundInfo.mDrawable = foreground;
		mForegroundInfo.mBoundsChanged = true;
		if (foreground != null) {
			if ((mPrivateFlags & PFLAG_SKIP_DRAW) != 0) {
				mPrivateFlags &= ~PFLAG_SKIP_DRAW;
			}
			foreground.setLayoutDirection(getLayoutDirection());
			if (foreground.isStateful()) {
				foreground.setState(getDrawableState());
			}
			applyForegroundTint();
			if (isAttachedToWindow()) {
				foreground.setVisible(getWindowVisibility() == VISIBLE && isShown(), false);
			}

			foreground.setCallback(this);
		} else if ((mViewFlags & WILL_NOT_DRAW) != 0 && mBackground == null
				&& (mDefaultFocusHighlight == null)) {
			mPrivateFlags |= PFLAG_SKIP_DRAW;
		}
		requestLayout();
		invalidate();
	}

	public int getForegroundGravity() {
		return mForegroundInfo != null ? mForegroundInfo.mGravity
				: Gravity.START | Gravity.TOP;
	}

	public void setForegroundGravity(int gravity) {
		if (mForegroundInfo == null) {
			mForegroundInfo = new ForegroundInfo();
		}

		if (mForegroundInfo.mGravity != gravity) {
			if ((gravity & Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK) == 0) {
				gravity |= Gravity.START;
			}

			if ((gravity & Gravity.VERTICAL_GRAVITY_MASK) == 0) {
				gravity |= Gravity.TOP;
			}

			mForegroundInfo.mGravity = gravity;
			requestLayout();
		}
	}

	public void setForegroundTintList(ColorStateList tint) {
		if (mForegroundInfo == null) {
			mForegroundInfo = new ForegroundInfo();
		}
		if (mForegroundInfo.mTintInfo == null) {
			mForegroundInfo.mTintInfo = new TintInfo();
		}
		mForegroundInfo.mTintInfo.mTintList = tint;
		mForegroundInfo.mTintInfo.mHasTintList = true;

		applyForegroundTint();
	}

	public ColorStateList getForegroundTintList() {
		return mForegroundInfo != null && mForegroundInfo.mTintInfo != null
				? mForegroundInfo.mTintInfo.mTintList : null;
	}

	public void setForegroundTintMode(PorterDuff.Mode tintMode) {
		BlendMode mode = null;
		if (tintMode != null) {
			mode = BlendMode.fromValue(tintMode.nativeInt);
		}
		setForegroundTintBlendMode(mode);
	}

	public void setForegroundTintBlendMode(BlendMode blendMode) {
		if (mForegroundInfo == null) {
			mForegroundInfo = new ForegroundInfo();
		}
		if (mForegroundInfo.mTintInfo == null) {
			mForegroundInfo.mTintInfo = new TintInfo();
		}
		mForegroundInfo.mTintInfo.mBlendMode = blendMode;
		mForegroundInfo.mTintInfo.mHasTintMode = true;

		applyForegroundTint();
	}

	public PorterDuff.Mode getForegroundTintMode() {
		BlendMode blendMode = mForegroundInfo != null && mForegroundInfo.mTintInfo != null
				? mForegroundInfo.mTintInfo.mBlendMode : null;
		if (blendMode != null) {
			return BlendMode.blendModeToPorterDuffMode(blendMode);
		} else {
			return null;
		}
	}

	private void applyForegroundTint() {
		if (mForegroundInfo != null && mForegroundInfo.mDrawable != null
				&& mForegroundInfo.mTintInfo != null) {
			final TintInfo tintInfo = mForegroundInfo.mTintInfo;
			if (tintInfo.mHasTintList || tintInfo.mHasTintMode) {
				mForegroundInfo.mDrawable = mForegroundInfo.mDrawable.mutate();

				if (tintInfo.mHasTintList) {
					mForegroundInfo.mDrawable.setTintList(tintInfo.mTintList);
				}

				if (tintInfo.mHasTintMode) {
					mForegroundInfo.mDrawable.setTintBlendMode(tintInfo.mBlendMode);
				}

				if (mForegroundInfo.mDrawable.isStateful()) {
					mForegroundInfo.mDrawable.setState(getDrawableState());
				}
			}
		}
	}

	public void onDrawForeground(Canvas canvas) {
		onDrawScrollIndicators(canvas);
		onDrawScrollBars(canvas);

		final Drawable foreground = mForegroundInfo != null ? mForegroundInfo.mDrawable : null;
		if (foreground != null) {
			if (mForegroundInfo.mBoundsChanged) {
				mForegroundInfo.mBoundsChanged = false;
				final Rect selfBounds = mForegroundInfo.mSelfBounds;
				final Rect overlayBounds = mForegroundInfo.mOverlayBounds;

				if (mForegroundInfo.mInsidePadding) {
					selfBounds.set(0, 0, getWidth(), getHeight());
				} else {
					selfBounds.set(getPaddingLeft(), getPaddingTop(),
							getWidth() - getPaddingRight(), getHeight() - getPaddingBottom());
				}

				final int ld = getLayoutDirection();
				Gravity.apply(mForegroundInfo.mGravity, foreground.getIntrinsicWidth(),
						foreground.getIntrinsicHeight(), selfBounds, overlayBounds, ld);
				foreground.setBounds(overlayBounds);
			}

			foreground.draw(canvas);
		}
	}

	public void setPadding(int left, int top, int right, int bottom) {
		resetResolvedPaddingInternal();

		mUserPaddingStart = UNDEFINED_PADDING;
		mUserPaddingEnd = UNDEFINED_PADDING;

		mUserPaddingLeftInitial = left;
		mUserPaddingRightInitial = right;

		mLeftPaddingDefined = true;
		mRightPaddingDefined = true;

		internalSetPadding(left, top, right, bottom);
	}

	protected void internalSetPadding(int left, int top, int right, int bottom) {
		mUserPaddingLeft = left;
		mUserPaddingRight = right;
		mUserPaddingBottom = bottom;

		final int viewFlags = mViewFlags;
		boolean changed = false;

		if ((viewFlags & (SCROLLBARS_VERTICAL|SCROLLBARS_HORIZONTAL)) != 0) {
			if ((viewFlags & SCROLLBARS_VERTICAL) != 0) {
				final int offset = (viewFlags & SCROLLBARS_INSET_MASK) == 0
						? 0 : getVerticalScrollbarWidth();
				switch (mVerticalScrollbarPosition) {
					case SCROLLBAR_POSITION_DEFAULT:
						if (isLayoutRtl()) {
							left += offset;
						} else {
							right += offset;
						}
						break;
					case SCROLLBAR_POSITION_RIGHT:
						right += offset;
						break;
					case SCROLLBAR_POSITION_LEFT:
						left += offset;
						break;
				}
			}
			if ((viewFlags & SCROLLBARS_HORIZONTAL) != 0) {
				bottom += (viewFlags & SCROLLBARS_INSET_MASK) == 0
						? 0 : getHorizontalScrollbarHeight();
			}
		}

		if (paddingLeft != left) {
			changed = true;
			paddingLeft = left;
		}
		if (paddingTop != top) {
			changed = true;
			paddingTop = top;
		}
		if (paddingRight != right) {
			changed = true;
			paddingRight = right;
		}
		if (paddingBottom != bottom) {
			changed = true;
			paddingBottom = bottom;
		}

		if (changed) {
			native_setPadding(widget, paddingLeft, paddingTop, paddingRight, paddingBottom);
			requestLayout();
			invalidateOutline();
		}
	}

	public void setPaddingRelative(int start, int top, int end, int bottom) {
		resetResolvedPaddingInternal();

		mUserPaddingStart = start;
		mUserPaddingEnd = end;
		mLeftPaddingDefined = true;
		mRightPaddingDefined = true;

		switch(getLayoutDirection()) {
			case LAYOUT_DIRECTION_RTL:
				mUserPaddingLeftInitial = end;
				mUserPaddingRightInitial = start;
				internalSetPadding(end, top, start, bottom);
				break;
			case LAYOUT_DIRECTION_LTR:
			default:
				mUserPaddingLeftInitial = start;
				mUserPaddingRightInitial = end;
				internalSetPadding(start, top, end, bottom);
		}
	}

	public int getPaddingTop() {
		return paddingTop;
	}

	public int getPaddingBottom() {
		return paddingBottom;
	}

	public int getPaddingLeft() {
		if (!isPaddingResolved()) {
			resolvePadding();
		}
		return paddingLeft;
	}

	public int getPaddingStart() {
		if (!isPaddingResolved()) {
			resolvePadding();
		}
		return (getLayoutDirection() == LAYOUT_DIRECTION_RTL) ?
				paddingRight : paddingLeft;
	}

	public int getPaddingRight() {
		if (!isPaddingResolved()) {
			resolvePadding();
		}
		return paddingRight;
	}

	public int getPaddingEnd() {
		if (!isPaddingResolved()) {
			resolvePadding();
		}
		return (getLayoutDirection() == LAYOUT_DIRECTION_RTL) ?
				paddingLeft : paddingRight;
	}

	public boolean isPaddingRelative() {
		return (mUserPaddingStart != UNDEFINED_PADDING || mUserPaddingEnd != UNDEFINED_PADDING);
	}

	Insets computeOpticalInsets() {
		return (mBackground == null) ? Insets.NONE : mBackground.getOpticalInsets();
	}

	public Insets getOpticalInsets() {
		if (mLayoutInsets == null) {
			mLayoutInsets = computeOpticalInsets();
		}
		return mLayoutInsets;
	}

	public void setSelected(boolean selected) {
		if (((mPrivateFlags & PFLAG_SELECTED) != 0) != selected) {
			mPrivateFlags = (mPrivateFlags & ~PFLAG_SELECTED) | (selected ? PFLAG_SELECTED : 0);
			if (!selected) resetPressedState();
			invalidate(true);
			refreshDrawableState();
			dispatchSetSelected(selected);
		}
	}

	protected void dispatchSetSelected(boolean selected) {
	}

	public boolean isSelected() {
		return (mPrivateFlags & PFLAG_SELECTED) != 0;
	}

	public void setActivated(boolean activated) {
		if (((mPrivateFlags & PFLAG_ACTIVATED) != 0) != activated) {
			mPrivateFlags = (mPrivateFlags & ~PFLAG_ACTIVATED) | (activated ? PFLAG_ACTIVATED : 0);
			invalidate(true);
			refreshDrawableState();
			dispatchSetActivated(activated);
		}
	}

	protected void dispatchSetActivated(boolean activated) {
	}

	public boolean isActivated() {
		return (mPrivateFlags & PFLAG_ACTIVATED) != 0;
	}

	protected <T extends View> T findViewTraversal(int id) {
		if (id == this.id) {
			return (T) this;
		}
		return null;
	}

	protected <T extends View> T findViewWithTagTraversal(Object tag) {
		if (tag != null && tag.equals(mTag)) {
			return (T) this;
		}
		return null;
	}

	protected <T extends View> T findViewByPredicateTraversal(Predicate<View> predicate,
			View childToSkip) {
		if (predicate.test(this)) {
			return (T) this;
		}
		return null;
	}

	public <T extends View> T findViewById(int id) {
		if (id == NO_ID) {
			return null;
		}
		return findViewTraversal(id);
	}

	public final <T extends View> T requireViewById(int id) {
		T view = findViewById(id);
		if (view == null) {
			throw new IllegalArgumentException("ID does not reference a View inside this View");
		}
		return view;
	}

	public <T extends View> T findViewWithTag(Object tag) {
		if (tag == null) {
			return null;
		}
		return findViewWithTagTraversal(tag);
	}

	public final <T extends View> T findViewByPredicate(Predicate<View> predicate) {
		return findViewByPredicateTraversal(predicate, null);
	}

	public final <T extends View> T findViewByPredicateInsideOut(
			View start, Predicate<View> predicate) {
		View childToSkip = null;
		for (;;) {
			T view = start.findViewByPredicateTraversal(predicate, childToSkip);
			if (view != null || start == this) {
				return view;
			}

			ViewParent parent = start.getParent();
			if (parent == null || !(parent instanceof View)) {
				return null;
			}

			childToSkip = start;
			start = (View) parent;
		}
	}

	public void setId(int id) {
		this.id = id;
		if (this.id == View.NO_ID && mLabelForId != View.NO_ID) {
			this.id = generateViewId();
		}
	}

	public boolean isRootNamespace() {
		return (mPrivateFlags&PFLAG_IS_ROOT_NAMESPACE) != 0;
	}

	public int getId() {
		return id;
	}

	public Object getTag() {
		return mTag;
	}

	public void setTag(final Object tag) {
		mTag = tag;
	}

	public Object getTag(int key) {
		if (mKeyedTags != null) return mKeyedTags.get(key);
		return null;
	}

	public void setTag(int key, final Object tag) {
		if ((key >>> 24) < 2) {
			throw new IllegalArgumentException("The key must be an application-specific "
					+ "resource id.");
		}

		setKeyedTag(key, tag);
	}

	private void setKeyedTag(int key, Object tag) {
		if (mKeyedTags == null) {
			mKeyedTags = new SparseArray<Object>(2);
		}

		mKeyedTags.put(key, tag);
	}

	public void debug() {
		debug(0);
	}

	protected void debug(int depth) {
		String output = debugIndent(depth - 1);

		output += "+ " + this;
		int id = getId();
		if (id != -1) {
			output += " (id=" + id + ")";
		}
		Object tag = getTag();
		if (tag != null) {
			output += " (tag=" + tag + ")";
		}
		Log.d(VIEW_LOG_TAG, output);

		if ((mPrivateFlags & PFLAG_FOCUSED) != 0) {
			output = debugIndent(depth) + " FOCUSED";
			Log.d(VIEW_LOG_TAG, output);
		}

		output = debugIndent(depth);
		output += "frame={" + mLeft + ", " + mTop + ", " + mRight
				+ ", " + mBottom + "} scroll={" + mScrollX + ", " + mScrollY
				+ "} ";
		Log.d(VIEW_LOG_TAG, output);

		if (paddingLeft != 0 || paddingTop != 0 || paddingRight != 0
				|| paddingBottom != 0) {
			output = debugIndent(depth);
			output += "padding={" + paddingLeft + ", " + paddingTop
					+ ", " + paddingRight + ", " + paddingBottom + "}";
			Log.d(VIEW_LOG_TAG, output);
		}

		output = debugIndent(depth);
		output += "mMeasureWidth=" + mMeasuredWidth +
				" mMeasureHeight=" + mMeasuredHeight;
		Log.d(VIEW_LOG_TAG, output);

		output = debugIndent(depth);
		if (layout_params == null) {
			output += "BAD! no layout params";
		} else {
			output = layout_params.debug(output);
		}
		Log.d(VIEW_LOG_TAG, output);

		output = debugIndent(depth);
		output += "flags={";
		output += View.printFlags(mViewFlags);
		output += "}";
		Log.d(VIEW_LOG_TAG, output);

		output = debugIndent(depth);
		output += "privateFlags={";
		output += View.printPrivateFlags(mPrivateFlags);
		output += "}";
		Log.d(VIEW_LOG_TAG, output);
	}

	protected static String debugIndent(int depth) {
		StringBuilder spaces = new StringBuilder((depth * 2 + 3) * 2);
		for (int i = 0; i < (depth * 2) + 3; i++) {
			spaces.append(' ').append(' ');
		}
		return spaces.toString();
	}

	public int getBaseline() {
		return -1;
	}

	public void requestLayout() {
		mPrivateFlags |= PFLAG_FORCE_LAYOUT;
		mPrivateFlags |= PFLAG_INVALIDATED;
		native_requestLayout(widget);

		if (parent != null && !parent.isLayoutRequested()) {
			parent.requestLayout();
		}
	}

	public void forceLayout() {
		mPrivateFlags |= PFLAG_FORCE_LAYOUT;
		mPrivateFlags |= PFLAG_INVALIDATED;
	}

	public final void measure(int widthMeasureSpec, int heightMeasureSpec) {
		boolean optical = isLayoutModeOptical(this);
		if (optical != isLayoutModeOptical(parent)) {
			Insets insets = getOpticalInsets();
			int oWidth  = insets.left + insets.right;
			int oHeight = insets.top  + insets.bottom;
			widthMeasureSpec  = MeasureSpec.adjust(widthMeasureSpec,  optical ? -oWidth  : oWidth);
			heightMeasureSpec = MeasureSpec.adjust(heightMeasureSpec, optical ? -oHeight : oHeight);
		}

		final boolean forceLayout = (mPrivateFlags & PFLAG_FORCE_LAYOUT) == PFLAG_FORCE_LAYOUT;

		final boolean specChanged = widthMeasureSpec != oldWidthMeasureSpec
				|| heightMeasureSpec != oldHeightMeasureSpec;
		final boolean isSpecExactly = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY
				&& MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY;
		final boolean matchesSpecSize = getMeasuredWidth() == MeasureSpec.getSize(widthMeasureSpec)
				&& getMeasuredHeight() == MeasureSpec.getSize(heightMeasureSpec);
		final boolean needsLayout = specChanged
				&& (sAlwaysRemeasureExactly || !isSpecExactly || !matchesSpecSize);

		if (forceLayout || needsLayout) {
			mPrivateFlags &= ~PFLAG_MEASURED_DIMENSION_SET;

			resolveRtlPropertiesIfNeeded();

			onMeasure(widthMeasureSpec, heightMeasureSpec);
			mPrivateFlags3 &= ~PFLAG3_MEASURE_NEEDED_BEFORE_LAYOUT;

			if ((mPrivateFlags & PFLAG_MEASURED_DIMENSION_SET) != PFLAG_MEASURED_DIMENSION_SET) {
				throw new IllegalStateException("View with id " + getId() + ": "
						+ getClass().getName() + "#onMeasure() did not set the"
						+ " measured dimension by calling"
						+ " setMeasuredDimension()");
			}

			mPrivateFlags |= PFLAG_LAYOUT_REQUIRED;
		}

		oldWidthMeasureSpec = widthMeasureSpec;
		oldHeightMeasureSpec = heightMeasureSpec;
	}

	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		if (!haveCustomMeasure) {
			native_measure(widget, widthMeasureSpec, heightMeasureSpec);
			return;
		}
		setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), widthMeasureSpec),
				getDefaultSize(getSuggestedMinimumHeight(), heightMeasureSpec));
	}

	protected final void setMeasuredDimension(int measuredWidth, int measuredHeight) {
		boolean optical = isLayoutModeOptical(this);
		if (optical != isLayoutModeOptical(parent)) {
			Insets insets = getOpticalInsets();
			int opticalWidth  = insets.left + insets.right;
			int opticalHeight = insets.top  + insets.bottom;

			measuredWidth  += optical ? opticalWidth  : -opticalWidth;
			measuredHeight += optical ? opticalHeight : -opticalHeight;
		}
		setMeasuredDimensionRaw(measuredWidth, measuredHeight);
	}

	private void setMeasuredDimensionRaw(int measuredWidth, int measuredHeight) {
		mMeasuredWidth = measuredWidth;
		mMeasuredHeight = measuredHeight;

		mPrivateFlags |= PFLAG_MEASURED_DIMENSION_SET;
	}

	public static int combineMeasuredStates(int curState, int newState) {
		return curState | newState;
	}

	public static int resolveSize(int size, int measureSpec) {
		return resolveSizeAndState(size, measureSpec, 0) & MEASURED_SIZE_MASK;
	}

	public static int resolveSizeAndState(int size, int measureSpec, int childMeasuredState) {
		final int specMode = MeasureSpec.getMode(measureSpec);
		final int specSize = MeasureSpec.getSize(measureSpec);
		final int result;
		switch (specMode) {
			case MeasureSpec.AT_MOST:
				if (specSize < size) {
					result = specSize | MEASURED_STATE_TOO_SMALL;
				} else {
					result = size;
				}
				break;
			case MeasureSpec.EXACTLY:
				result = specSize;
				break;
			case MeasureSpec.UNSPECIFIED:
			default:
				result = size;
		}
		return result | (childMeasuredState & MEASURED_STATE_MASK);
	}

	public static int getDefaultSize(int size, int measureSpec) {
		int result = size;
		int specMode = MeasureSpec.getMode(measureSpec);
		int specSize = MeasureSpec.getSize(measureSpec);

		switch (specMode) {
		case MeasureSpec.UNSPECIFIED:
			result = size;
			break;
		case MeasureSpec.AT_MOST:
		case MeasureSpec.EXACTLY:
			result = specSize;
			break;
		}
		return result;
	}

	protected int getSuggestedMinimumHeight() {
		return (mBackground == null) ? mMinHeight : Math.max(mMinHeight, mBackground.getMinimumHeight());
	}

	protected int getSuggestedMinimumWidth() {
		return (mBackground == null) ? mMinWidth : Math.max(mMinWidth, mBackground.getMinimumWidth());
	}

	public int getMinimumHeight() {
		return mMinHeight;
	}

	public void setMinimumHeight(int minHeight) {
		mMinHeight = minHeight;
		requestLayout();
	}

	public int getMinimumWidth() {
		return mMinWidth;
	}

	public void setMinimumWidth(int minWidth) {
		mMinWidth = minWidth;
		requestLayout();
	}

	public static class DragShadowBuilder {
		private final WeakReference<View> mView;

		public DragShadowBuilder(View view) {
			mView = new WeakReference<View>(view);
		}

		public DragShadowBuilder() {
			mView = new WeakReference<View>(null);
		}

		final public View getView() {
			return mView.get();
		}

		public void onProvideShadowMetrics(Point outShadowSize, Point outShadowTouchPoint) {
			final View view = mView.get();
			if (view != null) {
				outShadowSize.set(view.getWidth(), view.getHeight());
				outShadowTouchPoint.set(outShadowSize.x / 2, outShadowSize.y / 2);
			} else {
				Log.e(View.VIEW_LOG_TAG, "Asked for drag thumb metrics but no view");
			}
		}

		public void onDrawShadow(Canvas canvas) {
			final View view = mView.get();
			if (view != null) {
				view.draw(canvas);
			} else {
				Log.e(View.VIEW_LOG_TAG, "Asked to draw drag shadow but no view");
			}
		}
	}

	private void checkForLongClick(long delay, float x, float y) {
		if ((mViewFlags & LONG_CLICKABLE) == LONG_CLICKABLE || (mViewFlags & TOOLTIP) == TOOLTIP) {
			mHasPerformedLongPress = false;

			if (mPendingCheckForLongPress == null) {
				mPendingCheckForLongPress = new CheckForLongPress();
			}
			mPendingCheckForLongPress.setAnchor(x, y);
			mPendingCheckForLongPress.rememberWindowAttachCount();
			mPendingCheckForLongPress.rememberPressedState();
			postDelayed(mPendingCheckForLongPress, delay);
		}
	}

	public static View inflate(Context context, int resource, ViewGroup root) {
		LayoutInflater factory = LayoutInflater.from(context);
		return factory.inflate(resource, root);
	}

	public int getOverScrollMode() {
		return mOverScrollMode;
	}

	public void setOverScrollMode(int overScrollMode) {
		if (overScrollMode != OVER_SCROLL_ALWAYS &&
				overScrollMode != OVER_SCROLL_IF_CONTENT_SCROLLS &&
				overScrollMode != OVER_SCROLL_NEVER) {
			throw new IllegalArgumentException("Invalid overscroll mode " + overScrollMode);
		}
		mOverScrollMode = overScrollMode;
	}

	public void setNestedScrollingEnabled(boolean enabled) {
		if (enabled) {
			mPrivateFlags3 |= PFLAG3_NESTED_SCROLLING_ENABLED;
		} else {
			stopNestedScroll();
			mPrivateFlags3 &= ~PFLAG3_NESTED_SCROLLING_ENABLED;
		}
	}

	public boolean isNestedScrollingEnabled() {
		return (mPrivateFlags3 & PFLAG3_NESTED_SCROLLING_ENABLED) ==
				PFLAG3_NESTED_SCROLLING_ENABLED;
	}

	public void stopNestedScroll() {
		if (mNestedScrollingParent != null) {
			mNestedScrollingParent.onStopNestedScroll(this);
			mNestedScrollingParent = null;
		}
	}

	public boolean dispatchNestedScroll(int dxConsumed, int dyConsumed,
			int dxUnconsumed, int dyUnconsumed, int[] offsetInWindow) {
		if (isNestedScrollingEnabled() && mNestedScrollingParent != null) {
			if (dxConsumed != 0 || dyConsumed != 0 || dxUnconsumed != 0 || dyUnconsumed != 0) {
				int startX = 0;
				int startY = 0;
				if (offsetInWindow != null) {
					getLocationInWindow(offsetInWindow);
					startX = offsetInWindow[0];
					startY = offsetInWindow[1];
				}

				mNestedScrollingParent.onNestedScroll(this, dxConsumed, dyConsumed,
						dxUnconsumed, dyUnconsumed);

				if (offsetInWindow != null) {
					getLocationInWindow(offsetInWindow);
					offsetInWindow[0] -= startX;
					offsetInWindow[1] -= startY;
				}
				return true;
			} else if (offsetInWindow != null) {
				offsetInWindow[0] = 0;
				offsetInWindow[1] = 0;
			}
		}
		return false;
	}

	public boolean dispatchNestedPreScroll(int dx, int dy,
			int[] consumed, int[] offsetInWindow) {
		if (isNestedScrollingEnabled() && mNestedScrollingParent != null) {
			if (dx != 0 || dy != 0) {
				int startX = 0;
				int startY = 0;
				if (offsetInWindow != null) {
					getLocationInWindow(offsetInWindow);
					startX = offsetInWindow[0];
					startY = offsetInWindow[1];
				}

				if (consumed == null) {
					if (mTempNestedScrollConsumed == null) {
						mTempNestedScrollConsumed = new int[2];
					}
					consumed = mTempNestedScrollConsumed;
				}
				consumed[0] = 0;
				consumed[1] = 0;
				mNestedScrollingParent.onNestedPreScroll(this, dx, dy, consumed);

				if (offsetInWindow != null) {
					getLocationInWindow(offsetInWindow);
					offsetInWindow[0] -= startX;
					offsetInWindow[1] -= startY;
				}
				return consumed[0] != 0 || consumed[1] != 0;
			} else if (offsetInWindow != null) {
				offsetInWindow[0] = 0;
				offsetInWindow[1] = 0;
			}
		}
		return false;
	}

	public boolean dispatchNestedFling(float velocityX, float velocityY, boolean consumed) {
		if (isNestedScrollingEnabled() && mNestedScrollingParent != null) {
			return mNestedScrollingParent.onNestedFling(this, velocityX, velocityY, consumed);
		}
		return false;
	}

	public boolean dispatchNestedPreFling(float velocityX, float velocityY) {
		if (isNestedScrollingEnabled() && mNestedScrollingParent != null) {
			return mNestedScrollingParent.onNestedPreFling(this, velocityX, velocityY);
		}
		return false;
	}

	public int getRawTextDirection() {
		return (mPrivateFlags2 & PFLAG2_TEXT_DIRECTION_MASK) >> PFLAG2_TEXT_DIRECTION_MASK_SHIFT;
	}

	public void setTextDirection(int textDirection) {
		if (getRawTextDirection() != textDirection) {
			mPrivateFlags2 &= ~PFLAG2_TEXT_DIRECTION_MASK;
			resetResolvedTextDirection();

			mPrivateFlags2 |= ((textDirection << PFLAG2_TEXT_DIRECTION_MASK_SHIFT) & PFLAG2_TEXT_DIRECTION_MASK);

			resolveTextDirection();

			onRtlPropertiesChanged(getLayoutDirection());

			requestLayout();
			invalidate(true);
		}
	}

	public int getTextDirection() {
		return (mPrivateFlags2 & PFLAG2_TEXT_DIRECTION_RESOLVED_MASK) >> PFLAG2_TEXT_DIRECTION_RESOLVED_MASK_SHIFT;
	}

	public boolean resolveTextDirection() {
		mPrivateFlags2 &= ~(PFLAG2_TEXT_DIRECTION_RESOLVED | PFLAG2_TEXT_DIRECTION_RESOLVED_MASK);

		if (hasRtlSupport()) {
			final int textDirection = getRawTextDirection();
			switch(textDirection) {
				case TEXT_DIRECTION_INHERIT:
					if (!canResolveTextDirection()) {
						mPrivateFlags2 |= PFLAG2_TEXT_DIRECTION_RESOLVED_DEFAULT;

						return false;
					}

					try {
						if (!(!(parent instanceof ViewGroup) || ((ViewGroup) parent).isTextDirectionResolved())) {
							mPrivateFlags2 |= PFLAG2_TEXT_DIRECTION_RESOLVED_DEFAULT;

							return false;
						}
					} catch (AbstractMethodError e) {
						Log.e(VIEW_LOG_TAG, parent.getClass().getSimpleName() +
								" does not fully implement ViewParent", e);
						mPrivateFlags2 |= PFLAG2_TEXT_DIRECTION_RESOLVED |
								PFLAG2_TEXT_DIRECTION_RESOLVED_DEFAULT;
						return true;
					}

					int parentResolvedDirection;
					try {
						parentResolvedDirection = (parent instanceof ViewGroup ? ((ViewGroup) parent).getTextDirection() : TEXT_DIRECTION_RESOLVED_DEFAULT);
					} catch (AbstractMethodError e) {
						Log.e(VIEW_LOG_TAG, parent.getClass().getSimpleName() +
								" does not fully implement ViewParent", e);
						parentResolvedDirection = TEXT_DIRECTION_LTR;
					}
					switch (parentResolvedDirection) {
						case TEXT_DIRECTION_FIRST_STRONG:
						case TEXT_DIRECTION_ANY_RTL:
						case TEXT_DIRECTION_LTR:
						case TEXT_DIRECTION_RTL:
						case TEXT_DIRECTION_LOCALE:
						case TEXT_DIRECTION_FIRST_STRONG_LTR:
						case TEXT_DIRECTION_FIRST_STRONG_RTL:
							mPrivateFlags2 |=
									(parentResolvedDirection << PFLAG2_TEXT_DIRECTION_RESOLVED_MASK_SHIFT);
							break;
						default:

							mPrivateFlags2 |= PFLAG2_TEXT_DIRECTION_RESOLVED_DEFAULT;
					}
					break;
				case TEXT_DIRECTION_FIRST_STRONG:
				case TEXT_DIRECTION_ANY_RTL:
				case TEXT_DIRECTION_LTR:
				case TEXT_DIRECTION_RTL:
				case TEXT_DIRECTION_LOCALE:
				case TEXT_DIRECTION_FIRST_STRONG_LTR:
				case TEXT_DIRECTION_FIRST_STRONG_RTL:

					mPrivateFlags2 |= (textDirection << PFLAG2_TEXT_DIRECTION_RESOLVED_MASK_SHIFT);
					break;
				default:

					mPrivateFlags2 |= PFLAG2_TEXT_DIRECTION_RESOLVED_DEFAULT;
			}
		} else {
			mPrivateFlags2 |= PFLAG2_TEXT_DIRECTION_RESOLVED_DEFAULT;
		}

		mPrivateFlags2 |= PFLAG2_TEXT_DIRECTION_RESOLVED;
		return true;
	}

	public boolean canResolveTextDirection() {
		switch (getRawTextDirection()) {
			case TEXT_DIRECTION_INHERIT:
				if (parent != null) {
					try {
						return (!(parent instanceof ViewGroup) || ((ViewGroup) parent).canResolveTextDirection());
					} catch (AbstractMethodError e) {
						Log.e(VIEW_LOG_TAG, parent.getClass().getSimpleName() +
								" does not fully implement ViewParent", e);
					}
				}
				return false;

			default:
				return true;
		}
	}

	public void resetResolvedTextDirection() {
		mPrivateFlags2 &= ~(PFLAG2_TEXT_DIRECTION_RESOLVED | PFLAG2_TEXT_DIRECTION_RESOLVED_MASK);

		mPrivateFlags2 |= PFLAG2_TEXT_DIRECTION_RESOLVED_DEFAULT;
	}

	public boolean isTextDirectionInherited() {
		return (getRawTextDirection() == TEXT_DIRECTION_INHERIT);
	}

	public boolean isTextDirectionResolved() {
		return (mPrivateFlags2 & PFLAG2_TEXT_DIRECTION_RESOLVED) == PFLAG2_TEXT_DIRECTION_RESOLVED;
	}

	public int getRawTextAlignment() {
		return (mPrivateFlags2 & PFLAG2_TEXT_ALIGNMENT_MASK) >> PFLAG2_TEXT_ALIGNMENT_MASK_SHIFT;
	}

	public void setTextAlignment(int textAlignment) {
		if (textAlignment != getRawTextAlignment()) {
			mPrivateFlags2 &= ~PFLAG2_TEXT_ALIGNMENT_MASK;
			resetResolvedTextAlignment();

			mPrivateFlags2 |=
					((textAlignment << PFLAG2_TEXT_ALIGNMENT_MASK_SHIFT) & PFLAG2_TEXT_ALIGNMENT_MASK);

			resolveTextAlignment();

			onRtlPropertiesChanged(getLayoutDirection());

			requestLayout();
			invalidate(true);
		}
	}

	public int getTextAlignment() {
		return (mPrivateFlags2 & PFLAG2_TEXT_ALIGNMENT_RESOLVED_MASK) >>
				PFLAG2_TEXT_ALIGNMENT_RESOLVED_MASK_SHIFT;
	}

	public boolean resolveTextAlignment() {
		boolean resolved = resolveTextAlignmentFlags();
		int alignment = getTextAlignment();
		int sent = alignment == TEXT_ALIGNMENT_CENTER ? 1
				: alignment == TEXT_ALIGNMENT_TEXT_END || alignment == TEXT_ALIGNMENT_VIEW_END ? 2 : 0;
		if (sent != sentTextAlignment) {
			sentTextAlignment = sent;
			native_setTextAlignment(widget, sent);
		}
		return resolved;
	}

	// UI_TEXT_ALIGN_*: start, center, end; gravity alignment goes as start
	private int sentTextAlignment;

	// AOSP resolves it only in an app with supportsRtl; ATL resolves it in every app
	private boolean resolveTextAlignmentFlags() {
		mPrivateFlags2 &= ~(PFLAG2_TEXT_ALIGNMENT_RESOLVED | PFLAG2_TEXT_ALIGNMENT_RESOLVED_MASK);

		final int textAlignment = getRawTextAlignment();
		switch (textAlignment) {
			case TEXT_ALIGNMENT_INHERIT:

				if (!canResolveTextAlignment()) {
					mPrivateFlags2 |= PFLAG2_TEXT_ALIGNMENT_RESOLVED_DEFAULT;

					return false;
				}

				try {
					if (!(!(parent instanceof ViewGroup) || ((ViewGroup) parent).isTextAlignmentResolved())) {
						mPrivateFlags2 |= PFLAG2_TEXT_ALIGNMENT_RESOLVED_DEFAULT;

						return false;
					}
				} catch (AbstractMethodError e) {
					Log.e(VIEW_LOG_TAG, parent.getClass().getSimpleName() +
							" does not fully implement ViewParent", e);
					mPrivateFlags2 |= PFLAG2_TEXT_ALIGNMENT_RESOLVED |
							PFLAG2_TEXT_ALIGNMENT_RESOLVED_DEFAULT;
					return true;
				}

				int parentResolvedTextAlignment;
				try {
					parentResolvedTextAlignment = (parent instanceof ViewGroup ? ((ViewGroup) parent).getTextAlignment() : TEXT_ALIGNMENT_RESOLVED_DEFAULT);
				} catch (AbstractMethodError e) {
					Log.e(VIEW_LOG_TAG, parent.getClass().getSimpleName() +
							" does not fully implement ViewParent", e);
					parentResolvedTextAlignment = TEXT_ALIGNMENT_GRAVITY;
				}
				switch (parentResolvedTextAlignment) {
					case TEXT_ALIGNMENT_GRAVITY:
					case TEXT_ALIGNMENT_TEXT_START:
					case TEXT_ALIGNMENT_TEXT_END:
					case TEXT_ALIGNMENT_CENTER:
					case TEXT_ALIGNMENT_VIEW_START:
					case TEXT_ALIGNMENT_VIEW_END:

						mPrivateFlags2 |=
								(parentResolvedTextAlignment << PFLAG2_TEXT_ALIGNMENT_RESOLVED_MASK_SHIFT);
						break;
					default:

						mPrivateFlags2 |= PFLAG2_TEXT_ALIGNMENT_RESOLVED_DEFAULT;
				}
				break;
			case TEXT_ALIGNMENT_GRAVITY:
			case TEXT_ALIGNMENT_TEXT_START:
			case TEXT_ALIGNMENT_TEXT_END:
			case TEXT_ALIGNMENT_CENTER:
			case TEXT_ALIGNMENT_VIEW_START:
			case TEXT_ALIGNMENT_VIEW_END:

				mPrivateFlags2 |= (textAlignment << PFLAG2_TEXT_ALIGNMENT_RESOLVED_MASK_SHIFT);
				break;
			default:

				mPrivateFlags2 |= PFLAG2_TEXT_ALIGNMENT_RESOLVED_DEFAULT;
		}

		mPrivateFlags2 |= PFLAG2_TEXT_ALIGNMENT_RESOLVED;
		return true;
	}

	public boolean canResolveTextAlignment() {
		switch (getRawTextAlignment()) {
			case TEXT_DIRECTION_INHERIT:
				if (parent != null) {
					try {
						return (!(parent instanceof ViewGroup) || ((ViewGroup) parent).canResolveTextAlignment());
					} catch (AbstractMethodError e) {
						Log.e(VIEW_LOG_TAG, parent.getClass().getSimpleName() +
								" does not fully implement ViewParent", e);
					}
				}
				return false;

			default:
				return true;
		}
	}

	public void resetResolvedTextAlignment() {
		mPrivateFlags2 &= ~(PFLAG2_TEXT_ALIGNMENT_RESOLVED | PFLAG2_TEXT_ALIGNMENT_RESOLVED_MASK);

		mPrivateFlags2 |= PFLAG2_TEXT_ALIGNMENT_RESOLVED_DEFAULT;
	}

	public boolean isTextAlignmentInherited() {
		return (getRawTextAlignment() == TEXT_ALIGNMENT_INHERIT);
	}

	public boolean isTextAlignmentResolved() {
		return (mPrivateFlags2 & PFLAG2_TEXT_ALIGNMENT_RESOLVED) == PFLAG2_TEXT_ALIGNMENT_RESOLVED;
	}

	public static int generateViewId() {
		for (;;) {
			final int result = sNextGeneratedId.get();

			int newValue = result + 1;
			if (newValue > 0x00FFFFFF) newValue = 1;
			if (sNextGeneratedId.compareAndSet(result, newValue)) {
				return result;
			}
		}
	}

	public interface OnCapturedPointerListener {
		boolean onCapturedPointer(View view, MotionEvent event);
	}

	public static final Property<View, Float> X = new FloatProperty<View>("x") {
		@Override
		public void setValue(View object, float value) {
			object.setX(value);
		}

		@Override
		public Float get(View object) {
			return object.getX();
		}
	};

	public static class MeasureSpec {
		private static final int MODE_SHIFT = 30;
		private static final int MODE_MASK  = 0x3 << MODE_SHIFT;

		public @interface MeasureSpecMode {}

		public static final int UNSPECIFIED = 0 << MODE_SHIFT;

		public static final int EXACTLY     = 1 << MODE_SHIFT;

		public static final int AT_MOST     = 2 << MODE_SHIFT;

		public static int makeMeasureSpec(int size,
										  int mode) {
			if (sUseBrokenMakeMeasureSpec) {
				return size + mode;
			} else {
				return (size & ~MODE_MASK) | (mode & MODE_MASK);
			}
		}

		public static int makeSafeMeasureSpec(int size, int mode) {
			if (sUseZeroUnspecifiedMeasureSpec && mode == UNSPECIFIED) {
				return 0;
			}
			return makeMeasureSpec(size, mode);
		}

		public static int getMode(int measureSpec) {
			return (measureSpec & MODE_MASK);
		}

		public static int getSize(int measureSpec) {
			return (measureSpec & ~MODE_MASK);
		}

		static int adjust(int measureSpec, int delta) {
			final int mode = getMode(measureSpec);
			int size = getSize(measureSpec);
			if (mode == UNSPECIFIED) {
				return makeMeasureSpec(size, UNSPECIFIED);
			}
			size += delta;
			if (size < 0) {
				Log.e(VIEW_LOG_TAG, "MeasureSpec.adjust: new size would be negative! (" + size +
						") spec: " + toString(measureSpec) + " delta: " + delta);
				size = 0;
			}
			return makeMeasureSpec(size, mode);
		}

		public static String toString(int measureSpec) {
			int mode = getMode(measureSpec);
			int size = getSize(measureSpec);

			StringBuilder sb = new StringBuilder("MeasureSpec: ");

			if (mode == UNSPECIFIED)
				sb.append("UNSPECIFIED ");
			else if (mode == EXACTLY)
				sb.append("EXACTLY ");
			else if (mode == AT_MOST)
				sb.append("AT_MOST ");
			else
				sb.append(mode).append(" ");

			sb.append(size);
			return sb.toString();
		}
	}

	private final class CheckForLongPress implements Runnable {
		private int mOriginalWindowAttachCount;
		private float mX;
		private float mY;
		private boolean mOriginalPressedState;

		@Override
		public void run() {
			if ((mOriginalPressedState == isPressed()) && (parent != null)
					&& mOriginalWindowAttachCount == mWindowAttachCount) {
				if (performLongClick(mX, mY)) {
					mHasPerformedLongPress = true;
				}
			}
		}

		public void setAnchor(float x, float y) {
			mX = x;
			mY = y;
		}

		public void rememberWindowAttachCount() {
			mOriginalWindowAttachCount = mWindowAttachCount;
		}

		public void rememberPressedState() {
			mOriginalPressedState = isPressed();
		}
	}

	private final class CheckForTap implements Runnable {
		public float x;
		public float y;

		@Override
		public void run() {
			mPrivateFlags &= ~PFLAG_PREPRESSED;
			setPressed(true, x, y);
			final long delay =
					ViewConfiguration.getLongPressTimeout() - ViewConfiguration.getTapTimeout();
			checkForLongClick(delay, x, y);
		}
	}

	private final class PerformClick implements Runnable {
		@Override
		public void run() {
			performClickInternal();
		}
	}

	public final void setTransitionName(String transitionName) {
		mTransitionName = transitionName;
	}

	public String getTransitionName() {
		return mTransitionName;
	}

	public interface OnKeyListener {
		boolean onKey(View v, int keyCode, KeyEvent event);
	}

	public interface OnUnhandledKeyEventListener {
		default boolean onUnhandledKeyEvent(View v, KeyEvent event) {
			return false;
		}
	}

	public interface OnTouchListener {
		boolean onTouch(View v, MotionEvent event);
	}

	public interface OnHoverListener {
		default boolean onHover(View v, MotionEvent event) {
			return false;
		}
	}

	public interface OnGenericMotionListener {
		default boolean onGenericMotion(View v, MotionEvent event) {
			return false;
		}
	}

	public interface OnLongClickListener {
		boolean onLongClick(View v);
	}

	public interface OnDragListener {
	}

	public interface OnFocusChangeListener {
		void onFocusChange(View v, boolean hasFocus);
	}

	public interface OnClickListener {
		void onClick(View v);
	}

	public interface OnContextClickListener {
		boolean onContextClick(View v);
	}

	public interface OnCreateContextMenuListener {
		default void onCreateContextMenu(ContextMenu menu, View v, ContextMenu.ContextMenuInfo menuInfo) {}
	}

	public interface OnSystemUiVisibilityChangeListener {
		public void onSystemUiVisibilityChange(int visibility);
	}

	public interface OnAttachStateChangeListener {
		public void onViewAttachedToWindow(View v);

		public void onViewDetachedFromWindow(View v);
	}

	public interface OnApplyWindowInsetsListener {
		public WindowInsets onApplyWindowInsets(View v, WindowInsets insets);
	}

	private final class UnsetPressedState implements Runnable {
		@Override
		public void run() {
			setPressed(false);
		}
	}

	private static class MatchIdPredicate implements Predicate<View> {
		public int mId;

		@Override
		public boolean test(View view) {
			return (view.id == mId);
		}
	}

	private int getFocusableAttribute(TypedArray attributes) {
		TypedValue val = new TypedValue();
		if (attributes.getValue(com.android.internal.R.styleable.View_focusable, val)) {
			if (val.type == TypedValue.TYPE_INT_BOOLEAN) {
				return (val.data == 0 ? NOT_FOCUSABLE : FOCUSABLE);
			} else {
				return val.data;
			}
		} else {
			return FOCUSABLE_AUTO;
		}
	}

	boolean onUnhandledKeyEvent(KeyEvent event) {
		if (mListenerInfo != null && mListenerInfo.mUnhandledKeyListeners != null) {
			for (int i = mListenerInfo.mUnhandledKeyListeners.size() - 1; i >= 0; --i) {
				if (mListenerInfo.mUnhandledKeyListeners.get(i).onUnhandledKeyEvent(this, event)) {
					return true;
				}
			}
		}
		return false;
	}

	boolean hasUnhandledKeyListener() {
		return (mListenerInfo != null && mListenerInfo.mUnhandledKeyListeners != null
				&& !mListenerInfo.mUnhandledKeyListeners.isEmpty());
	}
	public static final String AUTOFILL_HINT_EMAIL_ADDRESS = "emailAddress";

	public static final String AUTOFILL_HINT_NAME = "name";

	public static final String AUTOFILL_HINT_USERNAME = "username";

	public static final String AUTOFILL_HINT_PASSWORD = "password";

	public static final String AUTOFILL_HINT_PHONE = "phone";

	public static final String AUTOFILL_HINT_POSTAL_ADDRESS = "postalAddress";

	public static final String AUTOFILL_HINT_POSTAL_CODE = "postalCode";

	public static final String AUTOFILL_HINT_CREDIT_CARD_NUMBER = "creditCardNumber";

	public static final String AUTOFILL_HINT_CREDIT_CARD_SECURITY_CODE = "creditCardSecurityCode";

	public static final String AUTOFILL_HINT_CREDIT_CARD_EXPIRATION_DATE =
			"creditCardExpirationDate";

	public static final String AUTOFILL_HINT_CREDIT_CARD_EXPIRATION_MONTH =
			"creditCardExpirationMonth";

	public static final String AUTOFILL_HINT_CREDIT_CARD_EXPIRATION_YEAR =
			"creditCardExpirationYear";

	public static final String AUTOFILL_HINT_CREDIT_CARD_EXPIRATION_DAY = "creditCardExpirationDay";

	public static final int IMPORTANT_FOR_ACCESSIBILITY_NO = 0x00000002;

	public static final int IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS = 0x00000004;

	public static final int ACCESSIBILITY_LIVE_REGION_POLITE = 0x00000001;

	public static final int ACCESSIBILITY_LIVE_REGION_ASSERTIVE = 0x00000002;

	public static final int SYSTEM_UI_FLAG_VISIBLE = 0;

	public static final int SYSTEM_UI_FLAG_LOW_PROFILE = 0x00000001;

	public static final int SYSTEM_UI_FLAG_HIDE_NAVIGATION = 0x00000002;

	public static final int SYSTEM_UI_FLAG_FULLSCREEN = 0x00000004;

	public static final int SYSTEM_UI_FLAG_LAYOUT_STABLE = 0x00000100;

	public static final int SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION = 0x00000200;

	public static final int SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN = 0x00000400;

	public static final int SYSTEM_UI_FLAG_IMMERSIVE = 0x00000800;

	public static final int SYSTEM_UI_FLAG_IMMERSIVE_STICKY = 0x00001000;

	public static final int SYSTEM_UI_FLAG_LIGHT_STATUS_BAR = 0x00002000;

	public static final int SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR = 0x00000010;

	@Deprecated
	public static final int STATUS_BAR_HIDDEN = SYSTEM_UI_FLAG_LOW_PROFILE;

	@Deprecated
	public static final int STATUS_BAR_VISIBLE = SYSTEM_UI_FLAG_VISIBLE;

	public static final int SYSTEM_UI_LAYOUT_FLAGS =
			SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
			| SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;

	public static final int SCREEN_STATE_OFF = 0x0;

	public static final int SCREEN_STATE_ON = 0x1;

	public static final int SCROLL_AXIS_NONE = 0;

	public static final int SCROLL_AXIS_HORIZONTAL = 1 << 0;

	public static final int SCROLL_AXIS_VERTICAL = 1 << 1;

	public static final int DRAG_FLAG_GLOBAL = 1 << 8;

	public static final int DRAG_FLAG_GLOBAL_URI_READ = 1;

	public static final int DRAG_FLAG_GLOBAL_URI_WRITE = 2;

	public static final int DRAG_FLAG_GLOBAL_PERSISTABLE_URI_PERMISSION = 0x40;

	public static final int DRAG_FLAG_GLOBAL_PREFIX_URI_PERMISSION = 0x80;

	public static final int DRAG_FLAG_OPAQUE = 1 << 9;

	// ATL's names for AOSP's mID, mParent, mLayoutParams and mPadding*: subclasses and Window.java
	// write them directly
	public int id = NO_ID;
	public ViewParent parent;
	protected ViewGroup.LayoutParams layout_params;
	protected int paddingLeft;
	protected int paddingTop;
	protected int paddingRight;
	protected int paddingBottom;

	public static final String DEBUG_LAYOUT_PROPERTY = "debug.layout";

	/** @hide the toolkit's node (struct ui_view *) */
	public long widget;
	public AttributeSet attrs;
	// set by Window on the root it shows
	Window decor_window;
	boolean attachedToWindow;
	// false: onMeasure asks the toolkit (native_measure) for the size of what the node shows
	protected boolean haveCustomMeasure = true;

	// android_view_View.c reads these two when it places the node
	private float translationX;
	private float translationY;

	private float translationZ;
	private float elevation;
	private float rotation;
	private float rotationX;
	private float rotationY;
	private float scaleX = 1;
	private float scaleY = 1;
	private float pivotX;
	private float pivotY;
	private boolean pivotSet;
	private float cameraDistance;
	private float alpha = 1;
	private float transitionAlpha = 1;
	private Matrix matrix;
	private Matrix inverseMatrix;

	private ViewTreeObserver mFloatingTreeObserver;
	private Handler detachedHandler;
	private AccessibilityDelegate mAccessibilityDelegate;
	private int mImportantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO;
	private int mImportantForAutofill = IMPORTANT_FOR_AUTOFILL_AUTO;
	private int mAccessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_NONE;
	private int mAccessibilityTraversalBeforeId = NO_ID;
	private boolean mAccessibilityHeading;
	private int mLayerType = LAYER_TYPE_NONE;
	Rect mClipBounds;
	private boolean mClipToOutline;
	private PointerIcon mPointerIcon;
	private Animation mCurrentAnimation;
	private CharSequence mTooltipText;
	private boolean mDrawingCacheEnabled;
	private ViewTranslationCallback mViewTranslationCallback;
	private WindowInsetsAnimation.Callback mWindowInsetsAnimationCallback;

	public static final Property<View, Float> ALPHA = new FloatProperty<View>("alpha") {
		@Override
		public void setValue(View object, float value) {
			object.setAlpha(value);
		}

		@Override
		public Float get(View object) {
			return object.getAlpha();
		}
	};

	public static final Property<View, Float> TRANSLATION_X = new FloatProperty<View>("translationX") {
		@Override
		public void setValue(View object, float value) {
			object.setTranslationX(value);
		}

		@Override
		public Float get(View object) {
			return object.getTranslationX();
		}
	};

	public static final Property<View, Float> TRANSLATION_Y = new FloatProperty<View>("translationY") {
		@Override
		public void setValue(View object, float value) {
			object.setTranslationY(value);
		}

		@Override
		public Float get(View object) {
			return object.getTranslationY();
		}
	};

	public static final Property<View, Float> TRANSLATION_Z = new FloatProperty<View>("translationZ") {
		@Override
		public void setValue(View object, float value) {
			object.setTranslationZ(value);
		}

		@Override
		public Float get(View object) {
			return object.getTranslationZ();
		}
	};

	public static final Property<View, Float> Y = new FloatProperty<View>("y") {
		@Override
		public void setValue(View object, float value) {
			object.setY(value);
		}

		@Override
		public Float get(View object) {
			return object.getY();
		}
	};

	public static final Property<View, Float> Z = new FloatProperty<View>("z") {
		@Override
		public void setValue(View object, float value) {
			object.setZ(value);
		}

		@Override
		public Float get(View object) {
			return object.getZ();
		}
	};

	public static final Property<View, Float> ROTATION = new FloatProperty<View>("rotation") {
		@Override
		public void setValue(View object, float value) {
			object.setRotation(value);
		}

		@Override
		public Float get(View object) {
			return object.getRotation();
		}
	};

	public static final Property<View, Float> ROTATION_X = new FloatProperty<View>("rotationX") {
		@Override
		public void setValue(View object, float value) {
			object.setRotationX(value);
		}

		@Override
		public Float get(View object) {
			return object.getRotationX();
		}
	};

	public static final Property<View, Float> ROTATION_Y = new FloatProperty<View>("rotationY") {
		@Override
		public void setValue(View object, float value) {
			object.setRotationY(value);
		}

		@Override
		public Float get(View object) {
			return object.getRotationY();
		}
	};

	public static final Property<View, Float> SCALE_X = new FloatProperty<View>("scaleX") {
		@Override
		public void setValue(View object, float value) {
			object.setScaleX(value);
		}

		@Override
		public Float get(View object) {
			return object.getScaleX();
		}
	};

	public static final Property<View, Float> SCALE_Y = new FloatProperty<View>("scaleY") {
		@Override
		public void setValue(View object, float value) {
			object.setScaleY(value);
		}

		@Override
		public Float get(View object) {
			return object.getScaleY();
		}
	};

	// AOSP's AttachInfo, what of it ATL has: one per attached tree, shared by its views
	static final class AttachInfo {
		final View mRootView;
		final Window mWindow;
		final Handler mHandler;
		final ViewTreeObserver mTreeObserver;
		final KeyEvent.DispatcherState mKeyDispatchState;
		final WindowId mWindowId = new WindowId();
		int mWindowVisibility;
		// nothing reports a window's focus loss yet, so attached views are window-focused
		boolean mHasWindowFocus = true;
		boolean mViewVisibilityChanged;
		final ArrayList<View> mScrollContainers = new ArrayList<View>();
		final Rect mTmpInvalRect = new Rect();
		final RectF mTmpTransformRect = new RectF();
		final float[] mTmpTransformLocation = new float[2];
		final int[] mTmpLocation = new int[2];
		final Point mPoint = new Point();
		final Outline mTmpOutline = new Outline();

		AttachInfo(View root) {
			mRootView = root;
			mWindow = root.decor_window;
			Looper looper = Looper.myLooper();
			mHandler = new Handler(looper != null ? looper : root.mContext.getMainLooper());
			if (mWindow != null) {
				if (mWindow.view_tree_observer == null)
					mWindow.view_tree_observer = new ViewTreeObserver(mWindow);
				mTreeObserver = mWindow.view_tree_observer;
				mKeyDispatchState = mWindow.key_dispatcher_state;
				mWindowVisibility = mWindow.atlDrawn() ? VISIBLE : GONE;
			} else {
				mTreeObserver = new ViewTreeObserver(null);
				mKeyDispatchState = new KeyEvent.DispatcherState();
				mWindowVisibility = VISIBLE;
			}
		}
	}

	private static class ScrollabilityCache {
		int fadingEdgeLength;
		int scrollBarDefaultDelayBeforeFade;

		ScrollabilityCache(ViewConfiguration configuration) {
			fadingEdgeLength = configuration.getScaledFadingEdgeLength();
			scrollBarDefaultDelayBeforeFade = ViewConfiguration.getScrollDefaultDelay();
		}
	}

	public static class AccessibilityDelegate {
		public void sendAccessibilityEvent(View host, int eventType) {}
	}

	public static class BaseSavedState extends AbsSavedState {
		public BaseSavedState() {}
	}

	@Override
	protected void finalize() throws Throwable {
		try {
			native_destructor(widget);
		} finally {
			super.finalize();
		}
	}

	// AOSP constants ATL's Resources and InputDevice lack
	private static final int ID_NULL = 0;
	static final int SOURCE_MOUSE = 0x00002002;

	// ---- toolkit natives

	protected native long native_constructor(Context context, AttributeSet attrs);
	protected native void native_destructor(long widget);
	public native void native_setLayoutParams(long widget, int width, int height, int leftMargin, int topMargin, int rightMargin, int bottomMargin);
	protected native void native_measure(long widget, int widthMeasureSpec, int heightMeasureSpec);
	protected native void native_layout(long widget, int left, int top, int right, int bottom, boolean relayout);
	protected native void native_requestLayout(long widget);
	protected native void native_setBackgroundDrawable(long widget, long paintable);
	protected native void native_setBackgroundColor(long widget, int color);
	private native void native_setTextAlignment(long widget, int alignment);
	protected native boolean native_drawBackground(long widget, long canvas);
	protected native boolean native_drawContent(long widget, long canvas);
	protected native void native_setFocused(long widget, boolean focused);
	protected native void native_scrollTo(long widget, int x, int y, boolean animated);
	private static native void nativeInvalidate(long widget);
	native void native_setVisibility(long widget, int visibility, float alpha, boolean enabled);
	public native void native_setPadding(long widget, int left, int top, int right, int bottom);
	public native void getWindowVisibleDisplayFrame(Rect outRect);

	// a ViewGroup's toolkit draws its children
	protected void native_drawChildren(long widget, long canvas) {}

	// ---- layout entries of the toolkits

	// the toolkit gave this node a size: a root takes it whole, a child keeps Java's position
	private void layoutInternal(int width, int height) {
		if (!(parent instanceof View)) {
			if (getMeasuredWidth() != width || getMeasuredHeight() != height || isLayoutRequested())
				measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
			layoutFrame(0, 0, width, height);
			if (decor_window != null)
				decor_window.atlLaidOut();
		} else if (isLayoutRequested() || (mPrivateFlags3 & PFLAG3_IS_LAID_OUT) == 0
				|| mRight - mLeft != width || mBottom - mTop != height) {
			layoutFrame(mLeft, mTop, mLeft + width, mTop + height);
		}
	}

	// a ViewGroup's hook after its onLayout: children nobody laid out keep their frames
	void layoutPendingChildren() {}

	// the toolkit's offset of a scroll node; Java's own offset echoing back changes nothing
	private void atlScrolled(int x, int y) {
		if (x == mScrollX && y == mScrollY)
			return;
		int oldX = mScrollX;
		int oldY = mScrollY;
		mScrollX = x;
		mScrollY = y;
		scrollChanged(oldX, oldY);
	}

	/** @hide animated: only the toolkit moves, and atlScrolled reports each offset it reaches */
	protected final void atlScrollTo(int x, int y, boolean animated) {
		// a view in no window has nothing to animate: Java scrolls it at once
		if (animated && mAttachInfo != null)
			native_scrollTo(widget, x, y, true);
		else
			scrollTo(x, y);
	}

	private void scrollChanged(int oldX, int oldY) {
		onScrollChanged(mScrollX, mScrollY, oldX, oldY);
		if (mAttachInfo != null) {
			mAttachInfo.mTreeObserver.dispatchOnScrollChanged();
			if (mAttachInfo.mWindow != null)
				mAttachInfo.mWindow.updateExclusion();
		}
		invalidate();
	}

	// records' draw of this node: the canvas handle lives for this call only
	private void atlDraw(long canvasHandle) {
		ATLCanvas canvas = new ATLCanvas(canvasHandle, getWidth(), getHeight());
		try {
			draw(canvas);
		} finally {
			canvas.handle = 0;
		}
	}

	// GTK's frame clock: a native widget inside may have changed
	private void propagateInvalidation() {
		mPrivateFlags |= PFLAG_INVALIDATED;
		mPrivateFlags &= ~PFLAG_DRAWING_CACHE_VALID;
	}

	/** @hide */
	public void atlToolkitRefocus() {
		if (isFocused())
			native_setFocused(widget, true);
	}

	public void internalSetDefaultMeasureSpec(int widthMeasureSpec, int heightMeasureSpec) {
		setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), widthMeasureSpec),
				getDefaultSize(getSuggestedMinimumHeight(), heightMeasureSpec));
	}

	/** @hide size within the spec, at least minimum */
	protected static int atlAtLeast(int size, int minimum, int measureSpec) {
		return resolveSize(Math.max(size, minimum), measureSpec);
	}

	public void setGravity(int gravity) {}

	/** @hide */
	public String getIdName() {
		if (id == NO_ID || mResources == null)
			return "";
		try {
			return mResources.getResourceName(id);
		} catch (Resources.NotFoundException e) {
			return "0x" + Integer.toHexString(id);
		}
	}

	/** @hide the GTK inspector's: this class and its superclasses, most derived first */
	public String getAllSuperClasses() {
		StringBuilder names = new StringBuilder();
		for (Class<?> cls = getClass(); cls != null; cls = cls.getSuperclass()) {
			if (names.length() > 0)
				names.append(", ");
			names.append(cls.getCanonicalName());
		}
		return names.toString();
	}

	public ViewGroup.LayoutParams getLayoutParams() {
		return layout_params;
	}

	public void setLayoutParams(ViewGroup.LayoutParams params) {
		if (params == null)
			throw new NullPointerException("Layout parameters cannot be null");
		layout_params = params;
		resolveLayoutParams();
		if (parent instanceof ViewGroup)
			((ViewGroup) parent).onSetLayoutParams(this, params);
		sendLayoutParams();
		requestLayout();
	}

	void sendLayoutParams() {
		final ViewGroup.LayoutParams params = layout_params;
		if (params == null)
			return;
		if (params instanceof ViewGroup.MarginLayoutParams) {
			final ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) params;
			native_setLayoutParams(widget, params.width, params.height,
					margins.leftMargin, margins.topMargin, margins.rightMargin, margins.bottomMargin);
		} else {
			native_setLayoutParams(widget, params.width, params.height, 0, 0, 0, 0);
		}
	}

	// ---- attach

	private Window atlWindow() {
		if (mAttachInfo != null)
			return mAttachInfo.mWindow;
		View view = this;
		while (view.parent instanceof View)
			view = (View) view.parent;
		return view.decor_window;
	}

	// a second attach or detach does nothing: activity.c, Window, Dialog and Spinner all call these
	public void dispatchAttachedToWindow() {
		if (mAttachInfo != null)
			return;
		AttachInfo info = parent instanceof View ? ((View) parent).mAttachInfo : null;
		if (info == null)
			info = new AttachInfo(this);
		mAttachInfo = info;
		attachedToWindow = true;
		mWindowAttachCount++;
		mPrivateFlags |= PFLAG_DRAWABLE_STATE_DIRTY;
		if (mFloatingTreeObserver != null) {
			info.mTreeObserver.merge(mFloatingTreeObserver);
			mFloatingTreeObserver = null;
		}
		if ((mPrivateFlags & PFLAG_SCROLL_CONTAINER) != 0) {
			info.mScrollContainers.add(this);
			mPrivateFlags |= PFLAG_SCROLL_CONTAINER_ADDED;
		}
		onAttachedToWindow();

		ListenerInfo li = mListenerInfo;
		final CopyOnWriteArrayList<OnAttachStateChangeListener> listeners =
				li != null ? li.mOnAttachStateChangeListeners : null;
		if (listeners != null && listeners.size() > 0) {
			for (OnAttachStateChangeListener listener : listeners)
				listener.onViewAttachedToWindow(this);
		}

		int vis = info.mWindowVisibility;
		if (vis != GONE) {
			onWindowVisibilityChanged(vis);
			if (isShown())
				onVisibilityAggregated(vis == VISIBLE);
		}
		onVisibilityChanged(this, getVisibility());
		if ((mPrivateFlags & PFLAG_DRAWABLE_STATE_DIRTY) != 0)
			refreshDrawableState();

		if (info.mWindow != null) {
			if ((mViewFlags & KEEP_SCREEN_ON) != 0)
				info.mWindow.viewKeepsScreenOn(true);
			if (!getSystemGestureExclusionRects().isEmpty())
				info.mWindow.exclusionViewChanged(this, true);
		}
	}

	public void dispatchDetachedFromWindow() {
		AttachInfo info = mAttachInfo;
		if (info == null)
			return;
		int vis = info.mWindowVisibility;
		if (vis != GONE) {
			onWindowVisibilityChanged(GONE);
			if (isShown())
				onVisibilityAggregated(false);
		}
		if (info.mWindow != null) {
			if ((mViewFlags & KEEP_SCREEN_ON) != 0)
				info.mWindow.viewKeepsScreenOn(false);
			if (!getSystemGestureExclusionRects().isEmpty())
				info.mWindow.exclusionViewChanged(this, false);
		}

		onDetachedFromWindow();
		mPrivateFlags &= ~PFLAG_CANCEL_NEXT_UP_EVENT;
		mPrivateFlags3 &= ~PFLAG3_IS_LAID_OUT;
		mPrivateFlags3 &= ~PFLAG3_TEMPORARY_DETACH;
		removeUnsetPressCallback();
		removeLongPressCallback();
		removePerformClickCallback();
		stopNestedScroll();
		jumpDrawablesToCurrentState();
		mCurrentAnimation = null;

		ListenerInfo li = mListenerInfo;
		final CopyOnWriteArrayList<OnAttachStateChangeListener> listeners =
				li != null ? li.mOnAttachStateChangeListeners : null;
		if (listeners != null && listeners.size() > 0) {
			for (OnAttachStateChangeListener listener : listeners)
				listener.onViewDetachedFromWindow(this);
		}

		if ((mPrivateFlags & PFLAG_SCROLL_CONTAINER_ADDED) != 0) {
			info.mScrollContainers.remove(this);
			mPrivateFlags &= ~PFLAG_SCROLL_CONTAINER_ADDED;
		}
		mAttachInfo = null;
		attachedToWindow = false;
	}

	public void dispatchWindowFocusChanged(boolean hasFocus) {
		if (mAttachInfo != null && mAttachInfo.mRootView == this)
			mAttachInfo.mHasWindowFocus = hasFocus;
		onWindowFocusChanged(hasFocus);
	}

	public void onVisibilityAggregated(boolean isVisible) {
		final Drawable dr = mBackground;
		if (dr != null && isVisible != dr.isVisible())
			dr.setVisible(isVisible, false);
		final Drawable fg = mForegroundInfo != null ? mForegroundInfo.mDrawable : null;
		if (fg != null && isVisible != fg.isVisible())
			fg.setVisible(isVisible, false);
	}

	public ViewTreeObserver getViewTreeObserver() {
		if (mAttachInfo != null)
			return mAttachInfo.mTreeObserver;
		if (mFloatingTreeObserver == null)
			mFloatingTreeObserver = new ViewTreeObserver(null);
		return mFloatingTreeObserver;
	}

	public KeyEvent.DispatcherState getKeyDispatcherState() {
		return mAttachInfo != null ? mAttachInfo.mKeyDispatchState : null;
	}

	public boolean isInTouchMode() {
		return ATLInput.isInTouchMode(mContext);
	}

	public final boolean requestFocusFromTouch() {
		if (isInTouchMode())
			ATLInput.ensureTouchMode(false, getRootView());
		return requestFocus(View.FOCUS_DOWN);
	}

	public boolean isInLayout() {
		return false;
	}

	public boolean hasWindowFocus() {
		return mAttachInfo != null && mAttachInfo.mHasWindowFocus;
	}

	public int getWindowVisibility() {
		return mAttachInfo != null ? mAttachInfo.mWindowVisibility : GONE;
	}

	public IBinder getWindowToken() {
		Window window = mAttachInfo != null ? mAttachInfo.mWindow : null;
		return window != null ? window.token : null;
	}

	public IBinder getApplicationWindowToken() {
		Window window = mAttachInfo != null ? mAttachInfo.mWindow : null;
		while (window != null && window.atlPanelParent() != null)
			window = window.atlPanelParent();
		return window != null ? window.token : null;
	}

	public Display getDisplay() {
		if (mAttachInfo == null)
			return null;
		return ((WindowManager) mContext.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay();
	}

	public WindowId getWindowId() {
		return mAttachInfo != null ? mAttachInfo.mWindowId : null;
	}

	public View getRootView() {
		if (mAttachInfo != null)
			return mAttachInfo.mRootView;
		View view = this;
		while (view.parent instanceof View)
			view = (View) view.parent;
		return view;
	}

	public WindowInsetsController getWindowInsetsController() {
		Window window = atlWindow();
		return window != null ? window.getInsetsController() : null;
	}

	public boolean isHardwareAccelerated() {
		return false;
	}

	// ---- posts

	public Handler getHandler() {
		return mAttachInfo != null ? mAttachInfo.mHandler : null;
	}

	public boolean post(Runnable action) {
		return postDelayed(action, 0);
	}

	// a view in no window runs its posts on the main thread as they come, not on attach as AOSP's
	// does: ATL's touch and click paths rely on it for views no window holds
	public boolean postDelayed(Runnable action, long delayMillis) {
		if (mAttachInfo != null)
			return mAttachInfo.mHandler.postDelayed(action, delayMillis);
		if (detachedHandler == null)
			detachedHandler = new Handler(mContext.getMainLooper());
		return detachedHandler.postDelayed(action, delayMillis);
	}

	public void postOnAnimation(Runnable action) {
		postDelayed(action, 0);
	}

	public void postOnAnimationDelayed(Runnable action, long delayMillis) {
		postDelayed(action, delayMillis);
	}

	public boolean removeCallbacks(Runnable action) {
		if (action != null) {
			if (mAttachInfo != null)
				mAttachInfo.mHandler.removeCallbacks(action);
			if (detachedHandler != null)
				detachedHandler.removeCallbacks(action);
		}
		return true;
	}

	@Override
	public void scheduleDrawable(Drawable who, Runnable what, long when) {
		if (verifyDrawable(who) && what != null)
			postDelayed(what, when - SystemClock.uptimeMillis());
	}

	@Override
	public void unscheduleDrawable(Drawable who, Runnable what) {
		if (verifyDrawable(who) && what != null)
			removeCallbacks(what);
	}

	public void unscheduleDrawable(Drawable who) {}

	public void cancelPendingInputEvents() {}

	public void onCancelPendingInputEvents() {}

	// ---- invalidation

	public void invalidate() {
		invalidate(true);
	}

	public void invalidate(boolean invalidateCache) {
		mPrivateFlags |= PFLAG_DIRTY | PFLAG_INVALIDATED;
		if (invalidateCache)
			mPrivateFlags &= ~PFLAG_DRAWING_CACHE_VALID;
		nativeInvalidate(widget);
	}

	public void invalidate(Rect dirty) {
		invalidate(true);
	}

	public void invalidate(int l, int t, int r, int b) {
		invalidate(true);
	}

	void invalidateViewProperty(boolean invalidateParent, boolean forceRedraw) {
		invalidate(false);
	}

	protected void invalidateParentCaches() {}

	protected void invalidateParentIfNeeded() {}

	private final Runnable invalidator = new Runnable() {
		@Override
		public void run() {
			invalidate();
		}
	};

	public void postInvalidate() {
		postInvalidateDelayed(0);
	}

	public void postInvalidate(int left, int top, int right, int bottom) {
		postInvalidateDelayed(0);
	}

	public void postInvalidateDelayed(long delayMilliseconds) {
		if (mAttachInfo != null)
			mAttachInfo.mHandler.postDelayed(invalidator, delayMilliseconds);
	}

	public void postInvalidateDelayed(long delayMilliseconds, int left, int top, int right, int bottom) {
		postInvalidateDelayed(delayMilliseconds);
	}

	public void postInvalidateOnAnimation() {
		postInvalidateDelayed(0);
	}

	public void postInvalidateOnAnimation(int left, int top, int right, int bottom) {
		postInvalidateDelayed(0);
	}

	// ---- draw

	public void draw(Canvas canvas) {
		final int saveCount = canvas.getSaveCount();
		try {
			drawLayers(canvas);
		} catch (IllegalArgumentException e) {
			// some apps' views throw this while drawing (Android would crash): log it and go on with the frame
			Log.w(VIEW_LOG_TAG, "draw of " + this + " failed", e);
			canvas.restoreToCount(saveCount);
		}
	}

	// AOSP's order: background, content, children, foreground. On a toolkit pass (an ATLCanvas) the
	// toolkit may already show the background and content: Java draws only what it declines.
	private void drawLayers(Canvas canvas) {
		mPrivateFlags = (mPrivateFlags & ~PFLAG_DIRTY_MASK) | PFLAG_DRAWN;
		final long handle = canvas instanceof ATLCanvas ? canvas.atlHandle() : 0;
		final boolean toolkit = canvas instanceof ATLCanvas;
		if (!toolkit || !native_drawBackground(widget, handle))
			drawBackground(canvas, toolkit);
		onDraw(canvas);
		dispatchDraw(canvas);
		onDrawForeground(canvas);
	}

	/** @hide a toolkit node's own content: drawn here when the toolkit doesn't, or on another canvas */
	protected void atlDrawContent(Canvas canvas) {}

	private void drawBackground(Canvas canvas, boolean toolkit) {
		final Drawable background = mBackground;
		// a toolkit shows a ColorDrawable background itself (native_setBackgroundColor)
		if (background == null || (toolkit && background instanceof ColorDrawable))
			return;
		if (mBackgroundSizeChanged) {
			background.setBounds(0, 0, mRight - mLeft, mBottom - mTop);
			mBackgroundSizeChanged = false;
		}
		if ((mScrollX | mScrollY) == 0) {
			background.draw(canvas);
		} else {
			canvas.translate(mScrollX, mScrollY);
			background.draw(canvas);
			canvas.translate(-mScrollX, -mScrollY);
		}
	}

	public long getDrawingTime() {
		return SystemClock.uptimeMillis();
	}

	public void buildDrawingCache() {}

	public void buildDrawingCache(boolean autoScale) {}

	public Bitmap getDrawingCache() {
		return null;
	}

	public Bitmap getDrawingCache(boolean autoScale) {
		return null;
	}

	public void destroyDrawingCache() {}

	public void setDrawingCacheEnabled(boolean enabled) {
		mDrawingCacheEnabled = enabled;
	}

	public boolean isDrawingCacheEnabled() {
		return mDrawingCacheEnabled;
	}

	public ViewOverlay getOverlay() {
		if (mOverlay == null)
			mOverlay = new ViewOverlay();
		return mOverlay;
	}

	public void setLayerType(int layerType, Paint paint) {
		mLayerType = layerType;
	}

	public int getLayerType() {
		return mLayerType;
	}

	public void setForceDarkAllowed(boolean allow) {}

	public boolean isShowingLayoutBounds() {
		return false;
	}

	public void setOutlineProvider(ViewOutlineProvider provider) {
		mOutlineProvider = provider;
	}

	public ViewOutlineProvider getOutlineProvider() {
		return mOutlineProvider;
	}

	public void invalidateOutline() {}

	private void rebuildOutline() {}

	public void setClipToOutline(boolean clipToOutline) {
		mClipToOutline = clipToOutline;
	}

	public final boolean getClipToOutline() {
		return mClipToOutline;
	}

	public void setClipBounds(Rect clipBounds) {
		mClipBounds = clipBounds != null ? new Rect(clipBounds) : null;
		invalidate();
	}

	public Rect getClipBounds() {
		return mClipBounds != null ? new Rect(mClipBounds) : null;
	}

	public void setStateListAnimator(StateListAnimator stateListAnimator) {
		mStateListAnimator = stateListAnimator;
	}

	public StateListAnimator getStateListAnimator() {
		return mStateListAnimator;
	}

	public void setPointerIcon(PointerIcon pointerIcon) {
		mPointerIcon = pointerIcon;
	}

	public PointerIcon getPointerIcon() {
		return mPointerIcon;
	}

	public void setTooltipText(CharSequence tooltipText) {
		mTooltipText = tooltipText;
	}

	public CharSequence getTooltipText() {
		return mTooltipText;
	}

	public void setDefaultFocusHighlightEnabled(boolean defaultFocusHighlightEnabled) {
		mDefaultFocusHighlightEnabled = defaultFocusHighlightEnabled;
	}

	// ---- animation

	public ViewPropertyAnimator animate() {
		return new ViewPropertyAnimator(this);
	}

	public void startAnimation(Animation animation) {
		animation.setStartTime(Animation.START_ON_FIRST_FRAME);
		setAnimation(animation);
		invalidate();
		removeCallbacks(animationClock);
		post(animationClock);
	}

	// no toolkit draws a View animation; its clock still runs, so its listeners hear start and end
	private final Runnable animationClock = new Runnable() {
		private final Transformation transformation = new Transformation();

		@Override
		public void run() {
			final Animation animation = mCurrentAnimation;
			if (animation == null)
				return;
			if (!animation.isInitialized()) {
				final View group = parent instanceof View ? (View) parent : View.this;
				animation.initialize(getWidth(), getHeight(), group.getWidth(), group.getHeight());
				onAnimationStart();
			}
			if (animation.getTransformation(AnimationUtils.currentAnimationTimeMillis(), transformation)) {
				postDelayed(this, 16);
			} else if (mCurrentAnimation == animation) {
				if (!animation.getFillAfter())
					mCurrentAnimation = null;
				onAnimationEnd();
			}
		}
	};

	public void clearAnimation() {
		if (mCurrentAnimation != null)
			mCurrentAnimation.detach();
		mCurrentAnimation = null;
	}

	public void setAnimation(Animation animation) {
		mCurrentAnimation = animation;
	}

	public Animation getAnimation() {
		return mCurrentAnimation;
	}

	protected void onAnimationStart() {}

	protected void onAnimationEnd() {}

	// ---- transforms: kept here; the toolkits place a node at its frame plus its translation

	public float getTranslationX() {
		return translationX;
	}

	public void setTranslationX(float translationX) {
		if (this.translationX != translationX) {
			this.translationX = translationX;
			transformChanged(true);
		}
	}

	public float getTranslationY() {
		return translationY;
	}

	public void setTranslationY(float translationY) {
		if (this.translationY != translationY) {
			this.translationY = translationY;
			transformChanged(true);
		}
	}

	public float getTranslationZ() {
		return translationZ;
	}

	public void setTranslationZ(float translationZ) {
		if (this.translationZ != translationZ) {
			this.translationZ = translationZ;
			invalidate();
		}
	}

	public float getElevation() {
		return elevation;
	}

	public void setElevation(float elevation) {
		if (this.elevation != elevation) {
			this.elevation = elevation;
			invalidate();
		}
	}

	public float getZ() {
		return elevation + translationZ;
	}

	public void setZ(float z) {
		setTranslationZ(z - elevation);
	}

	public float getX() {
		return mLeft + translationX;
	}

	public void setX(float x) {
		setTranslationX(x - mLeft);
	}

	public float getY() {
		return mTop + translationY;
	}

	public void setY(float y) {
		setTranslationY(y - mTop);
	}

	public float getRotation() {
		return rotation;
	}

	public void setRotation(float rotation) {
		if (this.rotation != rotation) {
			this.rotation = rotation;
			transformChanged(false);
		}
	}

	public float getRotationX() {
		return rotationX;
	}

	public void setRotationX(float rotationX) {
		if (this.rotationX != rotationX) {
			this.rotationX = rotationX;
			transformChanged(false);
		}
	}

	public float getRotationY() {
		return rotationY;
	}

	public void setRotationY(float rotationY) {
		if (this.rotationY != rotationY) {
			this.rotationY = rotationY;
			transformChanged(false);
		}
	}

	public float getScaleX() {
		return scaleX;
	}

	public void setScaleX(float scaleX) {
		if (sThrowOnInvalidFloatProperties && (Float.isNaN(scaleX) || Float.isInfinite(scaleX)))
			throw new IllegalArgumentException("Cannot set 'scaleX' to " + scaleX);
		if (this.scaleX != scaleX) {
			this.scaleX = scaleX;
			transformChanged(false);
		}
	}

	public float getScaleY() {
		return scaleY;
	}

	public void setScaleY(float scaleY) {
		if (sThrowOnInvalidFloatProperties && (Float.isNaN(scaleY) || Float.isInfinite(scaleY)))
			throw new IllegalArgumentException("Cannot set 'scaleY' to " + scaleY);
		if (this.scaleY != scaleY) {
			this.scaleY = scaleY;
			transformChanged(false);
		}
	}

	public float getPivotX() {
		return pivotSet ? pivotX : (mRight - mLeft) / 2f;
	}

	public void setPivotX(float pivotX) {
		this.pivotX = pivotX;
		if (!pivotSet)
			pivotY = getPivotY();
		pivotSet = true;
		transformChanged(false);
	}

	public float getPivotY() {
		return pivotSet ? pivotY : (mBottom - mTop) / 2f;
	}

	public void setPivotY(float pivotY) {
		if (!pivotSet)
			pivotX = getPivotX();
		this.pivotY = pivotY;
		pivotSet = true;
		transformChanged(false);
	}

	public float getCameraDistance() {
		if (cameraDistance == 0 && mResources != null)
			return 8 * mResources.getDisplayMetrics().densityDpi;
		return cameraDistance;
	}

	public void setCameraDistance(float distance) {
		cameraDistance = Math.abs(distance);
		invalidate();
	}

	public float getAlpha() {
		return alpha;
	}

	public void setAlpha(float alpha) {
		if (this.alpha != alpha) {
			this.alpha = alpha;
			visibilityChanged();
			invalidate();
		}
	}

	public float getTransitionAlpha() {
		return transitionAlpha;
	}

	public void setTransitionAlpha(float alpha) {
		if (transitionAlpha != alpha) {
			transitionAlpha = alpha;
			visibilityChanged();
			invalidate();
		}
	}

	// visibility, alpha and the enabled state all reach the toolkit in one call
	void visibilityChanged() {
		native_setVisibility(widget, getVisibility(), alpha * transitionAlpha, isEnabled());
	}

	// a translation moves the node now; rotation, scale and pivot only change the matrix
	private void transformChanged(boolean moved) {
		matrix = null;
		inverseMatrix = null;
		if (moved)
			frameMoved();
		else
			invalidate();
	}

	// a move without layout(): the toolkit node goes where the frame and translation say
	private void frameMoved() {
		if (parent instanceof View && (mPrivateFlags3 & PFLAG3_IS_LAID_OUT) != 0)
			native_layout(widget, mLeft, mTop, mRight, mBottom, false);
		invalidate();
	}

	private boolean isDescendantOf(View ancestor) {
		View view = this;
		while (view != ancestor) {
			if (!(view.parent instanceof View))
				return false;
			view = (View) view.parent;
		}
		return true;
	}

	final boolean debugDraw() {
		return isShowingLayoutBounds();
	}

	public Matrix getMatrix() {
		if (matrix == null) {
			matrix = new Matrix();
			if (!hasIdentityMatrix()) {
				final float px = getPivotX();
				final float py = getPivotY();
				matrix.setScale(scaleX, scaleY, px, py);
				matrix.postRotate(rotation, px, py);
				matrix.postTranslate(translationX, translationY);
			}
		}
		return matrix;
	}

	public final boolean hasIdentityMatrix() {
		return translationX == 0 && translationY == 0 && rotation == 0 && scaleX == 1 && scaleY == 1;
	}

	public final Matrix getInverseMatrix() {
		if (inverseMatrix == null) {
			inverseMatrix = new Matrix();
			getMatrix().invert(inverseMatrix);
		}
		return inverseMatrix;
	}

	public void transformMatrixToGlobal(Matrix matrix) {
		if (parent instanceof View) {
			final View view = (View) parent;
			view.transformMatrixToGlobal(matrix);
			matrix.preTranslate(-view.mScrollX, -view.mScrollY);
		}
		matrix.preTranslate(mLeft, mTop);
		if (!hasIdentityMatrix())
			matrix.preConcat(getMatrix());
	}

	// ---- locations

	// in the root's coordinates, before the keyboard's pan
	void atlLocationInRoot(int[] outLocation) {
		float[] position = {0, 0};
		if (!hasIdentityMatrix())
			getMatrix().mapPoints(position);
		position[0] += mLeft;
		position[1] += mTop;
		ViewParent viewParent = parent;
		while (viewParent instanceof View) {
			final View view = (View) viewParent;
			position[0] -= view.mScrollX;
			position[1] -= view.mScrollY;
			if (!view.hasIdentityMatrix())
				view.getMatrix().mapPoints(position);
			position[0] += view.mLeft;
			position[1] += view.mTop;
			viewParent = view.parent;
		}
		outLocation[0] = Math.round(position[0]);
		outLocation[1] = Math.round(position[1]);
	}

	public void getLocationInWindow(int[] outLocation) {
		if (outLocation == null || outLocation.length < 2)
			throw new IllegalArgumentException("outLocation must be an array of two integers");
		atlLocationInRoot(outLocation);
		Window window = atlWindow();
		if (window != null)
			outLocation[1] -= window.atlPan();
	}

	public void getLocationOnScreen(int[] outLocation) {
		getLocationInWindow(outLocation);
		Window window = atlWindow();
		if (window != null) {
			outLocation[0] += window.atlFrameLeft();
			outLocation[1] += window.atlFrameTop();
		}
	}

	/** @hide */
	public int[] getLocationOnScreen() {
		int[] location = new int[2];
		getLocationOnScreen(location);
		return location;
	}

	/** @hide the display's whole frame */
	public void getWindowDisplayFrame(Rect outRect) {
		DisplayMetrics metrics = mResources.getDisplayMetrics();
		outRect.set(0, 0, metrics.widthPixels, metrics.heightPixels);
	}

	public boolean getGlobalVisibleRect(Rect r, Point globalOffset) {
		int width = mRight - mLeft;
		int height = mBottom - mTop;
		if (width <= 0 || height <= 0)
			return false;
		r.set(0, 0, width, height);
		if (globalOffset != null)
			globalOffset.set(-mScrollX, -mScrollY);
		return !(parent instanceof ViewGroup) || ((ViewGroup) parent).getChildVisibleRect(this, r, globalOffset);
	}

	public final boolean getGlobalVisibleRect(Rect r) {
		return getGlobalVisibleRect(r, null);
	}

	// ---- window state the Window owns

	public void setKeepScreenOn(boolean keepScreenOn) {
		setFlags(keepScreenOn ? KEEP_SCREEN_ON : 0, KEEP_SCREEN_ON);
	}

	public boolean getKeepScreenOn() {
		return (mViewFlags & KEEP_SCREEN_ON) != 0;
	}

	public void setSystemGestureExclusionRects(List<Rect> rects) {
		if (rects.isEmpty() && mListenerInfo == null)
			return;
		final ListenerInfo info = getListenerInfo();
		final boolean had = info.mSystemGestureExclusionRects != null && !info.mSystemGestureExclusionRects.isEmpty();
		info.mSystemGestureExclusionRects = rects.isEmpty() ? null : new ArrayList<Rect>(rects);
		Window window = mAttachInfo != null ? mAttachInfo.mWindow : null;
		if (window != null && (had || !rects.isEmpty()))
			window.exclusionViewChanged(this, !rects.isEmpty());
	}

	public List<Rect> getSystemGestureExclusionRects() {
		final ListenerInfo info = mListenerInfo;
		if (info != null && info.mSystemGestureExclusionRects != null)
			return info.mSystemGestureExclusionRects;
		return Collections.emptyList();
	}

	public void setSystemUiVisibility(int visibility) {
		if (visibility != mSystemUiVisibility) {
			mSystemUiVisibility = visibility;
			Window window = atlWindow();
			if (window != null)
				window.setViewSystemUi(visibility);
		}
	}

	public int getSystemUiVisibility() {
		return mSystemUiVisibility;
	}

	public int getWindowSystemUiVisibility() {
		Window window = atlWindow();
		return window != null ? window.atlSystemUi() : 0;
	}

	public void setOnSystemUiVisibilityChangeListener(OnSystemUiVisibilityChangeListener l) {
		getListenerInfo().mOnSystemUiVisibilityChangeListener = l;
	}

	public void dispatchSystemUiVisibilityChanged(int visibility) {
		ListenerInfo li = mListenerInfo;
		if (li != null && li.mOnSystemUiVisibilityChangeListener != null)
			li.mOnSystemUiVisibilityChangeListener.onSystemUiVisibilityChange(visibility & PUBLIC_STATUS_BAR_VISIBILITY_MASK);
	}

	public boolean performHapticFeedback(int feedbackConstant) {
		return performHapticFeedback(feedbackConstant, 0);
	}

	// AOSP's static sAlwaysAssignFocus and sCanFocusZeroSized: every app shares the VM, so ask per view
	private boolean targetsBeforeP() {
		return mContext != null && mContext.getApplicationInfo().targetSdkVersion < Build.VERSION_CODES.P;
	}

	// AOSP's: a view in a window asks the window manager, here SystemVibrator, which needs no VIBRATE
	public boolean performHapticFeedback(int feedbackConstant, int flags) {
		if (mAttachInfo == null || mContext == null)
			return false;
		if ((flags & HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING) == 0 && !isHapticFeedbackEnabled())
			return false;
		Object vibrator = mContext.getSystemService(Context.VIBRATOR_SERVICE);
		return vibrator instanceof SystemVibrator && ((SystemVibrator) vibrator).performHapticFeedback(mContext,
				feedbackConstant, (flags & HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING) != 0);
	}

	public void playSoundEffect(int soundConstant) {}

	// ---- insets

	public WindowInsets getRootWindowInsets() {
		Window window = mAttachInfo != null ? mAttachInfo.mWindow : null;
		return window != null ? window.rootInsets : null;
	}

	public void requestApplyInsets() {
		Window window = atlWindow();
		if (window != null)
			window.requestInsets();
	}

	@Deprecated
	public void requestFitSystemWindows() {
		requestApplyInsets();
	}

	public WindowInsets dispatchApplyWindowInsets(WindowInsets insets) {
		try {
			mPrivateFlags3 |= PFLAG3_APPLYING_INSETS;
			if (mListenerInfo != null && mListenerInfo.mOnApplyWindowInsetsListener != null)
				return mListenerInfo.mOnApplyWindowInsetsListener.onApplyWindowInsets(this, insets);
			return onApplyWindowInsets(insets);
		} finally {
			mPrivateFlags3 &= ~PFLAG3_APPLYING_INSETS;
		}
	}

	public WindowInsets onApplyWindowInsets(WindowInsets insets) {
		Rect rect = systemWindowRect(insets);
		boolean consumed = (mPrivateFlags3 & PFLAG3_FITTING_SYSTEM_WINDOWS) == 0
				? fitSystemWindows(rect) : fitSystemWindowsInt(rect);
		return consumed ? insets.consumeSystemWindowInsets() : insets;
	}

	private static Rect systemWindowRect(WindowInsets insets) {
		return new Rect(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
				insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
	}

	@Deprecated
	protected boolean fitSystemWindows(Rect insets) {
		if ((mPrivateFlags3 & PFLAG3_APPLYING_INSETS) != 0)
			return fitSystemWindowsInt(insets);
		if (insets == null)
			return false;
		try {
			mPrivateFlags3 |= PFLAG3_FITTING_SYSTEM_WINDOWS;
			WindowInsets windowInsets = new WindowInsets.Builder().setSystemWindowInsets(Insets.of(insets)).build();
			return dispatchApplyWindowInsets(windowInsets).isConsumed();
		} finally {
			mPrivateFlags3 &= ~PFLAG3_FITTING_SYSTEM_WINDOWS;
		}
	}

	private boolean fitSystemWindowsInt(Rect insets) {
		if ((mViewFlags & FITS_SYSTEM_WINDOWS) != FITS_SYSTEM_WINDOWS)
			return false;
		mUserPaddingStart = UNDEFINED_PADDING;
		mUserPaddingEnd = UNDEFINED_PADDING;
		Rect localInsets = new Rect();
		WindowInsets inner = computeSystemWindowInsets(
				new WindowInsets.Builder().setSystemWindowInsets(Insets.of(insets)).build(), localInsets);
		insets.set(systemWindowRect(inner));
		mUserPaddingLeftInitial = localInsets.left;
		mUserPaddingRightInitial = localInsets.right;
		internalSetPadding(localInsets.left, localInsets.top, localInsets.right, localInsets.bottom);
		return !inner.hasSystemWindowInsets();
	}

	public WindowInsets computeSystemWindowInsets(WindowInsets in, Rect outLocalInsets) {
		outLocalInsets.set(systemWindowRect(in));
		return in.consumeSystemWindowInsets();
	}

	public void setWindowInsetsAnimationCallback(WindowInsetsAnimation.Callback callback) {
		mWindowInsetsAnimationCallback = callback;
	}

	// ---- accessibility and autofill: ATL has no such service, so these keep state only

	public void setAccessibilityDelegate(AccessibilityDelegate delegate) {
		mAccessibilityDelegate = delegate;
	}

	public AccessibilityDelegate getAccessibilityDelegate() {
		return mAccessibilityDelegate;
	}

	public void sendAccessibilityEvent(int eventType) {
		if (mAccessibilityDelegate != null)
			mAccessibilityDelegate.sendAccessibilityEvent(this, eventType);
	}

	public void announceForAccessibility(CharSequence text) {}

	public boolean performAccessibilityAction(int action, Bundle arguments) {
		return false;
	}

	public boolean isAccessibilityFocused() {
		return false;
	}

	public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {}

	public AccessibilityNodeInfo createAccessibilityNodeInfo() {
		return null;
	}

	public AccessibilityNodeProvider getAccessibilityNodeProvider() {
		return null;
	}

	public CharSequence getAccessibilityClassName() {
		return View.class.getName();
	}

	public void notifyViewAccessibilityStateChangedIfNeeded(int changeType) {}

	public void notifySubtreeAccessibilityStateChangedIfNeeded() {}

	public int getImportantForAccessibility() {
		return mImportantForAccessibility;
	}

	public void setImportantForAccessibility(int mode) {
		mImportantForAccessibility = mode;
	}

	public boolean isImportantForAccessibility() {
		return mImportantForAccessibility != IMPORTANT_FOR_ACCESSIBILITY_NO
				&& mImportantForAccessibility != IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS;
	}

	public void setAccessibilityLiveRegion(int mode) {
		mAccessibilityLiveRegion = mode;
	}

	public int getAccessibilityLiveRegion() {
		return mAccessibilityLiveRegion;
	}

	public void setAccessibilityPaneTitle(CharSequence accessibilityPaneTitle) {
		mAccessibilityPaneTitle = accessibilityPaneTitle;
	}

	public CharSequence getAccessibilityPaneTitle() {
		return mAccessibilityPaneTitle;
	}

	public void setAccessibilityHeading(boolean isHeading) {
		mAccessibilityHeading = isHeading;
	}

	public boolean isAccessibilityHeading() {
		return mAccessibilityHeading;
	}

	public void setAccessibilityTraversalBefore(int beforeId) {
		mAccessibilityTraversalBeforeId = beforeId;
	}

	public int getAccessibilityTraversalBefore() {
		return mAccessibilityTraversalBeforeId;
	}

	public void setLabelFor(int id) {
		mLabelForId = id;
	}

	public int getLabelFor() {
		return mLabelForId;
	}

	public AutofillId getAutofillId() {
		return mAutofillId;
	}

	public void setImportantForAutofill(int mode) {
		mImportantForAutofill = mode;
	}

	public int getImportantForAutofill() {
		return mImportantForAutofill;
	}

	public void saveAttributeDataForStyleable(Context context, int[] styleable, AttributeSet attrs,
			TypedArray t, int defStyleAttr, int defStyleRes) {}

	public void setViewTranslationCallback(ViewTranslationCallback callback) {
		mViewTranslationCallback = callback;
	}

	public void clearViewTranslationCallback() {
		mViewTranslationCallback = null;
	}

	// ---- scroll bars and fading edges: the toolkits draw no Java scroll bars

	private void initScrollCache() {
		if (mScrollCache == null)
			mScrollCache = new ScrollabilityCache(ViewConfiguration.get(mContext));
	}

	protected void initializeScrollbars(TypedArray a) {}

	private void initializeScrollbarsInternal(TypedArray a) {}

	protected boolean awakenScrollBars() {
		return false;
	}

	protected boolean awakenScrollBars(int startDelay) {
		return false;
	}

	protected boolean awakenScrollBars(int startDelay, boolean invalidate) {
		return false;
	}

	public void setVerticalScrollBarEnabled(boolean verticalScrollBarEnabled) {
		if (isVerticalScrollBarEnabled() != verticalScrollBarEnabled) {
			mViewFlags ^= SCROLLBARS_VERTICAL;
			computeOpaqueFlags();
			resolvePadding();
		}
	}

	public boolean isVerticalScrollBarEnabled() {
		return (mViewFlags & SCROLLBARS_VERTICAL) == SCROLLBARS_VERTICAL;
	}

	public void setHorizontalScrollBarEnabled(boolean horizontalScrollBarEnabled) {
		if (isHorizontalScrollBarEnabled() != horizontalScrollBarEnabled) {
			mViewFlags ^= SCROLLBARS_HORIZONTAL;
			computeOpaqueFlags();
			resolvePadding();
		}
	}

	public boolean isHorizontalScrollBarEnabled() {
		return (mViewFlags & SCROLLBARS_HORIZONTAL) == SCROLLBARS_HORIZONTAL;
	}

	public void setScrollbarFadingEnabled(boolean fadeScrollbars) {}

	public boolean isScrollbarFadingEnabled() {
		return true;
	}

	public void setScrollBarStyle(int style) {
		if (style != (mViewFlags & SCROLLBARS_STYLE_MASK)) {
			mViewFlags = (mViewFlags & ~SCROLLBARS_STYLE_MASK) | (style & SCROLLBARS_STYLE_MASK);
			computeOpaqueFlags();
			resolvePadding();
		}
	}

	public int getScrollBarStyle() {
		return mViewFlags & SCROLLBARS_STYLE_MASK;
	}

	public void setVerticalScrollbarPosition(int position) {
		mVerticalScrollbarPosition = position;
	}

	public int getVerticalScrollbarPosition() {
		return mVerticalScrollbarPosition;
	}

	public void setScrollIndicators(int indicators) {
		setScrollIndicators(indicators, SCROLL_INDICATORS_PFLAG3_MASK >>> SCROLL_INDICATORS_TO_PFLAGS3_LSHIFT);
	}

	public void setScrollIndicators(int indicators, int mask) {
		mask <<= SCROLL_INDICATORS_TO_PFLAGS3_LSHIFT;
		mask &= SCROLL_INDICATORS_PFLAG3_MASK;
		indicators <<= SCROLL_INDICATORS_TO_PFLAGS3_LSHIFT;
		indicators &= mask;
		mPrivateFlags3 = (mPrivateFlags3 & ~mask) | indicators;
	}

	public int getScrollIndicators() {
		return (mPrivateFlags3 & SCROLL_INDICATORS_PFLAG3_MASK) >>> SCROLL_INDICATORS_TO_PFLAGS3_LSHIFT;
	}

	public int getVerticalScrollbarWidth() {
		return 0;
	}

	protected int getHorizontalScrollbarHeight() {
		return 0;
	}

	private void onDrawScrollIndicators(Canvas c) {}

	protected final void onDrawScrollBars(Canvas canvas) {}

	public void setHorizontalFadingEdgeEnabled(boolean horizontalFadingEdgeEnabled) {
		if (isHorizontalFadingEdgeEnabled() != horizontalFadingEdgeEnabled) {
			if (horizontalFadingEdgeEnabled)
				initScrollCache();
			mViewFlags ^= FADING_EDGE_HORIZONTAL;
		}
	}

	public boolean isHorizontalFadingEdgeEnabled() {
		return (mViewFlags & FADING_EDGE_HORIZONTAL) == FADING_EDGE_HORIZONTAL;
	}

	public void setVerticalFadingEdgeEnabled(boolean verticalFadingEdgeEnabled) {
		if (isVerticalFadingEdgeEnabled() != verticalFadingEdgeEnabled) {
			if (verticalFadingEdgeEnabled)
				initScrollCache();
			mViewFlags ^= FADING_EDGE_VERTICAL;
		}
	}

	public boolean isVerticalFadingEdgeEnabled() {
		return (mViewFlags & FADING_EDGE_VERTICAL) == FADING_EDGE_VERTICAL;
	}

	public void setFadingEdgeLength(int length) {
		initScrollCache();
		mScrollCache.fadingEdgeLength = length;
	}

	public int getVerticalFadingEdgeLength() {
		if (isVerticalFadingEdgeEnabled()) {
			ScrollabilityCache cache = mScrollCache;
			if (cache != null)
				return cache.fadingEdgeLength;
		}
		return 0;
	}

	public int getHorizontalFadingEdgeLength() {
		if (isHorizontalFadingEdgeEnabled()) {
			ScrollabilityCache cache = mScrollCache;
			if (cache != null)
				return cache.fadingEdgeLength;
		}
		return 0;
	}

	// ---- saved state: ATL saves no view hierarchy

	public void saveHierarchyState(SparseArray<Parcelable> container) {}

	public void restoreHierarchyState(SparseArray<Parcelable> container) {}

	public ActionMode startActionMode(ActionMode.Callback callback) {
		return startActionMode(callback, ActionMode.TYPE_PRIMARY);
	}

	public ActionMode startActionMode(ActionMode.Callback callback, int type) {
		return null;
	}
}

// getWindowId's answer: it stands for an attached tree
class WindowId {}
